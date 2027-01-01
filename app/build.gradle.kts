import com.android.build.api.variant.HasHostTestsBuilder
import com.android.build.api.variant.HostTestBuilder
import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

val keystorePropertiesFile = rootProject.file("key.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

// Release signing is optional for local builds. Prefer an explicitly supplied
// keystore; when none is configured, sign the Release variant with the Android
// debug key so `assembleRelease` remains usable in Android IDE environments.
// The fallback APK is for local testing only and is not suitable for publishing
// or upgrading an app signed with a different production key.
val releaseStorePath = System.getenv("KEYSTORE")?.takeIf { it.isNotBlank() }
    ?: keystoreProperties.getProperty("storeFile")?.takeIf { it.isNotBlank() }
val releaseStoreFile = releaseStorePath?.let { rootProject.file(it) }
val releaseStorePassword = System.getenv("KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
    ?: keystoreProperties.getProperty("storePassword")?.takeIf { it.isNotBlank() }
val releaseKeyAlias = System.getenv("KEY_ALIAS")?.takeIf { it.isNotBlank() }
    ?: keystoreProperties.getProperty("keyAlias")?.takeIf { it.isNotBlank() }
val releaseKeyPassword = System.getenv("KEY_PASSWORD")?.takeIf { it.isNotBlank() }
    ?: keystoreProperties.getProperty("keyPassword")?.takeIf { it.isNotBlank() }
val hasReleaseSigning = releaseStoreFile?.isFile == true &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

if (hasReleaseSigning) {
    logger.lifecycle("Release signing: configured keystore will be used.")
} else {
    logger.warn(
        "Release signing: no complete keystore configuration found; " +
            "the Release APK will use the Android debug signing key. " +
            "This APK is for local testing only, not production distribution."
    )
}

android {
    // Kotlin 源码与 Manifest 中的相对类名均位于 top.yogiczy.mytv 包下。
    // namespace 必须与实际代码包一致，才能生成 top.yogiczy.mytv.R。
    namespace = "top.yogiczy.mytv"
    compileSdk = 36
    ndkVersion = "29.0.14206865"

    defaultConfig {
        applicationId = "com.lemoniptv.lite"
        minSdk = 21
        targetSdk = 34
        versionCode = 1021
        versionName = "1.2.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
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
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }

    // Compose Preview runfiles need the unit-test resource APK to resolve
    // Android XML resources and theme attributes during task configuration.
    // Keep unit tests enabled and include Android resources for all variants.
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
    // Produce two independent APKs; do not generate a universal APK.
    // ABI filtering is configured only here (not in ndk.abiFilters) to avoid conflicts.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    // No native C/C++ code is used by the application. Keep this module Kotlin/Compose-only
    // so AndroidIDE does not launch an unnecessary CMake/Ninja build for every ABI.
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        // 本地 libs/*.aar 若含 FFmpeg JNI，会与 Jellyfin media3-ffmpeg-decoder 重复
        jniLibs {
            pickFirsts += "**/libffmpegJNI.so"
        }
    }
    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }
    buildTypes {
        getByName("release") {
            // A production keystore takes precedence. Otherwise use AGP's
            // generated debug keystore to avoid validateSigningRelease failing.
            signingConfig = signingConfigs.getByName(
                if (hasReleaseSigning) "release" else "debug"
            )
        }
    }
}

// AGP 9.5.0 Compose Preview registers a runfiles task for every Compose variant.
// The task requires a unit-test component with Android resources, including release.
// Explicitly enable the AGP host unit-test component for all variants before they are finalized.
androidComponents {
    beforeVariants { variantBuilder ->
        val unitTestBuilder =
            (variantBuilder as HasHostTestsBuilder).hostTests[HostTestBuilder.UNIT_TEST_TYPE]

        unitTestBuilder?.apply {
            enable = true
            includeAndroidResources = true
        }
    }
}

// AGP 9.x built-in Kotlin compiler options.
kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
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
    implementation(libs.androidx.material.icons.extended)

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