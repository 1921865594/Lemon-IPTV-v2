package top.yogiczy.mytv.preview

import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import com.tv.player.IPlayerService
import top.yogiczy.mytv.utils.CrashReporter

/** Full-screen entry point for external preview clients. */
open class PreviewPlayerActivity : ComponentActivity(), SurfaceHolder.Callback {
    private lateinit var surfaceView: SurfaceView
    private var service: IPlayerService? = null
    private var serviceBound = false
    private var url: String = ""
    private var lastRequestedUrl: String? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = IPlayerService.Stub.asInterface(binder)
            serviceBound = true
            attachSurface()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            serviceBound = false
            service = null
        }

        override fun onBindingDied(name: ComponentName) {
            serviceBound = false
            service = null
            CrashReporter.record("WARN", "PreviewPlayerActivity", "预览服务绑定已失效")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        url = intent.getStringExtra(PreviewContract.EXTRA_URL).orEmpty()

        surfaceView = SurfaceView(this).apply {
            transitionName = "preview_surface"
            holder.addCallback(this@PreviewPlayerActivity)
            setBackgroundColor(android.graphics.Color.BLACK)
        }
        setContentView(surfaceView)

        val serviceIntent = Intent().apply {
            component = ComponentName(
                PreviewContract.SERVICE_PACKAGE,
                PreviewContract.SERVICE_CLASS,
            )
            action = PreviewContract.ACTION_PREVIEW_SERVICE
        }

        runCatching {
            ContextCompat.startForegroundService(this, serviceIntent)
        }.onFailure {
            CrashReporter.record("WARN", "PreviewPlayerActivity", "启动预览服务失败", it)
        }
        runCatching {
            serviceBound = bindService(serviceIntent, connection, BIND_AUTO_CREATE)
            if (!serviceBound) {
                CrashReporter.record("ERROR", "PreviewPlayerActivity", "系统未接受预览服务绑定请求")
            }
        }.onFailure {
            CrashReporter.record("ERROR", "PreviewPlayerActivity", "绑定预览服务失败", it)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val nextUrl = intent.getStringExtra(PreviewContract.EXTRA_URL).orEmpty()
        val changed = nextUrl != url
        url = nextUrl
        if (changed) attachSurface(forceRestart = true) else attachSurface()
    }

    private fun attachSurface(forceRestart: Boolean = false) {
        if (!::surfaceView.isInitialized) return
        val holderSurface = surfaceView.holder.surface
        if (!holderSurface.isValid) return
        val boundService = service ?: return

        try {
            boundService.setSurface(holderSurface)
            when {
                url.isNotBlank() && (forceRestart || url != lastRequestedUrl) -> {
                    // A singleTask Activity can receive another URL while the old stream is
                    // already playing. Always issue startPreview for the changed URL.
                    boundService.startPreview(url)
                    lastRequestedUrl = url
                }
                !boundService.isPlaying() -> {
                    if (url.isNotBlank()) {
                        boundService.startPreview(url)
                        lastRequestedUrl = url
                    } else {
                        // Empty URL means: use the current IPTV source and last channel.
                        boundService.startPreview(null)
                    }
                }
                else -> boundService.resumePreview()
            }
        } catch (failure: Exception) {
            CrashReporter.record("ERROR", "PreviewPlayerActivity", "向预览服务发送播放命令失败", failure)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) = attachSurface()
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        runCatching { service?.setSurface(null) }
            .onFailure { CrashReporter.record("WARN", "PreviewPlayerActivity", "解绑预览 Surface 失败", it) }
    }

    override fun onResume() {
        super.onResume()
        runCatching { service?.resumePreview() }
            .onFailure { CrashReporter.record("WARN", "PreviewPlayerActivity", "恢复预览播放失败", it) }
    }

    override fun onPause() {
        runCatching { service?.pausePreview() }
            .onFailure { CrashReporter.record("WARN", "PreviewPlayerActivity", "暂停预览播放失败", it) }
        super.onPause()
    }

    override fun onDestroy() {
        runCatching { service?.setSurface(null) }
        if (serviceBound) {
            runCatching { unbindService(connection) }
                .onFailure { CrashReporter.record("WARN", "PreviewPlayerActivity", "解除预览服务绑定失败", it) }
        }
        serviceBound = false
        service = null
        super.onDestroy()
    }
}
