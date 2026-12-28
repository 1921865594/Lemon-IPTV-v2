package top.yogiczy.mytv.activities

import android.app.PictureInPictureParams
import android.os.Build
import android.os.Bundle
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
import top.yogiczy.mytv.AppGlobal
import top.yogiczy.mytv.ui.LeanbackApp
import top.yogiczy.mytv.ui.screens.leanback.toast.LeanbackToastState
import top.yogiczy.mytv.ui.theme.LeanbackTheme
import top.yogiczy.mytv.ui.utils.HttpServer
import top.yogiczy.mytv.ui.utils.SP
import top.yogiczy.mytv.utils.CrashReporter
import kotlin.system.exitProcess

class LeanbackActivity : ComponentActivity() {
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
        CrashReporter.mark("LeanbackActivity.onCreate: 进入")
        super.onCreate(savedInstanceState)
        CrashReporter.mark("LeanbackActivity.onCreate: super.onCreate 完成")

        // Defensive initialization: keep the launcher usable even on ROMs where the
        // custom Application entry is not resolved as expected by the package manager.
        if (!AppGlobal.isApplicationContextInitialized) AppGlobal.applicationContext = applicationContext
        if (!AppGlobal.isCacheDirInitialized) AppGlobal.cacheDir = applicationContext.cacheDir
        SP.init(applicationContext)
        CrashReporter.mark("LeanbackActivity: 全局状态初始化完成")

        enableEdgeToEdge()
        CrashReporter.mark("LeanbackActivity: 即将设置 Compose 内容")
        setContent {
            // 隐藏状态栏、导航栏
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, window.decorView).let { insetsController ->
                insetsController.hide(WindowInsetsCompat.Type.statusBars())
                insetsController.hide(WindowInsetsCompat.Type.navigationBars())
                insetsController.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }

            // 屏幕常亮
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

            LeanbackTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    LeanbackApp(
                        onBackPressed = {
                            finish()
                            exitProcess(0)
                        },
                    )
                }
            }
        }

        // 仅注册回调；10481 端口在进入二维码/后台设置界面时才开启
        CrashReporter.mark("LeanbackActivity: Compose 内容已设置，初始化 HttpServer")
        HttpServer.init(applicationContext, showToast = {
            LeanbackToastState.I.showToast(it, id = "httpServer")
        })
        CrashReporter.mark("LeanbackActivity.onCreate: 完成")
    }

    override fun onDestroy() {
        HttpServer.stop()
        super.onDestroy()
    }
}
