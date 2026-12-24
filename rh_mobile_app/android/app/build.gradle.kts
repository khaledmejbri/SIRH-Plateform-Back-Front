import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("kotlin-android")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
}

val keystoreProperties = Properties().apply {
    val file = rootProject.file("key.properties")
    if (file.exists()) {
        FileInputStream(file).use { load(it) }
    }
}

val cmKeystorePath: String? = System.getenv("CM_KEYSTORE_PATH")
    ?: keystoreProperties.getProperty("storeFile")
val cmKeystorePassword: String? = System.getenv("CM_KEYSTORE_PASSWORD")
    ?: keystoreProperties.getProperty("storePassword")
val cmKeyAlias: String? = System.getenv("CM_KEY_ALIAS")
    ?: keystoreProperties.getProperty("keyAlias")
val cmKeyPassword: String? = System.getenv("CM_KEY_PASSWORD")
    ?: keystoreProperties.getProperty("keyPassword")
val hasReleaseSigning = !cmKeystorePath.isNullOrBlank() &&
    !cmKeystorePassword.isNullOrBlank() &&
    !cmKeyAlias.isNullOrBlank() &&
    !cmKeyPassword.isNullOrBlank()

android {
    namespace = "com.example.rh_mobile_app"
    compileSdk = 36
    ndkVersion = flutter.ndkVersion

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    defaultConfig {
        applicationId = "tn.agua.rhconnect"
        // You can update the following values to match your application needs.
        // For more information, see: https://flutter.dev/to/review-gradle-config.
        minSdk = 24
        targetSdk = 34
        versionCode = flutter.versionCode
        versionName = flutter.versionName
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(cmKeystorePath!!)
                storePassword = cmKeystorePassword
                keyAlias = cmKeyAlias
                keyPassword = cmKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            manifestPlaceholders["usesCleartextTraffic"] = "true"
        }
        release {
            manifestPlaceholders["usesCleartextTraffic"] = "false"
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            } else {
                if (System.getenv("REQUIRE_RELEASE_SIGNING") == "true") {
                    throw GradleException(
                        "Release signing keystore is required when REQUIRE_RELEASE_SIGNING=true."
                    )
                }
                // Fallback to debug signing only for local/unsigned dev builds.
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }
}

flutter {
    source = "../.."
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")
    // FusedLocationProviderClient (GNSS + Wi-Fi + capteurs + filtre de Kalman) — meilleure stabilité GPS en intérieur/extérieur.
    implementation("com.google.android.gms:play-services-location:21.3.0")
}
