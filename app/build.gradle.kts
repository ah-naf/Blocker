plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.example.blocker"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.example.blocker"
        minSdk = 29
        targetSdk = 34
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "1.0"
    }

    // CI sets KEYSTORE_PATH etc. for a stable release key; otherwise fall back to debug key so APK installs.
    signingConfigs {
        System.getenv("KEYSTORE_PATH")?.let {
            create("release") {
                storeFile = file(it)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        // Separate package so local installDebug never replaces the App Tester (release) install.
        debug {
            applicationIdSuffix = ".dev"
            buildConfigField("long", "WAIT_MS", "5000L") // 5 s cooldown for testing
        }
        release {
            buildConfigField("long", "WAIT_MS", "600000L") // 10 min cooldown
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    testImplementation(libs.junit)
}
