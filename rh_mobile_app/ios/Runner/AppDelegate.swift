import CoreLocation
import Flutter
import UIKit

/// Compatible Flutter 3.29 (Codemagic) — pas de FlutterImplicitEngineDelegate.
@main
@objc class AppDelegate: FlutterAppDelegate, CLLocationManagerDelegate, FlutterStreamHandler {
  private let locationManager = CLLocationManager()

  // Requête ponctuelle (`getCurrentPosition`) avec grâce adaptative (3,5 s -> 6,5 s, timeout 12 s).
  private var pendingResult: FlutterResult?
  private var graceWork: DispatchWorkItem?
  private var extendedGraceWork: DispatchWorkItem?
  private var timeoutWork: DispatchWorkItem?
  private var freshRequested = false
  private var requestStartTime: Date?
  private var bestLocation: CLLocation?
  private var preciseFixCount = 0
  private var graceElapsed = false

  // Flux continu (`rh_connect/location_stream`) pour pose 15 s, préchauffage pointage et test terrain.
  private var eventSink: FlutterEventSink?
  private var awaitingAuthForStream = false

  override func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
  ) -> Bool {
    GeneratedPluginRegistrant.register(with: self)
    let launched = super.application(application, didFinishLaunchingWithOptions: launchOptions)

    locationManager.delegate = self
    locationManager.desiredAccuracy = kCLLocationAccuracyBestForNavigation
    locationManager.activityType = .other
    locationManager.pausesLocationUpdatesAutomatically = false
    locationManager.distanceFilter = kCLDistanceFilterNone
    setupLocationChannels()
    return launched
  }

  private func setupLocationChannels() {
    guard let controller = window?.rootViewController as? FlutterViewController else {
      return
    }
    let channel = FlutterMethodChannel(
      name: "rh_connect/location",
      binaryMessenger: controller.binaryMessenger
    )
    channel.setMethodCallHandler { [weak self] (call: FlutterMethodCall, result: @escaping FlutterResult) in
      guard let self = self else { return }
      switch call.method {
      case "isLocationEnabled":
        result(CLLocationManager.locationServicesEnabled())
      case "supportsLocationStream":
        result(true)
      case "openLocationSettings":
        DispatchQueue.main.async {
          guard let url = URL(string: UIApplication.openSettingsURLString),
                UIApplication.shared.canOpenURL(url) else {
            result(false)
            return
          }
          UIApplication.shared.open(url, options: [:]) { success in
            result(success)
          }
        }
      case "getCurrentPosition":
        let args = call.arguments as? [String: Any]
        self.freshRequested = (args?["fresh"] as? Bool) == true
        self.requestPosition(result)
      default:
        result(FlutterMethodNotImplemented)
      }
    }

    let streamChannel = FlutterEventChannel(
      name: "rh_connect/location_stream",
      binaryMessenger: controller.binaryMessenger
    )
    streamChannel.setStreamHandler(self)
  }

  // MARK: - FlutterStreamHandler (flux continu haute précision)

  func onListen(withArguments arguments: Any?, eventSink events: @escaping FlutterEventSink) -> FlutterError? {
    if !CLLocationManager.locationServicesEnabled() {
      return FlutterError(code: "DISABLED", message: "GPS désactivé", details: nil)
    }
    let status = authStatus()
    if status == .denied || status == .restricted {
      return FlutterError(code: "PERMISSION", message: "Localisation non autorisée", details: nil)
    }
    eventSink = events
    if status == .notDetermined {
      awaitingAuthForStream = true
      locationManager.requestWhenInUseAuthorization()
    } else {
      awaitingAuthForStream = false
      syncLocationUpdates()
    }
    return nil
  }

  func onCancel(withArguments arguments: Any?) -> FlutterError? {
    eventSink = nil
    awaitingAuthForStream = false
    syncLocationUpdates()
    return nil
  }

  private func authStatus() -> CLAuthorizationStatus {
    if #available(iOS 14.0, *) {
      return locationManager.authorizationStatus
    }
    return CLLocationManager.authorizationStatus()
  }

  private func syncLocationUpdates() {
    if pendingResult != nil || (eventSink != nil && !awaitingAuthForStream) {
      locationManager.startUpdatingLocation()
    } else {
      locationManager.stopUpdatingLocation()
    }
  }

  // MARK: - Requête ponctuelle (`getCurrentPosition`)

  private func requestPosition(_ result: @escaping FlutterResult) {
    if !CLLocationManager.locationServicesEnabled() {
      result(FlutterError(code: "DISABLED", message: "GPS désactivé", details: nil))
      return
    }
    let status = authStatus()
    if status == .denied || status == .restricted {
      result(FlutterError(code: "PERMISSION", message: "Localisation non autorisée", details: nil))
      return
    }
    // Cache accepté seulement s'il est très récent (< 6 s), très précis (<= 10 m) et non simulé.
    if !freshRequested, let last = locationManager.location,
       !isSimulated(last),
       last.horizontalAccuracy >= 0,
       last.horizontalAccuracy <= 10.0,
       Date().timeIntervalSince(last.timestamp) < 6.0 {
      result(locationPayload(last))
      return
    }
    if pendingResult != nil {
      finishOneShot(error: FlutterError(code: "CANCELLED", message: "Nouvelle demande de localisation en cours.", details: nil))
    }
    pendingResult = result
    if status == .notDetermined {
      locationManager.requestWhenInUseAuthorization()
      return
    }
    startOneShotRequest()
  }

  private func startOneShotRequest() {
    graceWork?.cancel()
    extendedGraceWork?.cancel()
    extendedGraceWork = nil
    timeoutWork?.cancel()
    bestLocation = nil
    preciseFixCount = 0
    graceElapsed = false
    requestStartTime = Date()

    let grace = DispatchWorkItem { [weak self] in
      guard let self = self, self.pendingResult != nil else { return }
      if let best = self.bestLocation, best.horizontalAccuracy <= 15.0 {
        self.finishOneShot(location: best)
        return
      }
      // Prolongation adaptative de 3,5 s à 6,5 s si la précision dépasse 15 m.
      let extended = DispatchWorkItem { [weak self] in
        guard let self = self, self.pendingResult != nil else { return }
        self.graceElapsed = true
        if let best = self.bestLocation {
          self.finishOneShot(location: best)
        }
      }
      self.extendedGraceWork = extended
      DispatchQueue.main.asyncAfter(deadline: .now() + 3.0, execute: extended)
    }
    graceWork = grace
    DispatchQueue.main.asyncAfter(deadline: .now() + 3.5, execute: grace)

    let timeout = DispatchWorkItem { [weak self] in
      guard let self = self, self.pendingResult != nil else { return }
      if let best = self.bestLocation {
        self.finishOneShot(location: best)
      } else {
        self.finishOneShot(
          error: FlutterError(
            code: "TIMEOUT",
            message: "Signal de localisation faible en intérieur. Rapprochez-vous d’une fenêtre ou de la borne écran et réessayez.",
            details: nil
          )
        )
      }
    }
    timeoutWork = timeout
    DispatchQueue.main.asyncAfter(deadline: .now() + 12.0, execute: timeout)
    syncLocationUpdates()
  }

  func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
    handleAuthorizationChange(authStatus())
  }

  func locationManager(_ manager: CLLocationManager, didChangeAuthorization status: CLAuthorizationStatus) {
    handleAuthorizationChange(status)
  }

  private func handleAuthorizationChange(_ status: CLAuthorizationStatus) {
    if status == .authorizedWhenInUse || status == .authorizedAlways {
      if awaitingAuthForStream {
        awaitingAuthForStream = false
        syncLocationUpdates()
      }
      if pendingResult != nil {
        startOneShotRequest()
      }
    } else if status == .denied || status == .restricted {
      if awaitingAuthForStream {
        awaitingAuthForStream = false
        eventSink?(FlutterError(code: "PERMISSION", message: "Localisation non autorisée", details: nil))
        eventSink = nil
      }
      if pendingResult != nil {
        finishOneShot(error: FlutterError(code: "PERMISSION", message: "Localisation non autorisée", details: nil))
      }
      syncLocationUpdates()
    }
  }

  func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
    let now = Date()
    for loc in locations {
      guard loc.horizontalAccuracy >= 0 else { continue }
      let simulated = isSimulated(loc)
      let age = now.timeIntervalSince(loc.timestamp)

      if let sink = eventSink, (simulated || age <= 8.0) {
        sink(locationPayload(loc))
      }

      guard pendingResult != nil else { continue }
      if simulated {
        finishOneShot(location: loc)
        return
      }
      let maxAge: TimeInterval = freshRequested ? 8.0 : 10.0
      guard age <= maxAge else { continue }

      if let currentBest = bestLocation {
        if loc.horizontalAccuracy < currentBest.horizontalAccuracy {
          bestLocation = loc
        }
      } else {
        bestLocation = loc
      }

      if loc.horizontalAccuracy <= 10.0 {
        preciseFixCount += 1
      }
      let elapsed = requestStartTime.map { now.timeIntervalSince($0) } ?? 0
      let converged = elapsed >= 1.2 && (preciseFixCount >= 2 || loc.horizontalAccuracy <= 6.0)
      if converged || graceElapsed {
        finishOneShot(location: bestLocation ?? loc)
        return
      }
    }
  }

  func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
    if let clError = error as? CLError {
      // locationUnknown est transitoire pendant l'accroche GPS : on continue d'attendre jusqu'au timeout.
      if clError.code == .locationUnknown {
        return
      }
      if clError.code == .denied {
        eventSink?(FlutterError(code: "PERMISSION", message: "Localisation non autorisée", details: nil))
        eventSink = nil
        finishOneShot(error: FlutterError(code: "PERMISSION", message: "Localisation non autorisée", details: nil))
        syncLocationUpdates()
        return
      }
    }
    if pendingResult != nil {
      if let best = bestLocation {
        finishOneShot(location: best)
      } else {
        finishOneShot(error: FlutterError(code: "ERROR", message: error.localizedDescription, details: nil))
      }
    }
  }

  private func locationPayload(_ location: CLLocation) -> [String: Any] {
    let accuracy: Any = location.horizontalAccuracy >= 0 ? location.horizontalAccuracy : NSNull()
    let isGnss = location.verticalAccuracy >= 0 && location.horizontalAccuracy <= 15.0
    let elapsedAgeMs = Int64(max(0.0, Date().timeIntervalSince(location.timestamp) * 1000.0))
    let speedMps: Any = location.speed >= 0 ? location.speed : NSNull()
    return [
      "latitude": location.coordinate.latitude,
      "longitude": location.coordinate.longitude,
      "accuracyMeters": accuracy,
      "isMock": isSimulated(location),
      "timestampMs": Int64(location.timestamp.timeIntervalSince1970 * 1000.0),
      "provider": "corelocation",
      "isGnss": isGnss,
      "elapsedAgeMs": elapsedAgeMs,
      "speedMps": speedMps,
    ]
  }

  private func finishOneShot(location: CLLocation) {
    graceWork?.cancel()
    graceWork = nil
    extendedGraceWork?.cancel()
    extendedGraceWork = nil
    timeoutWork?.cancel()
    timeoutWork = nil
    pendingResult?(locationPayload(location))
    pendingResult = nil
    bestLocation = nil
    requestStartTime = nil
    syncLocationUpdates()
  }

  /// Position fournie par un simulateur ou une appli de faux GPS (iOS 15+, D-P01 / D-P02).
  private func isSimulated(_ location: CLLocation) -> Bool {
    if #available(iOS 15.0, *) {
      return location.sourceInformation?.isSimulatedBySoftware ?? false
    }
    return false
  }

  private func finishOneShot(error: FlutterError) {
    graceWork?.cancel()
    graceWork = nil
    extendedGraceWork?.cancel()
    extendedGraceWork = nil
    timeoutWork?.cancel()
    timeoutWork = nil
    pendingResult?(error)
    pendingResult = nil
    bestLocation = nil
    requestStartTime = nil
    syncLocationUpdates()
  }
}
