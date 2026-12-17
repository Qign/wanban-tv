plugins {
    id("com.android.application")
}

android {
    namespace = "tv.wanban.arcade"
    compileSdk = 35

    defaultConfig {
        applicationId = "tv.wanban.arcade"
        minSdk = 23
        targetSdk = 28
        versionCode = 7
        versionName = "0.1.6"
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a")
            isUniversalApk = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions { unitTests.isReturnDefaultValues = true }

    // This TV debug APK is installed directly; keep the existing target behavior.
    // Revisit the target SDK and its behavior changes before any store release.
    lint { disable += "ExpiredTargetSdkVersion" }
}

dependencies { testImplementation("junit:junit:4.13.2") }
