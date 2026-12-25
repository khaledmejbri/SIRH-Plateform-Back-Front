package com.example.rh_mobile_app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.Granularity
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    private val channelName = "rh_connect/location"
    private val streamChannelName = "rh_connect/location_stream"

    private var activeStreamStopper: (() -> Unit)? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, channelName)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "isLocationEnabled" -> {
                        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
                        result.success(isLocationServiceEnabled(lm))
                    }
                    "supportsLocationStream" -> result.success(true)
                    // D-P37 : ouvre directement les réglages de localisation Android.
                    "openLocationSettings" -> {
                        val opened = try {
                            startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                            true
                        } catch (_: Exception) {
                            try {
                                startActivity(Intent(Settings.ACTION_SETTINGS))
                                true
                            } catch (_: Exception) {
                                false
                            }
                        }
                        result.success(opened)
                    }
                    // fresh = true : ignore toute position en cache (pose du site / nouvelle tentative).
                    "getCurrentPosition" -> obtainPosition(result, call.argument<Boolean>("fresh") == true)
                    else -> result.notImplemented()
                }
            }

        EventChannel(flutterEngine.dartExecutor.binaryMessenger, streamChannelName)
            .setStreamHandler(object : EventChannel.StreamHandler {
                override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
                    if (events != null) {
                        startLocationStream(events)
                    }
                }

                override fun onCancel(arguments: Any?) {
                    stopLocationStream()
                }
            })

        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "rh_connect/device")
            .setMethodCallHandler { call, result ->
                if (call.method == "isEmulator") {
                    result.success(isEmulator())
                } else {
                    result.notImplemented()
                }
            }
    }

    override fun onDestroy() {
        stopLocationStream()
        super.onDestroy()
    }

    private fun isEmulator(): Boolean {
        val fingerprint = Build.FINGERPRINT
        val model = Build.MODEL
        val product = Build.PRODUCT
        val hardware = Build.HARDWARE
        return fingerprint.startsWith("generic") ||
            fingerprint.startsWith("unknown") ||
            model.contains("google_sdk") ||
            model.contains("Emulator") ||
            model.contains("Android SDK built for") ||
            hardware.contains("goldfish") ||
            hardware.contains("ranchu") ||
            product.contains("sdk") ||
            product.contains("emulator") ||
            product.contains("vbox")
    }

    @Suppress("DEPRECATION")
    private fun isLocationServiceEnabled(lm: LocationManager): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }

    private fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

    private fun hasLocationPermission(): Boolean {
        val coarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return hasFineLocationPermission() || coarse
    }

    /** Vrai si la mesure provient du GNSS pur ou d'une source fusionnée fine (altitude + <= 12 m, hors réseau). */
    private fun isGnssLocation(location: Location): Boolean =
        location.provider == LocationManager.GPS_PROVIDER ||
            (location.provider != LocationManager.NETWORK_PROVIDER &&
                location.hasAltitude() &&
                location.hasAccuracy() &&
                location.accuracy <= 12f)

    private fun isPlayServicesAvailable(): Boolean = try {
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(this) == ConnectionResult.SUCCESS
    } catch (_: Exception) {
        false
    }

    private fun locationAgeMs(location: Location): Long {
        val elapsedNanos = location.elapsedRealtimeNanos
        if (elapsedNanos > 0L) {
            val delta = SystemClock.elapsedRealtimeNanos() - elapsedNanos
            return if (delta >= 0L) delta / 1_000_000L else 0L
        }
        val wallDelta = System.currentTimeMillis() - location.time
        return if (wallDelta >= 0L) wallDelta else 0L
    }

    /** Score de qualité (plus petit = meilleur) : favorise GPS_PROVIDER (-4 m) et pénalise NETWORK_PROVIDER (+15 m). */
    private fun accuracyScore(location: Location): Float {
        val acc = if (location.hasAccuracy()) location.accuracy else 999f
        val providerAdjust = when (location.provider) {
            LocationManager.GPS_PROVIDER -> -4f
            LocationManager.NETWORK_PROVIDER -> 15f
            else -> 0f
        }
        return acc + providerAdjust
    }

    private fun buildHighAccuracyRequest(): LocationRequest =
        LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
            .setMinUpdateIntervalMillis(500L)
            .setGranularity(Granularity.GRANULARITY_FINE)
            .setWaitForAccurateLocation(true)
            .setMaxUpdateAgeMillis(2_000L)
            .build()

    private fun enabledLocationManagerProviders(lm: LocationManager): List<String> =
        buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }.filter { p ->
            try {
                lm.allProviders.contains(p) && lm.isProviderEnabled(p)
            } catch (_: Exception) {
                false
            }
        }

    /**
     * Filtre anti-biais Wi-Fi / NLP (D-P42) :
     * mémorise le dernier fix GNSS pur et rejette les fixes fusionnés/réseau moins précis
     * ou décalés de plus de 15 m tant que ce GNSS a moins de 3 s.
     * Un faux GPS (isMock) n'est JAMAIS filtré.
     */
    private class GnssAntiBiasFilter(private val maxAgeMs: Long) {
        private var lastGnssLocation: Location? = null
        private var lastGnssElapsedNanos: Long = 0L

        fun shouldAccept(location: Location, isMock: Boolean, ageMs: Long): Boolean {
            if (isMock) return true
            if (ageMs > maxAgeMs) return false
            val nowNanos = SystemClock.elapsedRealtimeNanos()
            if (location.provider == LocationManager.GPS_PROVIDER) {
                if (location.hasAccuracy() && location.accuracy <= 20f) {
                    lastGnssLocation = location
                    lastGnssElapsedNanos = nowNanos
                }
                return true
            }
            val lastGnss = lastGnssLocation
            if (lastGnss != null && lastGnss.hasAccuracy() && lastGnss.accuracy <= 15f) {
                val gnssAgeMs = (nowNanos - lastGnssElapsedNanos) / 1_000_000L
                if (gnssAgeMs in 0L..2_999L) {
                    val lessAccurate = !location.hasAccuracy() || location.accuracy > lastGnss.accuracy + 3f
                    val jumped = location.distanceTo(lastGnss) > 15f
                    if (lessAccurate || jumped) return false
                }
            }
            return true
        }
    }

    /**
     * Flux continu haute précision (D-P42) :
     * écoute simultanée FusedLocationProviderClient + LocationManager.GPS_PROVIDER quand Play Services est dispo,
     * avec filtrage anti-biais Wi-Fi/NLP.
     */
    @SuppressLint("MissingPermission")
    private fun startLocationStream(events: EventChannel.EventSink) {
        stopLocationStream()
        if (!hasLocationPermission()) {
            events.error("PERMISSION", "Localisation non autorisée", null)
            events.endOfStream()
            return
        }
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!isLocationServiceEnabled(lm)) {
            events.error("DISABLED", "GPS désactivé", null)
            events.endOfStream()
            return
        }

        val mainHandler = Handler(Looper.getMainLooper())
        var active = true
        val filter = GnssAntiBiasFilter(maxAgeMs = 6_000L)

        fun emitIfFresh(location: Location) {
            if (!active) return
            // Anti-fraude : un faux GPS est toujours remonté immédiatement sans filtre.
            if (!filter.shouldAccept(location, isMock(location), locationAgeMs(location))) return
            mainHandler.post {
                if (active) {
                    events.success(locationMap(location))
                }
            }
        }

        val stoppers = mutableListOf<() -> Unit>()
        var fusedStarted = false

        if (isPlayServicesAvailable()) {
            try {
                val client: FusedLocationProviderClient = LocationServices.getFusedLocationProviderClient(this)
                val callback = object : LocationCallback() {
                    override fun onLocationResult(locationResult: LocationResult) {
                        for (loc in locationResult.locations) {
                            emitIfFresh(loc)
                        }
                    }
                }
                client.requestLocationUpdates(buildHighAccuracyRequest(), callback, Looper.getMainLooper())
                stoppers.add {
                    try {
                        client.removeLocationUpdates(callback)
                    } catch (_: Exception) {
                    }
                }
                fusedStarted = true
            } catch (_: Exception) {
                fusedStarted = false
            }

            if (fusedStarted && hasFineLocationPermission()) {
                val gpsEnabled = try {
                    lm.allProviders.contains(LocationManager.GPS_PROVIDER) &&
                        lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
                } catch (_: Exception) {
                    false
                }
                if (gpsEnabled) {
                    val gpsListener = object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            emitIfFresh(location)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                        override fun onProviderEnabled(provider: String) {}
                        override fun onProviderDisabled(provider: String) {}
                    }
                    try {
                        lm.requestLocationUpdates(
                            LocationManager.GPS_PROVIDER,
                            500L,
                            0f,
                            gpsListener,
                            Looper.getMainLooper(),
                        )
                        stoppers.add {
                            try {
                                lm.removeUpdates(gpsListener)
                            } catch (_: Exception) {
                            }
                        }
                    } catch (_: SecurityException) {
                    } catch (_: IllegalArgumentException) {
                    }
                }
            }
        }

        if (fusedStarted) {
            activeStreamStopper = {
                active = false
                for (stopper in stoppers) stopper()
            }
            return
        }

        val providers = enabledLocationManagerProviders(lm)
        if (providers.isEmpty()) {
            events.error("DISABLED", "La localisation est désactivée. Activez le GPS pour pointer.", null)
            events.endOfStream()
            return
        }

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                emitIfFresh(location)
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }

        var subscribed = 0
        for (provider in providers) {
            try {
                lm.requestLocationUpdates(provider, 500L, 0f, listener, Looper.getMainLooper())
                subscribed++
            } catch (_: SecurityException) {
            } catch (_: IllegalArgumentException) {
            }
        }
        if (subscribed == 0) {
            events.error("PERMISSION", "Localisation non autorisée", null)
            events.endOfStream()
            return
        }
        activeStreamStopper = {
            active = false
            try {
                lm.removeUpdates(listener)
            } catch (_: Exception) {
            }
        }
    }

    private fun stopLocationStream() {
        val stopper = activeStreamStopper
        activeStreamStopper = null
        stopper?.invoke()
    }

    /**
     * Acquisition ponctuelle double source avec grâce adaptative (3,5 s -> 6,5 s, timeout 12 s) :
     * - ne renvoie jamais un cache NETWORK_PROVIDER ou périmé (>= 6 s) ;
     * - écoute FusedLocationProviderClient + GPS_PROVIDER en parallèle avec filtre anti-biais ;
     * - prolonge automatiquement jusqu'à 6,5 s si la meilleure précision dépasse 15 m à 3,5 s.
     */
    @SuppressLint("MissingPermission")
    private fun obtainPosition(result: MethodChannel.Result, fresh: Boolean = false) {
        if (!hasLocationPermission()) {
            result.error("PERMISSION", "Localisation non autorisée", null)
            return
        }

        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!isLocationServiceEnabled(lm)) {
            result.error("DISABLED", "GPS désactivé", null)
            return
        }

        val providersCandidats = enabledLocationManagerProviders(lm)
        val freshCached = if (!fresh) {
            providersCandidats.mapNotNull { provider ->
                try {
                    lm.getLastKnownLocation(provider)
                } catch (_: SecurityException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            }.filter { loc ->
                !isMock(loc) &&
                    locationAgeMs(loc) < 6_000L &&
                    loc.hasAccuracy() &&
                    loc.accuracy <= 10f &&
                    isGnssLocation(loc)
            }.minByOrNull { accuracyScore(it) }
        } else {
            null
        }

        // Cache utilisé uniquement s'il est très récent (< 6 s), très précis (<= 10 m) et GNSS (jamais NETWORK_PROVIDER).
        if (freshCached != null) {
            result.success(locationMap(freshCached))
            return
        }

        val mainHandler = Handler(Looper.getMainLooper())
        val startNanos = SystemClock.elapsedRealtimeNanos()
        var delivered = false
        var bestLocation: Location? = null
        var preciseCount = 0
        var graceElapsed = false
        val stoppers = mutableListOf<() -> Unit>()
        val filter = GnssAntiBiasFilter(maxAgeMs = 8_000L)
        lateinit var graceRunnable: Runnable
        lateinit var extendedGraceRunnable: Runnable
        lateinit var timeoutRunnable: Runnable

        fun cleanup() {
            mainHandler.removeCallbacks(graceRunnable)
            mainHandler.removeCallbacks(extendedGraceRunnable)
            mainHandler.removeCallbacks(timeoutRunnable)
            val snapshot = stoppers.toList()
            stoppers.clear()
            for (stopper in snapshot) stopper()
        }

        fun deliverSuccess(location: Location) {
            if (delivered) return
            delivered = true
            cleanup()
            result.success(locationMap(location))
        }

        fun deliverError(code: String, message: String) {
            if (delivered) return
            delivered = true
            cleanup()
            result.error(code, message, null)
        }

        fun handleFix(location: Location) {
            if (delivered) return
            val mock = isMock(location)
            // Un faux GPS est toujours détecté et transmis immédiatement (zéro contournement).
            if (mock) {
                deliverSuccess(location)
                return
            }
            if (!filter.shouldAccept(location, mock, locationAgeMs(location))) return

            val currentBest = bestLocation
            if (currentBest == null || accuracyScore(location) < accuracyScore(currentBest)) {
                bestLocation = location
            }

            val isNetworkOnly = location.provider == LocationManager.NETWORK_PROVIDER
            val elapsedMs = (SystemClock.elapsedRealtimeNanos() - startNanos) / 1_000_000L
            if (!isNetworkOnly && location.hasAccuracy() && location.accuracy <= 10f) {
                preciseCount++
            }

            val converged = !isNetworkOnly && elapsedMs >= 1_200L && (
                preciseCount >= 2 || (location.hasAccuracy() && location.accuracy <= 6f)
            )
            if (converged || graceElapsed) {
                deliverSuccess(bestLocation ?: location)
            }
        }

        extendedGraceRunnable = Runnable {
            if (delivered) return@Runnable
            graceElapsed = true
            val best = bestLocation
            if (best != null) {
                deliverSuccess(best)
            }
        }

        graceRunnable = Runnable {
            if (delivered) return@Runnable
            val best = bestLocation
            if (best != null && best.hasAccuracy() && best.accuracy <= 15f) {
                deliverSuccess(best)
            } else {
                // Prolongation adaptative de 3,5 s à 6,5 s pour laisser converger la puce GNSS.
                mainHandler.postDelayed(extendedGraceRunnable, 3_000L)
            }
        }

        timeoutRunnable = Runnable {
            if (delivered) return@Runnable
            val best = bestLocation
            if (best != null) {
                deliverSuccess(best)
            } else {
                deliverError(
                    "TIMEOUT",
                    "Signal de localisation faible en intérieur. Rapprochez-vous d’une fenêtre ou de la borne écran et réessayez.",
                )
            }
        }

        var started = false
        if (isPlayServicesAvailable()) {
            try {
                val client: FusedLocationProviderClient = LocationServices.getFusedLocationProviderClient(this)
                val callback = object : LocationCallback() {
                    override fun onLocationResult(locationResult: LocationResult) {
                        for (loc in locationResult.locations) {
                            handleFix(loc)
                        }
                    }
                }
                client.requestLocationUpdates(buildHighAccuracyRequest(), callback, Looper.getMainLooper())
                stoppers.add {
                    try {
                        client.removeLocationUpdates(callback)
                    } catch (_: Exception) {
                    }
                }
                started = true
            } catch (_: Exception) {
                started = false
            }

            if (started && hasFineLocationPermission()) {
                val gpsEnabled = try {
                    lm.allProviders.contains(LocationManager.GPS_PROVIDER) &&
                        lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
                } catch (_: Exception) {
                    false
                }
                if (gpsEnabled) {
                    val gpsListener = object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            handleFix(location)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                        override fun onProviderEnabled(provider: String) {}
                        override fun onProviderDisabled(provider: String) {}
                    }
                    try {
                        lm.requestLocationUpdates(
                            LocationManager.GPS_PROVIDER,
                            500L,
                            0f,
                            gpsListener,
                            Looper.getMainLooper(),
                        )
                        stoppers.add {
                            try {
                                lm.removeUpdates(gpsListener)
                            } catch (_: Exception) {
                            }
                        }
                    } catch (_: SecurityException) {
                    } catch (_: IllegalArgumentException) {
                    }
                }
            }
        }

        if (!started) {
            if (providersCandidats.isEmpty()) {
                result.error(
                    "DISABLED",
                    "La localisation est désactivée. Activez le GPS pour pointer.",
                    null,
                )
                return
            }
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    handleFix(location)
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            var subscribed = 0
            for (provider in providersCandidats) {
                try {
                    lm.requestLocationUpdates(provider, 500L, 0f, listener, Looper.getMainLooper())
                    subscribed++
                } catch (_: SecurityException) {
                } catch (_: IllegalArgumentException) {
                }
            }
            if (subscribed == 0) {
                deliverError("PERMISSION", "Localisation non autorisée")
                return
            }
            stoppers.add {
                try {
                    lm.removeUpdates(listener)
                } catch (_: Exception) {
                }
            }
        }

        mainHandler.postDelayed(graceRunnable, 3_500L)
        mainHandler.postDelayed(timeoutRunnable, 12_000L)
    }

    private fun locationMap(location: Location): Map<String, Any?> =
        mapOf(
            "latitude" to location.latitude,
            "longitude" to location.longitude,
            "accuracyMeters" to if (location.hasAccuracy()) location.accuracy.toDouble() else null,
            "isMock" to isMock(location),
            "timestampMs" to location.time,
            "provider" to location.provider,
            "isGnss" to isGnssLocation(location),
            "elapsedAgeMs" to locationAgeMs(location),
            "speedMps" to if (location.hasSpeed()) location.speed.toDouble() else null,
        )

    /** Position fournie par une appli de faux GPS (D-P01 / D-P02). */
    @Suppress("DEPRECATION")
    private fun isMock(location: Location): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) location.isMock else location.isFromMockProvider
}
