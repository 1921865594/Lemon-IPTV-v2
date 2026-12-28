package top.yogiczy.mytv.utils

import android.os.Build
import android.os.Process

/**
 * 当前运行中的 Android 应用进程 ABI。
 *
 * Build.SUPPORTED_ABIS 描述设备支持的 ABI，不一定等于当前 APK/进程的 ABI；
 * Android 6.0 及以上优先使用 Process.is64Bit() 获取进程真实位数。
 */
object AppArchitecture {
    const val ARM64_V8A = "arm64-v8a"
    const val ARMEABI_V7A = "armeabi-v7a"

    fun currentArmAbi(): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return if (Process.is64Bit()) ARM64_V8A else ARMEABI_V7A
        }

        // Android 5.x 没有公开的 Process.is64Bit()，优先读取当前 ART 进程架构。
        val runtimeArch = System.getProperty("os.arch").orEmpty().lowercase()
        when {
            runtimeArch.contains("aarch64") || runtimeArch.contains("arm64") -> return ARM64_V8A
            runtimeArch.startsWith("arm") -> return ARMEABI_V7A
        }

        // 极少数旧系统无法提供 os.arch 时，再检查已加载的 native library 目录。
        val nativeLibraryDir = runCatching {
            top.yogiczy.mytv.AppGlobal.applicationContext.applicationInfo.nativeLibraryDir
        }.getOrNull().orEmpty().lowercase()
        when {
            nativeLibraryDir.contains("arm64") -> return ARM64_V8A
            nativeLibraryDir.contains("/arm") -> return ARMEABI_V7A
        }

        // 最后回退到设备首选 ARM ABI。应用 minSdk 为 21，SUPPORTED_ABIS 从 API 21 起可用。
        val deviceAbis = Build.SUPPORTED_ABIS
        return deviceAbis.firstOrNull { it == ARM64_V8A || it == ARMEABI_V7A }
            ?: throw IllegalStateException(
                "无法确定当前应用 ABI；设备支持的 ABI：${deviceAbis.joinToString().ifBlank { "unknown" }}"
            )
    }
}
