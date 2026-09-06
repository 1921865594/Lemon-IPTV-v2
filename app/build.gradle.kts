import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.jetbrains.kotlin.android)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

val keystorePropertiesFile = rootProject.file("key.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

android {
    namespace = "top.yogiczy.lemonlnch"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lemoniptv.lite"
        minSdk = 28
        targetSdk = 34
        versionCode = 101
        versionName = "1.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Android 9 已支持原生 VectorDrawable，无需额外 support-vector 运行时。
        vectorDrawables {
            useSupportLibrary = false
        }

        // 目标设备为 Android TV/盒子，优先保留 ARM 两种 ABI。移除 x86_64 可明显减少 FFmpeg 原生库体积，
        // 同时不牺牲绝大多数 ARM Android 9 设备兼容性。
        ndk {
            abiFilters.addAll(listOf("armeabi-v7a", "arm64-v8a"))
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions {
        jvmTarget = "1.8"
    }
    buildFeatures {
        // AIDL 已替换为手写 Binder Stub/Proxy，避免 AndroidIDE Build Tools 34.0.0 AIDL 编译器兼容问题。
        compose = true
        // 项目未读取 BuildConfig，关闭其生成可以进一步减少无用字节码。
        buildConfig = false
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1,NOTICE*,LICENSE*}"
        }
        // 本地 libs/*.aar 若含 FFmpeg JNI，会与 Jellyfin media3-ffmpeg-decoder 重复
        jniLibs {
            pickFirsts += "**/libffmpegJNI.so"
            // 压缩 APK 中的原生库，降低最终 APK 下载/分发体积。
            // Android 9 安装阶段负责解包，不把解压成本放到应用首屏。
            useLegacyPackaging = true
        }
    }
    // 仅在密钥库文件真实存在时配置 release 签名，否则 release 使用 debug 签名，避免 packageRelease 因缺失 keystore.jks 失败
    val keystorePath = System.getenv("KEYSTORE")
        ?: keystoreProperties.getProperty("storeFile")
        ?: "keystore.jks"
    val keystoreFile = file(keystorePath)
    val hasReleaseKeystore = keystoreFile.exists()

    if (hasReleaseKeystore) {
        signingConfigs {
            create("release") {
                storeFile = keystoreFile
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                    ?: keystoreProperties.getProperty("storePassword")
                keyAlias = System.getenv("KEY_ALIAS")
                    ?: keystoreProperties.getProperty("keyAlias")
                keyPassword = System.getenv("KEY_PASSWORD")
                    ?: keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.kotlinx.collections.immutable)
    // 仅保留实际使用的 Material Icons Core，去掉体积更大的 extended 图标集合。
    implementation(libs.androidx.material.icons.core)

    // TV Compose
    implementation(libs.androidx.tv.foundation)
    implementation(libs.androidx.tv.material)

    // 播放器（Jellyfin FFmpeg 扩展与 media3 主版本须一致，用于广电类 AC3/DTS 等音轨）
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.exoplayer.rtsp)
    implementation(libs.jellyfin.media3.ffmpeg.decoder)

    // 序列化
    implementation(libs.kotlinx.serialization)

    // 网络请求
    implementation(libs.okhttp)
    implementation(libs.androidasync)

    // 二维码
    implementation(libs.qrose)

    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar"))))

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}