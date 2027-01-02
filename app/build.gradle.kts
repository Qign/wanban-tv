import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
}

// Single source of truth for the version: the manifest and the APK file name both use it.
val appVersionName = "0.5.6.10"
val appVersionCode = 105

// v0.2.5.1: 鍥哄畾闀挎湡绛惧悕銆俴eystore/ 閲屾斁涓€鎶婁笉浼氭崲鐨?key锛宒ebug 涓?release 鍏辩敤瀹冿紝
// 杩欐牱浠ュ悗瑕嗙洊瀹夎涓嶄細鍥犱负绛惧悕鍙樺寲鑰屼涪鏁版嵁锛堟湰鍦?ROM銆佹渶楂樺垎銆佹敹钘忛兘鐣欏湪 data 鐩綍锛夈€?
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
        testInstrumentationRunner = "tv.wanban.testing.PlatformPilotInstrumentation"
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

    // v0.2.5.1: 澶у巺瑕佹樉绀虹増鏈彿锛岄渶瑕佺敓鎴?BuildConfig銆?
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
            buildConfigField("boolean", "LEGACY_HALL",
                providers.gradleProperty("legacyHall").orNull.toBoolean().toString())
            // 娌＄敓鎴愯繃 keystore 鏃朵繚鎸侀粯璁?debug 绛惧悕锛屾瀯寤轰笉浼氬洜涓虹己鏂囦欢鑰屽け璐ャ€?
            if (hasFixedSigning) signingConfig = signingConfigs.getByName("wanbanFixed")
        }
        getByName("release") {
            buildConfigField("boolean", "LEGACY_HALL", "false")
            isMinifyEnabled = false
            if (hasFixedSigning) signingConfig = signingConfigs.getByName("wanbanFixed")
        }
    }

    testOptions { unitTests.isReturnDefaultValues = true }
    sourceSets.getByName("androidTest").assets.srcDir(layout.buildDirectory.dir("pilot-test-assets"))

    // This TV debug APK is installed directly; keep the existing target behavior.
    // Revisit the target SDK and its behavior changes before any store release.
    lint { disable += "ExpiredTargetSdkVersion" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // v0.4.0.3: 离线内置 H5（22 节奏接物 · TV）用 WebViewAssetLoader 把虚拟 https 域名
    // 映射到 APK 内的 assets，页面不出网就能加载；该 API 只存在于 androidx.webkit。
    implementation("androidx.webkit:webkit:1.11.0")
}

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
