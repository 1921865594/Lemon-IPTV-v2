package top.yogiczy.lemonlnch.activities

import android.app.PictureInPictureParams
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import top.yogiczy.lemonlnch.ui.LeanbackApp
import top.yogiczy.lemonlnch.ui.screens.leanback.toast.LeanbackToastState
import top.yogiczy.lemonlnch.ui.theme.LeanbackTheme
import top.yogiczy.lemonlnch.ui.utils.HttpServer
import top.yogiczy.lemonlnch.ui.utils.SP

class LeanbackActivity : ComponentActivity() {
    private val startupHandler = Handler(Looper.getMainLooper())

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // 外部关联启动再次进入时只复用当前 Activity，不重新创建 Compose/播放器实例。
    }
    override fun onUserLeaveHint() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (!SP.uiPipMode) return

        enterPictureInPictureMode(
            PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
        )
        super.onUserLeaveHint()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Window 配置属于 Activity 生命周期副作用，不放进 Compose，避免每次重组重复执行。
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).let { insetsController ->
            insetsController.hide(WindowInsetsCompat.Type.statusBars())
            insetsController.hide(WindowInsetsCompat.Type.navigationBars())
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            LeanbackTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    LeanbackApp(
                        onBackPressed = {
                            // 不使用 exitProcess()；外部关联启动/链式启动场景下强制杀进程会直接表现为闪退。
                            finishAndRemoveTask()
                        },
                    )
                }
            }
        }

        // HTTP 服务器不是首屏依赖项，延迟启动避免冷启动阶段与 Compose/播放器竞争 CPU。
        startupHandler.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            runCatching { HttpServer.start(applicationContext, showToast = {
                LeanbackToastState.I.showToast(it, id = "httpServer")
            }) }.onFailure {
                android.util.Log.w("LeanbackActivity", "HTTP 服务启动失败，不影响直播播放", it)
            }
        }, 2500L)
    }

    override fun onDestroy() {
        startupHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
