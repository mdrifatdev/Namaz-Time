import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("kotlin-android")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
}

// Release signing: uses key.properties (created in CI from GitHub Secrets)
// when present, so every build is signed with the SAME permanent release
// key and phone updates work. Falls back to the debug key for local runs.
val keystoreProperties = Properties()
val keystorePropertiesFile = rootProject.file("key.properties")
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

android {
    namespace = "com.mdrifatdev.namaztime"
    // Android 17 (API 37). Flutter 3.35.7 defaults to 36; overridden
    // here so the app targets Android 17. gradle.properties carries
    // android.suppressUnsupportedCompileSdk=37 because AGP 8.9.1
    // officially supports compileSdk up to 36.
    compileSdk = 37
    ndkVersion = flutter.ndkVersion

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
        // Required by flutter_local_notifications (uses java.time APIs):
        // without this the release build fails at :app:checkReleaseAarMetadata
        // with "requires core library desugaring to be enabled for :app".
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = JavaVersion.VERSION_11.toString()
    }

    defaultConfig {
        applicationId = "com.mdrifatdev.namaztime"
        minSdk = flutter.minSdkVersion
        targetSdk = 37 // Android 17 (see compileSdk note above)
        versionCode = flutter.versionCode
        versionName = flutter.versionName

        // Size: ship arm64-v8a only. The default fat APK bundles 3 ABIs
        // (arm64, armeabi-v7a, x86_64) and was ~50 MB; arm64 alone is ~18 MB
        // and runs on nearly all modern Android phones.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        create("release") {
            if (keystorePropertiesFile.exists()) {
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                storeFile = keystoreProperties.getProperty("storeFile")?.let { file(it) }
                storePassword = keystoreProperties.getProperty("storePassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = if (keystorePropertiesFile.exists()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
}

flutter {
    source = "../.."
}
