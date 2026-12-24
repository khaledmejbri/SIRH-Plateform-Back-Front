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

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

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

    /** Score de qualité (plus petit = meilleur) : pénalise NETWORK_PROVIDER seul, souvent biaisé en intérieur. */
    private fun accuracyScore(location: Location): Float {
        val acc = if (location.hasAccuracy()) location.accuracy else 999f
        val networkPenalty = if (location.provider == LocationManager.NETWORK_PROVIDER) 15f else 0f
        return acc + networkPenalty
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
     * Flux continu haute précision (FusedLocationProviderClient avec repli LocationManager) :
     * garde la puce GNSS / fusion active sans coupure pour la pose 15 s, le préchauffage pointage et le test terrain.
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

        fun emitIfFresh(location: Location) {
            if (!active) return
            // Anti-fraude : un faux GPS est toujours remonté immédiatement ; les fixes normaux périmés (> 8 s) sont ignorés.
            if (!isMock(location) && locationAgeMs(location) > 8_000L) return
            mainHandler.post {
                if (active) {
                    events.success(locationMap(location))
                }
            }
        }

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
                activeStreamStopper = {
                    active = false
                    try {
                        client.removeLocationUpdates(callback)
                    } catch (_: Exception) {
                    }
                }
                return
            } catch (_: Exception) {
                // Repli transparent vers LocationManager si Play Services échoue.
            }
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
     * Acquisition ponctuelle avec fenêtre de convergence (3,5 s) :
     * - ne renvoie plus un cache NETWORK_PROVIDER imprécis ou périmé ;
     * - utilise FusedLocationProviderClient (Play Services) avec repli LocationManager ;
     * - n'interrompt plus l'écoute au 1er fix réseau <= 25 m (souvent biaisé de 30-50 m en intérieur).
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
                    locationAgeMs(loc) < 8_000L &&
                    loc.hasAccuracy() &&
                    loc.accuracy <= 10f &&
                    loc.provider != LocationManager.NETWORK_PROVIDER
            }.minByOrNull { accuracyScore(it) }
        } else {
            null
        }

        // Cache utilisé uniquement s'il est très récent (< 8 s), très précis (<= 10 m) et hors NETWORK_PROVIDER seul.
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
        var stopUpdates: (() -> Unit)? = null
        lateinit var graceRunnable: Runnable
        lateinit var timeoutRunnable: Runnable

        fun cleanup() {
            mainHandler.removeCallbacks(graceRunnable)
            mainHandler.removeCallbacks(timeoutRunnable)
            stopUpdates?.invoke()
            stopUpdates = null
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
            // Un faux GPS est toujours détecté et transmis immédiatement (zéro contournement).
            if (isMock(location)) {
                deliverSuccess(location)
                return
            }
            // Ignore les positions périmées rejouées par Android au démarrage de l'écoute.
            val maxAgeMs = if (fresh) 8_000L else 10_000L
            if (locationAgeMs(location) > maxAgeMs) return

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

        graceRunnable = Runnable {
            if (delivered) return@Runnable
            graceElapsed = true
            val best = bestLocation
            if (best != null) {
                deliverSuccess(best)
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
                stopUpdates = {
                    try {
                        client.removeLocationUpdates(callback)
                    } catch (_: Exception) {
                    }
                }
                started = true
            } catch (_: Exception) {
                started = false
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
            stopUpdates = {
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
        )

    /** Position fournie par une appli de faux GPS (D-P01 / D-P02). */
    @Suppress("DEPRECATION")
    private fun isMock(location: Location): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) location.isMock else location.isFromMockProvider
}
