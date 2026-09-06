package top.yogiczy.lemonlnch

import android.app.Application
import android.os.Process
import kotlin.concurrent.thread
import top.yogiczy.lemonlnch.ui.utils.SP

class MyIPTVApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        AppGlobal.applicationContext = applicationContext
        AppGlobal.cacheDir = applicationContext.cacheDir
        SP.init(applicationContext)

        // 保留旧设备 TLS 兼容逻辑，但放到低优先级后台线程执行。
        // 不人为延迟，避免应用刚启动就访问 HTTPS 时兼容层尚未完成导致连接失败。
        thread(name = "lemon-tls-init", isDaemon = true) {
            runCatching {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                UnsafeTrustManager.enableUnsafeTrustManager()
            }
        }
    }
}
