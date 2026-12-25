import 'dart:async';

import 'package:flutter/foundation.dart' show ValueNotifier;
import 'package:flutter/services.dart';
import 'package:permission_handler/permission_handler.dart';

import 'gps_moyenne.dart';

/// Position GPS appareil (lat/lon/accuracy) pour pointage / pose site.
class GpsFix {
  const GpsFix({
    required this.latitude,
    required this.longitude,
    this.accuracyMeters,
    this.isMock = false,
    this.timestampMs,
    this.provider,
    this.isGnss = false,
    this.elapsedAgeMs,
    this.speedMps,
  });

  final double latitude;
  final double longitude;
  final double? accuracyMeters;

  /// Position fournie par une appli de faux GPS (Android isMock, iOS isSimulatedBySoftware).
  final bool isMock;

  /// Horodatage système du fix (ms epoch) pour ignorer les rediffusions en cache.
  final int? timestampMs;

  /// Fournisseur natif (`fused`, `gps`, `network`, `corelocation`).
  final String? provider;

  /// Vrai si la mesure est issue du GNSS pur ou d'une fusion fine validée nativement (D-P42).
  final bool isGnss;

  /// Âge réel du fix calculé côté natif en ms (monotone sur Android, timestamp CoreLocation sur iOS).
  final int? elapsedAgeMs;

  /// Vitesse instantanée en m/s si fournie par la puce.
  final double? speedMps;

  /// Vrai si [autre] est une rediffusion du même fix en cache.
  bool estDoublonDe(GpsFix autre) {
    if (isMock != autre.isMock) return false;
    if (timestampMs != null && autre.timestampMs != null) {
      return timestampMs == autre.timestampMs &&
          (latitude - autre.latitude).abs() < 1e-7 &&
          (longitude - autre.longitude).abs() < 1e-7;
    }
    return (latitude - autre.latitude).abs() < 1e-7 &&
        (longitude - autre.longitude).abs() < 1e-7 &&
        accuracyMeters == autre.accuracyMeters;
  }
}

/// État du service de localisation de l’appareil (D-P37).
enum EtatServiceLocalisation { active, desactive, nonSupporte }

/// Préchauffage continu du GPS entre le scan QR et le clic « Pointer » :
/// maintient la puce GNSS / Fused active sans retenir de vieilles positions (fenêtre glissante 5 s).
class PrechauffageGps {
  StreamSubscription<GpsFix>? _sub;
  StreamController<GpsFix>? _controller;
  final List<({GpsFix fix, DateTime recuLe})> _tampon = [];
  bool _actif = false;
  bool _disposed = false;

  /// Dernière mesure reçue pour l'indicateur GPS temps réel de l'écran Pointage (D-P42).
  final ValueNotifier<GpsFix?> dernierFix = ValueNotifier<GpsFix?>(null);

  bool get actif => _actif;

  /// Flux partagé des mesures tant que le préchauffage est actif (évite toute coupure du GPS au clic « Pointer »).
  Stream<GpsFix>? get flux => _actif ? _controller?.stream : null;

  /// Démarre silencieusement si la permission est déjà accordée (ne déclenche jamais de popup système).
  Future<void> demarrer() async {
    if (_actif || _disposed) return;
    try {
      final etat = await PresenceGps.etatService();
      if (etat != EtatServiceLocalisation.active) return;
      if (!await PresenceGps.fluxSupporte()) return;
      final status = await Permission.locationWhenInUse.status;
      if (!status.isGranted) return;
    } catch (_) {
      return;
    }
    if (_actif || _disposed) return;

    _actif = true;
    _tampon.clear();
    _controller = StreamController<GpsFix>.broadcast();
    _sub = PresenceGps.fluxMesures().listen(
      (fix) {
        final now = DateTime.now();
        _purger(now);
        if (_tampon.isEmpty || !fix.estDoublonDe(_tampon.last.fix) || fix.isMock) {
          _tampon.add((fix: fix, recuLe: now));
          if (_tampon.length > 10) {
            _tampon.removeAt(0);
          }
        }
        if (!_disposed) {
          dernierFix.value = fix;
        }
        if (_controller != null && !_controller!.isClosed) {
          _controller!.add(fix);
        }
      },
      onError: (_) => arreter(),
      cancelOnError: true,
    );
  }

  /// Mesures reçues dans les [maxAge] dernières secondes (copie).
  List<GpsFix> mesuresRecentes({Duration maxAge = const Duration(seconds: 4)}) {
    final now = DateTime.now();
    _purger(now, maxAge: maxAge);
    return _tampon.map((e) => e.fix).toList(growable: false);
  }

  /// Purge les anciennes mesures du tampon sans couper la puce GNSS (D-P42).
  void purgerAnciennes({Duration maxAge = const Duration(seconds: 2)}) {
    _purger(DateTime.now(), maxAge: maxAge);
    if (_tampon.isEmpty && !_disposed) {
      dernierFix.value = null;
    }
  }

  void _purger(DateTime now, {Duration maxAge = const Duration(seconds: 5)}) {
    final limite = now.subtract(maxAge);
    _tampon.removeWhere((e) => e.recuLe.isBefore(limite));
  }

  Future<void> arreter() async {
    _actif = false;
    final sub = _sub;
    _sub = null;
    final ctrl = _controller;
    _controller = null;
    _tampon.clear();
    if (!_disposed) {
      dernierFix.value = null;
    }
    await sub?.cancel();
    if (ctrl != null && !ctrl.isClosed) {
      await ctrl.close();
    }
  }

  Future<void> dispose() async {
    _disposed = true;
    await arreter();
    dernierFix.dispose();
  }
}

/// GPS appareil : permission_handler + canaux natifs Android/iOS `rh_connect/location` et `location_stream`.
class PresenceGps {
  PresenceGps._();

  static const _channel = MethodChannel('rh_connect/location');
  static const _streamChannel = EventChannel('rh_connect/location_stream');

  static const _msgLocalisationDesactivee =
      'La localisation est désactivée. Activez le GPS pour pointer.';
  static const _msgSignalFaible =
      'Signal de localisation faible en intérieur. Rapprochez-vous d’une fenêtre ou de la borne écran et réessayez.';

  /// Vérifie si le service de localisation (GPS) du téléphone est activé (D-P37).
  static Future<EtatServiceLocalisation> etatService() async {
    try {
      final serviceOk = await _channel.invokeMethod<bool>('isLocationEnabled');
      return serviceOk == true
          ? EtatServiceLocalisation.active
          : EtatServiceLocalisation.desactive;
    } on MissingPluginException {
      return EtatServiceLocalisation.nonSupporte;
    } on PlatformException catch (e) {
      if (e.code == 'DISABLED') {
        return EtatServiceLocalisation.desactive;
      }
      return EtatServiceLocalisation.nonSupporte;
    }
  }

  /// Ouvre les réglages de localisation du téléphone (D-P37).
  static Future<bool> ouvrirReglagesLocalisation() async {
    try {
      final opened = await _channel.invokeMethod<bool>('openLocationSettings');
      return opened == true;
    } on MissingPluginException {
      return false;
    } on PlatformException {
      return false;
    }
  }

  /// Indique si le canal natif expose le flux continu `rh_connect/location_stream`.
  static Future<bool> fluxSupporte() async {
    try {
      return await _channel.invokeMethod<bool>('supportsLocationStream') == true;
    } on MissingPluginException {
      return false;
    } on PlatformException {
      return false;
    }
  }

  /// Flux continu haute précision (FusedLocationProviderClient / CoreLocation).
  static Stream<GpsFix> fluxMesures() {
    return _streamChannel
        .receiveBroadcastStream()
        .map(_parseFix)
        .where((f) => f != null)
        .cast<GpsFix>();
  }

  static GpsFix? _parseFix(dynamic raw) {
    if (raw is! Map) return null;
    final lat = (raw['latitude'] as num?)?.toDouble();
    final lon = (raw['longitude'] as num?)?.toDouble();
    if (lat == null || lon == null || !lat.isFinite || !lon.isFinite) {
      return null;
    }
    final rawAccuracy = (raw['accuracyMeters'] as num?)?.toDouble();
    final accuracy = (rawAccuracy != null && rawAccuracy.isFinite && rawAccuracy >= 0)
        ? rawAccuracy
        : null;
    final ts = (raw['timestampMs'] as num?)?.toInt();
    final provider = raw['provider']?.toString();
    final isGnss = raw['isGnss'] == true;
    final elapsedAgeMs = (raw['elapsedAgeMs'] as num?)?.toInt();
    final rawSpeed = (raw['speedMps'] as num?)?.toDouble();
    final speedMps = (rawSpeed != null && rawSpeed.isFinite && rawSpeed >= 0) ? rawSpeed : null;
    return GpsFix(
      latitude: lat,
      longitude: lon,
      accuracyMeters: accuracy,
      isMock: raw['isMock'] == true,
      timestampMs: ts,
      provider: provider,
      isGnss: isGnss,
      elapsedAgeMs: elapsedAgeMs,
      speedMps: speedMps,
    );
  }

  static Future<({String? error, bool locationDisabled})> _verifierServiceEtPermission() async {
    try {
      final serviceOk = await _channel.invokeMethod<bool>('isLocationEnabled');
      if (serviceOk != true) {
        return (error: _msgLocalisationDesactivee, locationDisabled: true);
      }
    } on MissingPluginException {
      return (
        error: 'Localisation indisponible sur cette plateforme. Utilisez un iPhone ou un Android.',
        locationDisabled: false,
      );
    } on PlatformException catch (e) {
      if (e.code == 'DISABLED') {
        return (error: _msgLocalisationDesactivee, locationDisabled: true);
      }
      return (error: e.message ?? _msgSignalFaible, locationDisabled: false);
    }

    var status = await Permission.locationWhenInUse.status;
    if (status.isDenied) {
      status = await Permission.locationWhenInUse.request();
    }
    if (status.isPermanentlyDenied) {
      return (
        error: 'Localisation définitivement refusée. Autorisez-la dans les réglages de l’appareil.',
        locationDisabled: false,
      );
    }
    if (!status.isGranted) {
      return (
        error: 'Autorisation de localisation refusée. Activez-la dans les réglages.',
        locationDisabled: false,
      );
    }
    return (error: null, locationDisabled: false);
  }

  /// Position courante ou message d’erreur métier (jamais silent success).
  /// [fresh] : ignore la dernière position en cache (pose du site / nouvelle tentative).
  static Future<({GpsFix? position, String? error, bool locationDisabled})> obtain({
    bool fresh = false,
  }) async {
    final verif = await _verifierServiceEtPermission();
    if (verif.error != null) {
      return (
        position: null,
        error: verif.error,
        locationDisabled: verif.locationDisabled,
      );
    }

    try {
      final raw = await _channel.invokeMethod<Map<dynamic, dynamic>>(
        'getCurrentPosition',
        {'fresh': fresh},
      );
      final fix = _parseFix(raw);
      if (fix == null) {
        return (position: null, error: _msgSignalFaible, locationDisabled: false);
      }
      return (position: fix, error: null, locationDisabled: false);
    } on PlatformException catch (e) {
      if (e.code == 'DISABLED') {
        return (
          position: null,
          error: _msgLocalisationDesactivee,
          locationDisabled: true,
        );
      }
      return (
        position: null,
        error: e.message ?? _msgSignalFaible,
        locationDisabled: false,
      );
    } catch (_) {
      return (position: null, error: _msgSignalFaible, locationDisabled: false);
    }
  }

  /// Capture stabilisée adaptative en 2 phases (D-P42) :
  /// - exploite la puce déjà chaude si [prechauffage] tournait (y compris avec [forcerFrais] : purge sans couper la puce) ;
  /// - exige au moins 1 mesure fraîche reçue APRÈS le clic (2 si [forcerFrais]) ;
  /// - rejette les mesures préchauffées si l'utilisateur s'est déplacé (> 15 m) ;
  /// - phase 1 ([fenetreStabilisation], 3,5 s) puis prolongation adaptative phase 2 ([fenetreAffinement], 6,5 s)
  ///   si la précision ou la dispersion n'atteint pas encore [precisionCibleMetres] ;
  /// - repli transparent sur [obtain] si le flux continu n'est pas disponible (tests / ancien canal).
  static Future<({GpsFix? position, String? error, bool locationDisabled})>
      capturerPositionStabilisee({
    PrechauffageGps? prechauffage,
    bool forcerFrais = false,
    Duration fenetreStabilisation = const Duration(milliseconds: 3500),
    Duration timeout = const Duration(seconds: 12),
    double? precisionCibleMetres,
    Duration? fenetreAffinement,
    void Function(String message)? onStatut,
    bool arreterPrechauffageALaFin = true,
  }) async {
    final verif = await _verifierServiceEtPermission();
    if (verif.error != null) {
      await prechauffage?.arreter();
      return (
        position: null,
        error: verif.error,
        locationDisabled: verif.locationDisabled,
      );
    }

    if (!await fluxSupporte()) {
      if (arreterPrechauffageALaFin) {
        await prechauffage?.arreter();
      }
      return obtain(fresh: forcerFrais);
    }

    final affinement = fenetreAffinement ??
        (fenetreStabilisation < const Duration(seconds: 1)
            ? fenetreStabilisation
            : const Duration(milliseconds: 6500));
    final cible = precisionCibleMetres ?? 15.0;

    final preFixes = forcerFrais
        ? <GpsFix>[]
        : (prechauffage?.mesuresRecentes(maxAge: const Duration(seconds: 4)) ?? <GpsFix>[]);
    // Réutilise la session de préchauffage déjà chaude sans couper le GPS (même en mode forcerFrais).
    final Stream<GpsFix> sourceFlux = prechauffage?.flux ?? fluxMesures();

    final postFixes = <GpsFix>[];
    final completer =
        Completer<({GpsFix? position, String? error, bool locationDisabled, bool fallback})>();
    StreamSubscription<GpsFix>? sub;
    Timer? graceTimer;
    Timer? affinementTimer;
    Timer? timeoutTimer;
    var graceEcoulee = false;
    var enPhaseAffinement = false;
    var affinementEcoule = false;

    void terminer({
      GpsFix? position,
      String? error,
      bool locationDisabled = false,
      bool fallback = false,
    }) {
      if (completer.isCompleted) return;
      graceTimer?.cancel();
      affinementTimer?.cancel();
      timeoutTimer?.cancel();
      sub?.cancel();
      completer.complete((
        position: position,
        error: error,
        locationDisabled: locationDisabled,
        fallback: fallback,
      ));
    }

    ({GpsFix fix, MoyenneGps? moyenne}) calculerAgregation() {
      // Garde anti-éloignement : si les mesures post-clic ont bougé > 15 m par rapport au préchauffage,
      // on ignore complètement le préchauffage.
      final postMoy = GpsCalcul.moyenne(postFixes);
      final preValides = <GpsFix>[];
      if (postMoy != null) {
        for (final pf in preFixes) {
          final dist = GpsCalcul.distanceMetres(
            postMoy.latitude,
            postMoy.longitude,
            pf.latitude,
            pf.longitude,
          );
          if (dist <= 15.0 || pf.isMock) {
            preValides.add(pf);
          }
        }
      }
      final combinees = [...preValides, ...postFixes];
      final moyenne = GpsCalcul.moyenne(combinees);
      if (moyenne != null) {
        return (
          fix: GpsFix(
            latitude: moyenne.latitude,
            longitude: moyenne.longitude,
            accuracyMeters: moyenne.precisionMetres,
            isMock: moyenne.positionSimulee,
            timestampMs: postFixes.last.timestampMs,
            provider: postFixes.last.provider,
            isGnss: postFixes.last.isGnss || combinees.any((f) => f.isGnss),
            elapsedAgeMs: postFixes.last.elapsedAgeMs,
            speedMps: postFixes.last.speedMps,
          ),
          moyenne: moyenne,
        );
      }
      return (fix: postFixes.last, moyenne: null);
    }

    GpsFix agregerFixes() => calculerAgregation().fix;

    bool estConverge() {
      if (postFixes.isEmpty) return false;
      if (forcerFrais && postFixes.length < 2) return false;
      final toutes = [...preFixes, ...postFixes];
      final precises = toutes
          .where((f) => f.accuracyMeters != null && f.accuracyMeters! <= 10.0)
          .toList();
      if (precises.length < 2) return false;
      final derniere = postFixes.last;
      if (derniere.accuracyMeters == null || derniere.accuracyMeters! > 10.0) {
        return false;
      }
      // Vérifie que les 2 dernières mesures précises sont cohérentes (<= 10 m) pour éviter un saut isolé.
      final avantDerniere = precises[precises.length - 2];
      final ecart = GpsCalcul.distanceMetres(
        derniere.latitude,
        derniere.longitude,
        avantDerniere.latitude,
        avantDerniere.longitude,
      );
      return ecart <= 10.0;
    }

    bool atteintCible() {
      if (postFixes.isEmpty) return false;
      if (forcerFrais && postFixes.length < 2) return false;
      final moy = calculerAgregation().moyenne;
      return moy != null && moy.precisionMetres <= cible && moy.dispersionMetres <= 12.0;
    }

    graceTimer = Timer(fenetreStabilisation, () {
      graceEcoulee = true;
      if (affinement <= fenetreStabilisation) {
        if (postFixes.isNotEmpty) {
          terminer(position: agregerFixes());
        }
        return;
      }
      if (atteintCible()) {
        terminer(position: agregerFixes());
        return;
      }
      enPhaseAffinement = true;
      onStatut?.call('Affinement du signal GPS…');
      affinementTimer = Timer(affinement - fenetreStabilisation, () {
        affinementEcoule = true;
        if (postFixes.isNotEmpty) {
          terminer(position: agregerFixes());
        }
      });
    });

    timeoutTimer = Timer(timeout, () {
      if (postFixes.isNotEmpty) {
        terminer(position: agregerFixes());
      } else {
        terminer(error: _msgSignalFaible);
      }
    });

    try {
      sub = sourceFlux.listen(
        (fix) {
          // Anti-fraude : faux GPS détecté immédiatement.
          if (fix.isMock) {
            terminer(position: fix);
            return;
          }
          if (postFixes.isNotEmpty && fix.estDoublonDe(postFixes.last)) {
            return;
          }
          postFixes.add(fix);
          if (affinementEcoule ||
              (graceEcoulee && !enPhaseAffinement) ||
              (enPhaseAffinement && (atteintCible() || estConverge())) ||
              estConverge()) {
            terminer(position: agregerFixes());
          }
        },
        onError: (Object err) {
          if (err is MissingPluginException) {
            terminer(fallback: true);
          } else if (err is PlatformException && err.code == 'DISABLED') {
            terminer(error: _msgLocalisationDesactivee, locationDisabled: true);
          } else if (postFixes.isNotEmpty) {
            terminer(position: agregerFixes());
          } else {
            terminer(fallback: true);
          }
        },
        onDone: () {
          if (postFixes.isNotEmpty) {
            terminer(position: agregerFixes());
          } else {
            terminer(fallback: true);
          }
        },
      );
    } on MissingPluginException {
      terminer(fallback: true);
    }

    final res = await completer.future;
    if (arreterPrechauffageALaFin) {
      await prechauffage?.arreter();
    }
    if (res.fallback) {
      return obtain(fresh: forcerFrais);
    }
    return (
      position: res.position,
      error: res.error,
      locationDisabled: res.locationDisabled,
    );
  }

  /// Mesures successives en flux continu pendant [duree] (pose du site, D-P03).
  /// Maintient une seule session GNSS/Fused ininterrompue pour laisser le signal converger ;
  /// écarte les mesures de chauffe avant [warmup] si au moins 3 mesures suivent (tout en gardant `isMock`).
  /// Repli sur [obtain] en boucle si le flux continu n'est pas disponible (tests unitaires).
  static Future<({List<GpsFix> mesures, String? error})> echantillonner({
    Duration duree = const Duration(seconds: 15),
    int maxMesures = 15,
    Duration intervalleMin = const Duration(milliseconds: 700),
    Duration? warmup,
    void Function(GpsFix mesure)? onMesure,
  }) async {
    final verif = await _verifierServiceEtPermission();
    if (verif.error != null) {
      return (mesures: const <GpsFix>[], error: verif.error);
    }

    if (!await fluxSupporte()) {
      return _echantillonnerParBoucle(
        duree: duree,
        maxMesures: maxMesures,
        onMesure: onMesure,
      );
    }

    final dureeWarmup = warmup ??
        (duree < const Duration(seconds: 4) ? Duration.zero : const Duration(milliseconds: 2500));
    final debut = DateTime.now();
    final mesuresWarmup = <GpsFix>[];
    final mesuresApresWarmup = <GpsFix>[];
    GpsFix? derniereMesure;
    final completer = Completer<({bool fallback, String? error})>();
    StreamSubscription<GpsFix>? sub;
    Timer? timer;
    DateTime? dernierAjout;

    void terminer({bool fallback = false, String? error}) {
      if (completer.isCompleted) return;
      timer?.cancel();
      sub?.cancel();
      completer.complete((fallback: fallback, error: error));
    }

    timer = Timer(duree, () => terminer());

    try {
      sub = fluxMesures().listen(
        (fix) {
          final now = DateTime.now();
          if (!fix.isMock) {
            if (derniereMesure != null && fix.estDoublonDe(derniereMesure!)) return;
            if (dernierAjout != null && now.difference(dernierAjout!) < intervalleMin) {
              return;
            }
          }
          dernierAjout = now;
          derniereMesure = fix;
          if (now.difference(debut) < dureeWarmup) {
            mesuresWarmup.add(fix);
          } else {
            mesuresApresWarmup.add(fix);
          }
          onMesure?.call(fix);
          if (mesuresApresWarmup.length >= maxMesures) {
            terminer();
          }
        },
        onError: (Object err) {
          if (err is MissingPluginException &&
              mesuresWarmup.isEmpty &&
              mesuresApresWarmup.isEmpty) {
            terminer(fallback: true);
          } else if (err is PlatformException) {
            terminer(error: err.message ?? _msgSignalFaible);
          } else {
            terminer(error: _msgSignalFaible);
          }
        },
        onDone: () {
          if (mesuresWarmup.isEmpty && mesuresApresWarmup.isEmpty) {
            terminer(fallback: true);
          } else {
            terminer();
          }
        },
      );
    } on MissingPluginException {
      terminer(fallback: true);
    }

    final res = await completer.future;
    if (res.fallback) {
      return _echantillonnerParBoucle(
        duree: duree,
        maxMesures: maxMesures,
        onMesure: onMesure,
      );
    }
    final mesures = mesuresApresWarmup.length >= 3
        ? <GpsFix>[
            // Anti-fraude : un faux GPS observé pendant le warm-up n'est jamais masqué.
            ...mesuresWarmup.where((m) => m.isMock),
            ...mesuresApresWarmup,
          ]
        : <GpsFix>[...mesuresWarmup, ...mesuresApresWarmup];
    return (
      mesures: mesures,
      error: mesures.isEmpty
          ? (res.error ?? 'Impossible d’obtenir la position GPS.')
          : null,
    );
  }

  static Future<({List<GpsFix> mesures, String? error})> _echantillonnerParBoucle({
    required Duration duree,
    required int maxMesures,
    void Function(GpsFix mesure)? onMesure,
  }) async {
    final mesures = <GpsFix>[];
    final fin = DateTime.now().add(duree);
    String? derniereErreur;
    while (DateTime.now().isBefore(fin) && mesures.length < maxMesures) {
      final r = await obtain(fresh: true);
      if (r.position != null) {
        mesures.add(r.position!);
        onMesure?.call(r.position!);
      } else {
        derniereErreur = r.error;
        if (mesures.isEmpty) break;
      }
      await Future<void>.delayed(const Duration(milliseconds: 800));
    }
    return (
      mesures: mesures,
      error: mesures.isEmpty
          ? (derniereErreur ?? 'Impossible d’obtenir la position GPS.')
          : null,
    );
  }
}
