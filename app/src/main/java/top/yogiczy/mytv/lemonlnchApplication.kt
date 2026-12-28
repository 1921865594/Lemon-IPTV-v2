package top.yogiczy.mytv

import android.app.Application
import android.util.Log
import top.yogiczy.mytv.ui.utils.SP
import top.yogiczy.mytv.utils.CrashReporter

class MyIPTVApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        // Install crash reporting before initializing app-wide services or preferences.
        CrashReporter.initialize(this)
        CrashReporter.mark("MyIPTVApplication.onCreate: 开始初始化")

        // Initialize process-wide state before any singleton (for example HttpServer)
        // reads AppGlobal.cacheDir or SharedPreferences.
        AppGlobal.applicationContext = applicationContext
        AppGlobal.cacheDir = cacheDir
        CrashReporter.mark("AppGlobal.cacheDir 已初始化")
        SP.init(this)
        CrashReporter.mark("SP.init 已完成")

        // A certificate compatibility workaround must never prevent the launcher UI
        // from opening. Network requests can still report their own TLS failures.
        runCatching { UnsafeTrustManager.enableUnsafeTrustManager() }
            .onFailure {
                CrashReporter.record("WARN", "LemonTV", "初始化兼容 TLS 信任管理器失败，继续启动应用", it)
                Log.w("LemonTV", "初始化兼容 TLS 信任管理器失败，继续启动应用", it)
            }
        CrashReporter.mark("MyIPTVApplication.onCreate: 初始化完成")
    }
}
