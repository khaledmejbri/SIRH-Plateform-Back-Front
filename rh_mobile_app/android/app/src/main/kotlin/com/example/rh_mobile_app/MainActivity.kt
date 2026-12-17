package com.example.rh_mobile_app

import android.Manifest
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
import android.provider.Settings
import androidx.core.content.ContextCompat
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    private val channelName = "rh_connect/location"

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, channelName)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "isLocationEnabled" -> {
                        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
                        result.success(isLocationServiceEnabled(lm))
                    }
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
                    // fresh = true : ignore la dernière position connue (pose du site par moyenne, D-P03)
                    "getCurrentPosition" -> obtainPosition(result, call.argument<Boolean>("fresh") == true)
                    else -> result.notImplemented()
                }
            }
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "rh_connect/device")
            .setMethodCallHandler { call, result ->
                if (call.method == "isEmulator") {
                    result.success(isEmulator())
                } else {
                    result.notImplemented()
                }
            }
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

    private fun obtainPosition(result: MethodChannel.Result, fresh: Boolean = false) {
        val fine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            result.error("PERMISSION", "Localisation non autorisée", null)
            return
        }

        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!isLocationServiceEnabled(lm)) {
            result.error("DISABLED", "GPS désactivé", null)
            return
        }

        val providersCandidats = buildList {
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

        val last = providersCandidats.mapNotNull { provider ->
            try {
                lm.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }.maxByOrNull { it.time }

        // Dernière position très récente (< 15 s) : évite un cache périmé quand l'utilisateur se rapproche (D-P37).
        if (!fresh && last != null && System.currentTimeMillis() - last.time < 15_000) {
            result.success(locationMap(last))
            return
        }

        if (providersCandidats.isEmpty()) {
            if (last != null && !fresh && System.currentTimeMillis() - last.time < 60_000) {
                result.success(locationMap(last))
            } else {
                result.error(
                    "DISABLED",
                    "La localisation est désactivée. Activez le GPS pour pointer.",
                    null,
                )
            }
            return
        }

        // D-P38 : écoute simultanée FUSED + GPS + NETWORK (rapide et fiable en intérieur comme en extérieur).
        val mainHandler = Handler(Looper.getMainLooper())
        var delivered = false
        var bestLocation: Location? = null
        var graceElapsed = false
        lateinit var listener: LocationListener
        lateinit var graceRunnable: Runnable
        lateinit var timeoutRunnable: Runnable

        fun cleanup() {
            mainHandler.removeCallbacks(graceRunnable)
            mainHandler.removeCallbacks(timeoutRunnable)
            try {
                lm.removeUpdates(listener)
            } catch (_: Exception) {
            }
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

        listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (delivered) return
                val currentBest = bestLocation
                val estMeilleur = currentBest == null ||
                    (location.hasAccuracy() && (!currentBest.hasAccuracy() || location.accuracy < currentBest.accuracy))
                if (estMeilleur) {
                    bestLocation = location
                }
                // Fix précis (<= 25 m) : retour immédiat ; sinon après 3,5 s on renvoie dès qu'un fix indoor arrive.
                val precis = location.hasAccuracy() && location.accuracy <= 25f
                if (precis || graceElapsed) {
                    deliverSuccess(bestLocation ?: location)
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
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
            } else if (last != null && !fresh && System.currentTimeMillis() - last.time < 60_000) {
                deliverSuccess(last)
            } else {
                deliverError(
                    "TIMEOUT",
                    "Signal de localisation faible en intérieur. Rapprochez-vous d’une fenêtre ou de la borne écran et réessayez.",
                )
            }
        }

        try {
            var subscribed = 0
            for (provider in providersCandidats) {
                try {
                    lm.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
                    subscribed++
                } catch (_: SecurityException) {
                } catch (_: IllegalArgumentException) {
                }
            }
            if (subscribed == 0) {
                deliverError("PERMISSION", "Localisation non autorisée")
                return
            }
            mainHandler.postDelayed(graceRunnable, 3_500)
            mainHandler.postDelayed(timeoutRunnable, 12_000)
        } catch (e: SecurityException) {
            deliverError("PERMISSION", e.message ?: "Localisation non autorisée")
        } catch (e: Exception) {
            deliverError("ERROR", e.message ?: "Erreur localisation")
        }
    }

    private fun locationMap(location: Location): Map<String, Any?> =
        mapOf(
            "latitude" to location.latitude,
            "longitude" to location.longitude,
            "accuracyMeters" to if (location.hasAccuracy()) location.accuracy.toDouble() else null,
            "isMock" to isMock(location),
        )

    /** Position fournie par une appli de faux GPS (D-P01 / D-P02). */
    @Suppress("DEPRECATION")
    private fun isMock(location: Location): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) location.isMock else location.isFromMockProvider
}
