package top.yogiczy.lemonlnch.preview

import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import com.tv.player.IPlayerService

class PreviewPlayerActivity : ComponentActivity(), SurfaceHolder.Callback {
    companion object {
        private const val SERVICE_PACKAGE = "com.lemoniptv.lite"
        private const val SERVICE_CLASS = "top.yogiczy.lemonlnch.preview.PreviewService"
    }

    private lateinit var surfaceView: SurfaceView
    private var service: IPlayerService? = null
    private var serviceBound = false
    private var url: String = ""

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
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        url = intent.getStringExtra("url").orEmpty()

        surfaceView = SurfaceView(this).apply {
            transitionName = "preview_surface"
            holder.addCallback(this@PreviewPlayerActivity)
            setBackgroundColor(android.graphics.Color.BLACK)
        }
        setContentView(surfaceView)

        val serviceIntent = Intent().setComponent(
            ComponentName(packageName, SERVICE_CLASS)
        )
        runCatching {
            androidx.core.content.ContextCompat.startForegroundService(this, serviceIntent)
        }.onFailure {
            android.util.Log.w("PreviewPlayerActivity", "启动预览服务失败", it)
        }
        runCatching {
            bindService(serviceIntent, connection, BIND_AUTO_CREATE)
        }.onFailure {
            android.util.Log.e("PreviewPlayerActivity", "绑定预览服务失败", it)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        url = intent.getStringExtra("url").orEmpty()
        attachSurface()
    }

    private fun attachSurface() {
        val holderSurface = surfaceView.holder.surface
        if (!holderSurface.isValid) return
        val boundService = service ?: return
        try {
            boundService.setSurface(holderSurface)
            if (!boundService.isPlaying() && url.isNotBlank()) {
                boundService.startPreview(url)
            } else {
                boundService.resumePreview()
            }
        } catch (_: Exception) {
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) = attachSurface()
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        try { service?.setSurface(null) } catch (_: Exception) {}
    }

    override fun onResume() {
        super.onResume()
        try { service?.resumePreview() } catch (_: Exception) {}
    }

    override fun onPause() {
        try { service?.pausePreview() } catch (_: Exception) {}
        super.onPause()
    }

    override fun onDestroy() {
        try { service?.setSurface(null) } catch (_: Exception) {}
        if (serviceBound) {
            try { unbindService(connection) } catch (_: Exception) {}
        }
        serviceBound = false
        service = null
        super.onDestroy()
    }
}