import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
}

// Single source of truth for the version: the manifest and the APK file name both use it.
val appVersionName = "0.2.6.3"
val appVersionCode = 27

// v0.2.5.1: 固定长期签名。keystore/ 里放一把不会换的 key，debug 与 release 共用它，
// 这样以后覆盖安装不会因为签名变化而丢数据（本地 ROM、最高分、收藏都留在 data 目录）。
val keystoreDir = rootProject.file("keystore")
val keystoreFile = File(keystoreDir, "wanban-release.jks")
val keystoreProps = Properties().apply {
    val props = File(keystoreDir, "wanban-release.properties")
    if (props.exists()) props.inputStream().use { load(it) }
}
val hasFixedSigning = keystoreFile.exists()

android {
    namespace = "tv.wanban.arcade"
    compileSdk = 35

    defaultConfig {
        applicationId = "tv.wanban.arcade"
        minSdk = 23
        targetSdk = 28
        versionCode = appVersionCode
        versionName = appVersionName
    }

    signingConfigs {
        create("wanbanFixed") {
            if (hasFixedSigning) {
                storeFile = keystoreFile
                storePassword = keystoreProps.getProperty("storePassword", "")
                keyAlias = keystoreProps.getProperty("keyAlias", "wanban")
                keyPassword = keystoreProps.getProperty("keyPassword", "")
            }
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a")
            isUniversalApk = false
        }
    }

    // v0.2.5.1: 大厅要显示版本号，需要生成 BuildConfig。
    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        jniLibs {
            // The FCEUmm core is opened by absolute path from nativeLibraryDir, so
            // keep the .so extracted on disk instead of mapping it out of the APK.
            useLegacyPackaging = true
        }
    }

    buildTypes {
        getByName("debug") {
            // 没生成过 keystore 时保持默认 debug 签名，构建不会因为缺文件而失败。
            if (hasFixedSigning) signingConfig = signingConfigs.getByName("wanbanFixed")
        }
        getByName("release") {
            isMinifyEnabled = false
            if (hasFixedSigning) signingConfig = signingConfigs.getByName("wanbanFixed")
        }
    }

    testOptions { unitTests.isReturnDefaultValues = true }

    // This TV debug APK is installed directly; keep the existing target behavior.
    // Revisit the target SDK and its behavior changes before any store release.
    lint { disable += "ExpiredTargetSdkVersion" }
}

dependencies { testImplementation("junit:junit:4.13.2") }

// Ship versioned artifact names: WanbanTV-arm64-v0.2.1-debug.apk.
androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            val impl = output as com.android.build.api.variant.impl.VariantOutputImpl
            val abi = impl.filters
                .firstOrNull { it.filterType == com.android.build.api.variant.FilterConfiguration.FilterType.ABI }
                ?.identifier
                ?: "universal"
            // "arm64-v8a" -> "arm64": the artifact name carries the short ABI tag.
            val shortAbi = when {
                abi.startsWith("arm64") -> "arm64"
                abi.startsWith("armeabi") -> "arm"
                abi.startsWith("x86_64") -> "x86_64"
                abi.startsWith("x86") -> "x86"
                else -> abi
            }
            impl.outputFileName.set("WanbanTV-$shortAbi-v$appVersionName-${variant.buildType}.apk")
        }
    }
}
