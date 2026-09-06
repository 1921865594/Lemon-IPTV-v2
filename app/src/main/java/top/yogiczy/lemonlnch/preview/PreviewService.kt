package top.yogiczy.lemonlnch.preview

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.view.Surface
import androidx.core.app.NotificationCompat
import com.tv.player.IPlayerCallback
import com.tv.player.IPlayerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import top.yogiczy.lemonlnch.AppGlobal
import top.yogiczy.lemonlnch.R
import top.yogiczy.lemonlnch.data.entities.Iptv
import top.yogiczy.lemonlnch.data.entities.IptvGroupList
import top.yogiczy.lemonlnch.data.repositories.iptv.IptvRepository
import top.yogiczy.lemonlnch.ui.utils.SP
import top.yogiczy.lemonlnch.utils.Logger

class PreviewService : Service() {
    companion object {
        const val TAG = "PreviewService"
        const val CHANNEL_ID = "preview_service"
        const val NOTIFICATION_ID = 1001
    }

    private val log = Logger.create(TAG)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var engine: PreviewPlayerEngine
    private val callbacks = mutableSetOf<IPlayerCallback>()
    private var lastUrl: String? = null

    // 自动加载状态
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var autoLoadJob: Job? = null
    private var isAutoLoading = false

    // 用于记录当前选中的频道（供全屏跳转等使用）
    private var currentChannel: Iptv? = null

    private val idleReleaseRunnable = Runnable {
        if (callbacks.isNotEmpty()) {
            engine.release()
            return@Runnable
        }
        engine.release()
        stopForegroundCompat()
        stopSelf()
    }

    private val binder = object : IPlayerService.Stub() {
        override fun setSurface(surface: Surface?) {
            mainHandler.post {
                if (surface != null) startForegroundCompat()
                engine.attachSurface(surface)
            }
            if (surface != null) mainHandler.removeCallbacks(idleReleaseRunnable)
        }

        /**
         * 如果传入的 url 为空，则自动加载直播源并播放默认/上次频道。
         */
        override fun startPreview(url: String?) {
            if (url.isNullOrBlank()) {
                startAutoPlay()
                return
            }
            // 兼容旧式手动 URL
            mainHandler.post {
                startForegroundCompat()
                lastUrl = url
                engine.start(url)
            }
            mainHandler.removeCallbacks(idleReleaseRunnable)
        }

        override fun pausePreview() {
            mainHandler.post {
                engine.pause()
                scheduleIdleRelease()
            }
        }

        override fun resumePreview() {
            mainHandler.post {
                startForegroundCompat()
                val url = lastUrl
                if (!url.isNullOrBlank()) {
                    if (!engine.isPlaying()) engine.start(url)
                    else engine.resume()
                } else {
                    // 无 url 时自动加载
                    startAutoPlay()
                }
                mainHandler.removeCallbacks(idleReleaseRunnable)
            }
        }

        override fun stopPreview() {
            mainHandler.post {
                autoLoadJob?.cancel()
                isAutoLoading = false
                engine.release()
                lastUrl = null
                stopForegroundCompat()
                stopSelf()
            }
        }

        override fun isPlaying(): Boolean = engine.isPlaying()

        override fun getCurrentPosition(): Long = engine.currentPosition()

        override fun registerCallback(callback: IPlayerCallback?) {
            if (callback == null) return
            synchronized(callbacks) { callbacks.add(callback) }
        }

        override fun unregisterCallback(callback: IPlayerCallback?) {
            if (callback == null) return
            synchronized(callbacks) { callbacks.remove(callback) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        // 预览服务运行在独立 :preview 进程，必须重新初始化所有全局上下文。
        AppGlobal.applicationContext = applicationContext
        AppGlobal.cacheDir = applicationContext.cacheDir
        SP.init(applicationContext)

        engine = PreviewPlayerEngine(this).apply {
            onError = { code, message -> notifyError(code, message) }
            onStateChanged = { state -> notifyStateChanged(state) }
        }
        startForegroundCompat()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onUnbind(intent: Intent?): Boolean {
        scheduleIdleRelease()
        return true
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        autoLoadJob?.cancel()
        serviceScope.cancel()
        isAutoLoading = false
        engine.release()
        synchronized(callbacks) { callbacks.clear() }
        super.onDestroy()
    }

    /**
     * 自动加载直播源并播放默认/上次频道。
     */
    private fun startAutoPlay() {
        if (isAutoLoading) return
        isAutoLoading = true
        autoLoadJob?.cancel()
        autoLoadJob = serviceScope.launch {
            try {
                log.i("开始自动加载直播源")
                val repo = IptvRepository()
                // 使用 lemon-TV 当前设置的源地址
                val sourceUrl = SP.iptvSourceUrl
                val groupList: IptvGroupList = repo.getIptvGroupList(
                    sourceUrl = sourceUrl,
                    cacheTime = SP.iptvSourceCacheTime,
                    simplify = SP.iptvSourceSimplify
                )
                val flatList = groupList.flatMap { it.iptvList }
                if (flatList.isEmpty()) {
                    log.w("自动加载失败：频道列表为空")
                    notifyError(-1, "No channels available")
                    return@launch
                }

                // 优先使用上次播放频道索引
                val lastIdx = SP.iptvLastIptvIdx
                val channel = if (lastIdx in flatList.indices) {
                    flatList[lastIdx]
                } else {
                    flatList.first()
                }
                currentChannel = channel
                // 首选历史上已验证成功的地址，减少冷启动直接撞到坏源的概率。
                val url = channel.urlList.firstOrNull {
                    SP.iptvPlayableHostList.contains(
                        it.substringAfter("://", "").substringBefore('/').substringBefore('?').trim()
                    )
                } ?: channel.urlList.firstOrNull()
                if (url.isNullOrBlank()) {
                    log.w("自动加载失败：频道 URL 为空")
                    notifyError(-1, "Channel URL is empty")
                    return@launch
                }

                // 更新 lastUrl 以供 resume 使用
                lastUrl = url
                log.i("自动加载频道：${channel.name} -> $url")

                // 切回主线程开始播放
                withContextSafe {
                    startForegroundCompat()
                    engine.start(url)
                    notifyStateChanged(PreviewPlayerEngine.STATE_PLAYING)
                }
            } catch (e: Exception) {
                log.e("自动加载直播源失败", e)
                notifyError(-1, e.message ?: "Auto load failed")
            } finally {
                isAutoLoading = false
            }
        }
    }

    // 简单的跨线程调度辅助
    private suspend fun withContextSafe(block: () -> Unit) {
        kotlinx.coroutines.withContext(Dispatchers.Main) {
            block()
        }
    }

    private fun scheduleIdleRelease() {
        mainHandler.removeCallbacks(idleReleaseRunnable)
        mainHandler.postDelayed(idleReleaseRunnable, 3000L)
    }

    private fun notifyError(code: Int, message: String?) {
        val snapshot = synchronized(callbacks) { callbacks.toList() }
        snapshot.forEach {
            try {
                it.onPlayError(code, message)
            } catch (_: RemoteException) {
            }
        }
    }

    private fun notifyStateChanged(state: Int) {
        val snapshot = synchronized(callbacks) { callbacks.toList() }
        snapshot.forEach {
            try {
                it.onPlayStateChanged(state)
            } catch (_: RemoteException) {
            }
        }
    }

    private fun startForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "直播预览服务",
                    NotificationManager.IMPORTANCE_MIN
                ).apply {
                    setShowBadge(false)
                    enableVibration(false)
                }
            )
        }
        val notification: Notification =
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("TV 直播预览")
                .setContentText("桌面预览服务")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .build()

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }
}