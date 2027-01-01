package top.yogiczy.mytv.preview

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.net.Uri
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.view.Surface
import androidx.core.app.NotificationCompat
import com.tv.player.IPlayerCallback
import com.tv.player.IPlayerService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.AppGlobal
import top.yogiczy.mytv.R
import top.yogiczy.mytv.data.entities.IptvGroupList
import top.yogiczy.mytv.data.repositories.iptv.IptvRepository
import top.yogiczy.mytv.data.repositories.iptv.LocalIptvSourceRepository
import top.yogiczy.mytv.ui.utils.SP
import top.yogiczy.mytv.utils.CrashReporter
import top.yogiczy.mytv.utils.Logger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.Locale

/**
 * Public Binder service consumed by the companion launcher (com.lemonlnch).
 * It runs in an isolated process so embedded desktop playback cannot take over
 * the main TV player's Media3 instance.
 */
open class PreviewService : Service() {
    companion object {
        const val TAG = "PreviewService"
        const val CHANNEL_ID = "preview_service"
        const val NOTIFICATION_ID = 1001
    }

    private val log = Logger.create(TAG)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var engine: PreviewPlayerEngine
    // Binder proxies are not guaranteed to compare equal across calls. Key callbacks by
    // their stable Binder token so re-registration cannot leak stale client references.
    private val callbacks = mutableMapOf<IBinder, IPlayerCallback>()
    private val callbackDeathRecipients = mutableMapOf<IBinder, IBinder.DeathRecipient>()
    private var previewSurfaceAttached = false
    private var engineReleasedForIdle = false
    private var autoLoadGeneration = 0L
    private var lastUrl: String? = null
    private var lastUserAgent: String? = null
    private var lastReferer: String? = null
    private var currentSourceName: String = ""
    private var currentChannelName: String = ""
    private var currentGroupName: String = ""
    private var currentLogoUrl: String = ""
    private var currentPlaybackUrl: String = ""
    private var currentChannelIndex: Int = -1
    private var currentChannelCount: Int = 0
    private var currentSourceCount: Int = 0
    private var previewState: Int = PreviewContract.STATE_IDLE
    private var previewError: String = ""
    private var foregroundStarted = false

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var autoLoadJob: Job? = null
    private val isAutoLoading = AtomicBoolean(false)

    // Use an explicit Runnable object so `this` inside run() is the Runnable itself,
    // not the enclosing PreviewService. This also avoids a recursive property
    // initializer when the delayed retry reschedules this same task.
    private val idleReleaseRunnable = object : Runnable {
        override fun run() {
            // A client may still be bound while rotating/recreating its Surface. Never
            // release the decoder while a live Binder client or an attached Surface exists.
            if (hasCallbacks() || previewSurfaceAttached) return
            if (isAutoLoading.get()) {
                mainHandler.postDelayed(this, 3_000L)
                return
            }
            engine.release()
            engineReleasedForIdle = true
            stopForegroundCompat()
            stopSelf()
        }
    }

    private val binder = object : IPlayerService.Stub() {
        override fun setSurface(surface: Surface?) {
            postToMain("setSurface") {
                mainHandler.removeCallbacks(idleReleaseRunnable)
                previewSurfaceAttached = surface?.isValid == true
                if (previewSurfaceAttached) startForegroundCompat()
                engine.attachSurface(surface?.takeIf { it.isValid })
                if (previewSurfaceAttached) restoreEngineAfterIdleRelease()
                else scheduleIdleRelease()
            }
        }

        /** Empty URL asks the service to load the current source and last channel. */
        override fun startPreview(url: String?) {
            postToMain("startPreview") {
                startForegroundCompat()
                engineReleasedForIdle = false
                if (url.isNullOrBlank()) {
                    // Clear stale metadata immediately so the launcher never shows the
                    // previous channel while the current playlist is being resolved.
                    cancelAutoLoad()
                    engine.stop()
                    lastUrl = null
                    lastUserAgent = null
                    lastReferer = null
                    currentSourceName = ""
                    currentChannelName = ""
                    currentGroupName = ""
                    currentLogoUrl = ""
                    currentPlaybackUrl = ""
                    currentChannelIndex = -1
                    currentChannelCount = 0
                    currentSourceCount = 0
                    notifyStateChanged(PreviewContract.STATE_LOADING)
                    startAutoPlay()
                } else {
                    // A manually requested channel supersedes any in-flight auto-load.
                    cancelAutoLoad()
                    lastUrl = url
                    currentPlaybackUrl = url
                    lastUserAgent = null
                    lastReferer = null
                    currentSourceName = "外部播放地址"
                    currentChannelName = "自定义直播流"
                    currentGroupName = ""
                    currentLogoUrl = ""
                    currentChannelIndex = -1
                    currentChannelCount = 0
                    currentSourceCount = 0
                    notifyStateChanged(PreviewContract.STATE_LOADING)
                    engine.start(url)
                }
                mainHandler.removeCallbacks(idleReleaseRunnable)
            }
        }

        override fun pausePreview() {
            postToMain("pausePreview") {
                engine.pause()
                scheduleIdleRelease()
            }
        }

        override fun resumePreview() {
            postToMain("resumePreview") {
                startForegroundCompat()
                if (!restoreEngineAfterIdleRelease()) {
                    val url = lastUrl
                    if (!url.isNullOrBlank()) {
                        // Resume the existing decoder/stream instead of reopening its URL.
                        engine.resume()
                    } else {
                        startAutoPlay()
                    }
                }
                mainHandler.removeCallbacks(idleReleaseRunnable)
            }
        }

        override fun stopPreview() {
            postToMain("stopPreview") {
                cancelAutoLoad()
                engine.release()
                previewSurfaceAttached = false
                lastUrl = null
                lastUserAgent = null
                lastReferer = null
                currentSourceName = ""
                currentChannelName = ""
                currentGroupName = ""
                currentLogoUrl = ""
                currentPlaybackUrl = ""
                currentChannelIndex = -1
                currentChannelCount = 0
                currentSourceCount = 0
                previewError = ""
                setPreviewState(PreviewContract.STATE_IDLE)
                stopForegroundCompat()
                stopSelf()
            }
        }

        // ExoPlayer is main-looper confined. Never query it directly on a remote
        // Binder thread: synchronously marshal read-only calls to the main thread.
        override fun isPlaying(): Boolean = callOnMainThread(false) { engine.isPlaying() }

        override fun getCurrentPosition(): Long = callOnMainThread(0L) { engine.currentPosition() }

        override fun getPreviewInfo(): android.os.Bundle = callOnMainThread(android.os.Bundle.EMPTY) {
            android.os.Bundle().apply {
                putInt("state", previewState)
                // One cross-process read replaces separate isPlaying()/position() Binder
                // round-trips in the launcher's health monitor.
                putBoolean("is_playing", engine.isPlaying())
                putLong("position", engine.currentPosition())
                putLong("buffered_position", engine.bufferedPosition())
                putInt("player_state", engine.playbackState())
                putString("source_name", currentSourceName)
                putString("channel_name", currentChannelName)
                putString("group_name", currentGroupName)
                putString("logo_url", currentLogoUrl)
                putString("playback_url", currentPlaybackUrl)
                putInt("channel_index", currentChannelIndex)
                putInt("channel_count", currentChannelCount)
                putInt("source_count", currentSourceCount)
                putString("error", previewError)
            }
        }

        override fun registerCallback(callback: IPlayerCallback?) {
            if (callback == null) return
            val token = callback.asBinder()
            synchronized(callbacks) {
                if (callbacks.containsKey(token)) return
                val recipient = IBinder.DeathRecipient {
                    synchronized(callbacks) {
                        callbacks.remove(token)
                        callbackDeathRecipients.remove(token)
                    }
                    mainHandler.post { if (!hasCallbacks() && !previewSurfaceAttached) scheduleIdleRelease() }
                }
                try {
                    token.linkToDeath(recipient, 0)
                    callbacks[token] = callback
                    callbackDeathRecipients[token] = recipient
                    mainHandler.post { mainHandler.removeCallbacks(idleReleaseRunnable) }
                } catch (failure: RemoteException) {
                    log.w("注册预览回调失败：客户端 Binder 已失效")
                }
            }
        }

        override fun unregisterCallback(callback: IPlayerCallback?) {
            if (callback == null) return
            val token = callback.asBinder()
            synchronized(callbacks) {
                callbacks.remove(token)
                callbackDeathRecipients.remove(token)?.let { recipient ->
                    runCatching { token.unlinkToDeath(recipient, 0) }
                }
            }
            mainHandler.post { if (!hasCallbacks() && !previewSurfaceAttached) scheduleIdleRelease() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        previewState = PreviewContract.STATE_IDLE
        // Application.onCreate runs in :preview too; set these explicitly to keep
        // repository access safe if the service is ever started independently.
        AppGlobal.applicationContext = applicationContext
        AppGlobal.cacheDir = applicationContext.cacheDir
        SP.init(applicationContext)

        engine = PreviewPlayerEngine(this).apply {
            onError = { code, message -> notifyError(code, message) }
            onStateChanged = { state -> notifyStateChanged(state) }
        }
        // Binding from the companion app may start this service without a prior
        // startForegroundService call. A foreground-start restriction must not crash
        // the Binder endpoint; it can be promoted again when a Surface is attached.
        startForegroundCompat()
        CrashReporter.mark("PreviewService.onCreate: Binder 预览服务已初始化")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        mainHandler.post {
            mainHandler.removeCallbacks(idleReleaseRunnable)
            if (!restoreEngineAfterIdleRelease()
                && lastUrl.isNullOrBlank() && previewState == PreviewContract.STATE_IDLE) {
                notifyStateChanged(PreviewContract.STATE_LOADING)
                startAutoPlay()
            }
        }
        // The launcher can reconnect after process pressure without requiring the user
        // to reopen Lemon TV. Android may still recreate this service only while eligible
        // foreground-service conditions are satisfied.
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder {
        mainHandler.removeCallbacks(idleReleaseRunnable)
        startForegroundCompat()
        restoreEngineAfterIdleRelease()
        return binder
    }

    override fun onRebind(intent: Intent?) {
        super.onRebind(intent)
        mainHandler.removeCallbacks(idleReleaseRunnable)
        startForegroundCompat()
        restoreEngineAfterIdleRelease()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        scheduleIdleRelease()
        return true
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        cancelAutoLoad()
        serviceScope.cancel()
        isAutoLoading.set(false)
        if (::engine.isInitialized) engine.release()
        synchronized(callbacks) {
            callbackDeathRecipients.forEach { (token, recipient) ->
                runCatching { token.unlinkToDeath(recipient, 0) }
            }
            callbackDeathRecipients.clear()
            callbacks.clear()
        }
        CrashReporter.mark("PreviewService.onDestroy: Binder 预览服务已释放")
        super.onDestroy()
    }

    /** Recreate a player if an idle timeout won a race with a new Binder client. */
    private fun restoreEngineAfterIdleRelease(): Boolean {
        if (!engineReleasedForIdle) return false
        engineReleasedForIdle = false
        val url = lastUrl
        if (!url.isNullOrBlank()) engine.start(url, lastUserAgent, lastReferer)
        else startAutoPlay()
        return true
    }

    private fun cancelAutoLoad() {
        autoLoadGeneration++
        autoLoadJob?.cancel()
        autoLoadJob = null
        isAutoLoading.set(false)
    }

    /** Load the active IPTV playlist and reuse the main player's last known-good line. */
    private fun startAutoPlay() {
        if (!isAutoLoading.compareAndSet(false, true)) return
        val generation = ++autoLoadGeneration
        autoLoadJob?.cancel()
        autoLoadJob = serviceScope.launch {
            try {
                log.i("开始自动加载直播源；多源融合=${SP.iptvSourceMergeEnable}")
                val repo = IptvRepository()
                val sourceUrl = SP.iptvSourceUrl
                val groupList: IptvGroupList = repo.getIptvGroupList(
                    sourceUrl = sourceUrl,
                    cacheTime = SP.iptvSourceCacheTime,
                    simplify = SP.iptvSourceSimplify,
                    forceRefresh = false,
                )
                val flatList = groupList.flatMap { it.iptvList }
                if (flatList.isEmpty()) {
                    log.w("自动加载失败：频道列表为空")
                    notifyError(-1, "直播源解析成功，但没有可播放频道")
                    return@launch
                }

                // MainContentState persists the flattened visible-channel index.
                val savedChannelKey = SP.iptvLastChannelKey
                val savedChannelIndex = if (savedChannelKey.isNotBlank()) {
                    flatList.indexOfFirst { iptvPlaybackKey(it) == savedChannelKey }
                } else -1
                val lastIndex = (savedChannelIndex.takeIf { it >= 0 }
                    ?: SP.iptvLastIptvIdx).coerceIn(0, flatList.lastIndex)
                val channel = flatList[lastIndex]
                val groupName = groupList.firstOrNull { group -> channel in group.iptvList }?.name.orEmpty()

                // Follow the same line preference as the full-screen player:
                // exact last-successful URL -> its host -> globally known playable host -> first line.
                val rememberedUrl = SP.getIptvLastSuccessfulUrl(iptvPlaybackKey(channel))
                val rememberedIndex = rememberedUrl?.let { channel.urlList.indexOf(it) }?.takeIf { it >= 0 }
                val rememberedHost = rememberedUrl?.let(::urlHost).orEmpty()
                val rememberedHostIndex = if (rememberedHost.isBlank()) -1 else {
                    channel.urlList.indexOfFirst { urlHost(it) == rememberedHost }
                }
                val verifiedHostIndex = channel.urlList.indexOfFirst {
                    urlHost(it) in SP.iptvPlayableHostList
                }
                val selectedLineIndex = rememberedIndex
                    ?: rememberedHostIndex.takeIf { it >= 0 }
                    ?: verifiedHostIndex.takeIf { it >= 0 }
                    ?: 0
                val url = channel.urlList.getOrNull(selectedLineIndex)

                if (url.isNullOrBlank()) {
                    log.w("自动加载失败：频道 ${channel.name} 没有有效播放 URL")
                    notifyError(-1, "频道 ${channel.name} 没有可用播放地址")
                    return@launch
                }

                val sourceName = sourceDisplayName(sourceUrl)
                val sourceCount = if (SP.iptvSourceMergeEnable) {
                    (SP.iptvSourceAvailableList.intersect(SP.getIptvSourceList().toSet()).size)
                        .takeIf { it > 0 } ?: SP.getIptvSourceList().size
                } else 1

                withContext(Dispatchers.Main) {
                    AppGlobal.extractedUserAgent = repo.extractedUserAgent
                    AppGlobal.extractedAppName = repo.extractedAppName
                    lastUrl = url
                    lastUserAgent = channel.userAgent
                    lastReferer = channel.referer
                    currentSourceName = if (SP.iptvSourceMergeEnable) "多源融合（${sourceCount} 个源）" else sourceName
                    currentChannelName = channel.name
                    currentGroupName = groupName
                    currentLogoUrl = channel.logoUrl.orEmpty()
                    currentPlaybackUrl = url
                    currentChannelIndex = lastIndex + 1
                    currentChannelCount = flatList.size
                    currentSourceCount = sourceCount
                    previewError = ""
                    // Publish the resolved channel metadata immediately, before the
                    // decoder reaches STATE_READY, so the launcher can display it.
                    notifyStateChanged(PreviewContract.STATE_LOADING)
                    startForegroundCompat()
                    log.i("自动加载频道：${channel.name}（${lastIndex + 1}/${flatList.size}，线路 ${selectedLineIndex + 1}/${channel.urlList.size}） -> $url")
                    engine.start(url, channel.userAgent, channel.referer)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                log.e("自动加载直播源失败", failure)
                CrashReporter.record("ERROR", TAG, "自动加载直播源失败", failure)
                notifyError(-1, failure.message ?: "自动加载直播源失败")
            } finally {
                if (autoLoadGeneration == generation) isAutoLoading.set(false)
            }
        }
    }

    private fun setPreviewState(state: Int, error: String? = null) {
        val apply = {
            previewState = state
            if (error != null) previewError = error
            else if (state != PreviewContract.STATE_ERROR) previewError = ""
        }
        if (Looper.myLooper() == Looper.getMainLooper()) apply() else mainHandler.post { apply() }
    }

    private fun sourceDisplayName(sourceUrl: String): String {
        SP.iptvSourceNameMap[sourceUrl]?.takeIf { it.isNotBlank() }?.let { return it }
        LocalIptvSourceRepository.displayName(this, sourceUrl)?.let { return it }
        return runCatching { Uri.parse(sourceUrl).host }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: sourceUrl
    }

    private fun iptvPlaybackKey(channel: top.yogiczy.mytv.data.entities.Iptv): String {
        val channelName = channel.channelName.trim().lowercase(Locale.ROOT)
        val displayName = channel.name.trim().lowercase(Locale.ROOT)
        return if (channelName.isNotBlank()) "channel:$channelName|name:$displayName" else "name:$displayName"
    }

    private fun urlHost(url: String): String =
        url.substringAfter("://", url).substringBefore('/').substringBefore('?').trim()

    private fun postToMain(operation: String, block: () -> Unit) {
        mainHandler.post {
            runCatching(block).onFailure { failure ->
                log.e("预览接口 $operation 执行失败", failure)
                CrashReporter.record("ERROR", TAG, "预览接口 $operation 执行失败", failure)
            }
        }
    }

    private fun <T> callOnMainThread(defaultValue: T, block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return runCatching(block).getOrElse { failure ->
                log.e("读取预览状态失败", failure)
                defaultValue
            }
        }

        val result = AtomicReference(defaultValue)
        val latch = CountDownLatch(1)
        if (!mainHandler.post {
                try {
                    result.set(block())
                } catch (failure: Exception) {
                    log.e("读取预览状态失败", failure)
                } finally {
                    latch.countDown()
                }
            }) return defaultValue

        return try {
            if (latch.await(2, TimeUnit.SECONDS)) result.get() else defaultValue
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            defaultValue
        }
    }

    private fun scheduleIdleRelease() {
        mainHandler.removeCallbacks(idleReleaseRunnable)
        mainHandler.postDelayed(idleReleaseRunnable, 3_000L)
    }

    private fun hasCallbacks(): Boolean = synchronized(callbacks) { callbacks.isNotEmpty() }

    private fun notifyError(code: Int, message: String?) {
        setPreviewState(PreviewContract.STATE_ERROR, message ?: "播放失败")
        val snapshot = synchronized(callbacks) { callbacks.values.toList() }
        if (snapshot.isEmpty()) return
        // Callback transactions are synchronous in the compatibility Binder contract.
        // Dispatch them off the player looper so a slow client cannot freeze ExoPlayer.
        serviceScope.launch {
            snapshot.forEach { callback ->
                try {
                    callback.onPlayError(code, message)
                } catch (failure: RemoteException) {
                    log.w("发送预览错误回调失败：${failure.message}")
                }
            }
        }
    }

    private fun notifyStateChanged(state: Int) {
        setPreviewState(state)
        val snapshot = synchronized(callbacks) { callbacks.values.toList() }
        if (snapshot.isEmpty()) return
        serviceScope.launch {
            snapshot.forEach { callback ->
                try {
                    callback.onPlayStateChanged(state)
                } catch (failure: RemoteException) {
                    log.w("发送预览状态回调失败：${failure.message}")
                }
            }
        }
    }

    private fun startForegroundCompat() {
        if (foregroundStarted) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = getSystemService(NotificationManager::class.java)
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "直播预览服务",
                        NotificationManager.IMPORTANCE_MIN,
                    ).apply {
                        setShowBadge(false)
                        enableVibration(false)
                    },
                )
            }

            val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("TV 直播预览")
                .setContentText("桌面预览服务")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            foregroundStarted = true
        } catch (failure: Exception) {
            CrashReporter.record("WARN", TAG, "无法将预览服务提升为前台服务，继续保留 Binder 服务", failure)
            log.w("前台预览服务启动受限：${failure.message}")
        }
    }

    private fun stopForegroundCompat() {
        if (!foregroundStarted) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (failure: Exception) {
            log.w("停止前台预览服务失败：${failure.message}")
        } finally {
            foregroundStarted = false
        }
    }
}
