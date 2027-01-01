package top.yogiczy.mytv.preview

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import top.yogiczy.mytv.AppGlobal
import top.yogiczy.mytv.data.utils.Constants
import top.yogiczy.mytv.ui.utils.SP
import top.yogiczy.mytv.utils.CrashReporter

/**
 * 独立于主播放器的桌面预览引擎。所有 ExoPlayer 操作都由 PreviewService
 * 在主 Looper 调用；网络加载和解码仍由 Media3 自己的工作线程执行。
 */
@OptIn(UnstableApi::class)
class PreviewPlayerEngine(
    private val context: Context,
) {
    private var player: ExoPlayer? = null
    private var currentSurface: Surface? = null
    private var currentUrl: String? = null
    private var currentUserAgent: String? = null
    private var currentReferer: String? = null
    private var retryCount = 0
    private val retryHandler = Handler(Looper.getMainLooper())
    private var pendingRetry: Runnable? = null
    private var stablePlaybackReset: Runnable? = null

    var onError: ((Int, String?) -> Unit)? = null
    var onStateChanged: ((Int) -> Unit)? = null

    companion object {
        const val STATE_IDLE = 0
        const val STATE_PLAYING = 1
        const val STATE_PAUSED = 2
        const val STATE_ERROR = 3
        const val STATE_LOADING = 4
        private const val MAX_RETRIES = 8
        private const val STABLE_PLAYBACK_RESET_MS = 30_000L
        private val RETRY_DELAYS_MS = longArrayOf(800L, 1_600L, 3_200L, 5_000L, 8_000L, 12_000L, 15_000L, 20_000L)
    }

    fun attachSurface(surface: Surface?) {
        currentSurface = surface?.takeIf { it.isValid }
        val p = player ?: return
        val validSurface = currentSurface
        if (validSurface != null) p.setVideoSurface(validSurface) else p.clearVideoSurface()
    }

    fun start(url: String, userAgent: String? = null, referer: String? = null) {
        if (url.isBlank()) return
        cancelRetryWork()
        currentUrl = url
        currentUserAgent = userAgent?.takeIf { it.isNotBlank() }
        currentReferer = referer?.takeIf { it.isNotBlank() }
        retryCount = 0
        ensurePlayer()
        prepareInternal(url)
    }

    fun pause() {
        cancelStableReset()
        player?.playWhenReady = false
        onStateChanged?.invoke(STATE_PAUSED)
    }

    fun resume() {
        val p = player
        if (p == null) {
            val url = currentUrl
            if (!url.isNullOrBlank()) start(url, currentUserAgent, currentReferer)
            return
        }
        if (currentSurface?.isValid != true) return
        p.playWhenReady = true
        // Do not report PLAYING until ExoPlayer confirms that frames are actually advancing.
        if (p.playbackState == Player.STATE_BUFFERING) onStateChanged?.invoke(STATE_LOADING)
    }

    fun isPlaying(): Boolean = player?.isPlaying == true

    fun currentPosition(): Long = player?.currentPosition ?: 0L

    fun bufferedPosition(): Long = player?.bufferedPosition ?: 0L

    fun playbackState(): Int = player?.playbackState ?: Player.STATE_IDLE

    fun stop() {
        cancelRetryWork()
        player?.stop()
        onStateChanged?.invoke(STATE_IDLE)
    }

    fun release() {
        cancelRetryWork()
        currentSurface = null
        player?.release()
        player = null
        currentUrl = null
        currentUserAgent = null
        currentReferer = null
        retryCount = 0
        onStateChanged?.invoke(STATE_IDLE)
    }

    private fun cancelRetryWork() {
        pendingRetry?.let(retryHandler::removeCallbacks)
        pendingRetry = null
        cancelStableReset()
    }

    private fun cancelStableReset() {
        stablePlaybackReset?.let(retryHandler::removeCallbacks)
        stablePlaybackReset = null
    }

    private fun ensurePlayer() {
        if (player != null) return

        // A few seconds of safety buffer avoids repeated network underruns while keeping
        // HLS preview latency much lower than the full-screen VOD-oriented defaults.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                2_500, // min buffer
                12_000, // max buffer
                1_200, // start playback
                2_500, // resume after rebuffer
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val newPlayer = try {
            ExoPlayer.Builder(
                context,
                DefaultRenderersFactory(context)
                    .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON),
            ).setLoadControl(loadControl).build()
        } catch (failure: Exception) {
            createPlatformOnlyPlayer(loadControl, failure)
        } catch (failure: LinkageError) {
            createPlatformOnlyPlayer(loadControl, failure)
        }

        player = newPlayer.also { p ->
            p.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_BUFFERING -> onStateChanged?.invoke(STATE_LOADING)
                        Player.STATE_READY -> {
                            if (p.isPlaying) markActuallyPlaying(p)
                        }
                        Player.STATE_IDLE -> onStateChanged?.invoke(STATE_IDLE)
                        Player.STATE_ENDED -> scheduleRetry(p, null)
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (isPlaying) {
                        markActuallyPlaying(p)
                    } else if (p.playbackState == Player.STATE_BUFFERING) {
                        onStateChanged?.invoke(STATE_LOADING)
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    scheduleRetry(p, error)
                }
            })
            currentSurface?.let { surface -> if (surface.isValid) p.setVideoSurface(surface) }
        }
    }

    private fun markActuallyPlaying(expectedPlayer: ExoPlayer) {
        if (player !== expectedPlayer) return
        onStateChanged?.invoke(STATE_PLAYING)
        cancelStableReset()
        val reset = Runnable {
            if (player === expectedPlayer && expectedPlayer.isPlaying) retryCount = 0
        }
        stablePlaybackReset = reset
        retryHandler.postDelayed(reset, STABLE_PLAYBACK_RESET_MS)
    }

    private fun scheduleRetry(expectedPlayer: ExoPlayer, error: PlaybackException?) {
        if (player !== expectedPlayer) return
        if (retryCount >= MAX_RETRIES) {
            onStateChanged?.invoke(STATE_ERROR)
            onError?.invoke(error?.errorCode ?: 0,
                error?.message ?: "直播流已结束或无法继续播放")
            return
        }

        pendingRetry?.let(retryHandler::removeCallbacks)
        val delay = RETRY_DELAYS_MS[retryCount.coerceIn(0, RETRY_DELAYS_MS.lastIndex)]
        retryCount++
        onStateChanged?.invoke(STATE_LOADING)
        val url = currentUrl ?: return
        val retry = Runnable {
            pendingRetry = null
            if (player === expectedPlayer && currentUrl == url) {
                Log.w("LemonTVPreview", "Retry live stream attempt=$retryCount delayMs=$delay")
                prepareInternal(url)
            }
        }
        pendingRetry = retry
        retryHandler.postDelayed(retry, delay)
    }

    private fun createPlatformOnlyPlayer(
        loadControl: DefaultLoadControl,
        failure: Throwable,
    ): ExoPlayer {
        CrashReporter.recordException("LemonTVPreview", "FFmpeg 扩展初始化失败，预览播放器回退系统解码器", failure)
        Log.e("LemonTVPreview", "FFmpeg 扩展初始化失败，预览播放器回退系统解码器", failure)
        return ExoPlayer.Builder(
            context,
            DefaultRenderersFactory(context)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF),
        ).setLoadControl(loadControl).build()
    }

    private fun prepareInternal(url: String) {
        val p = player ?: return
        val uri = Uri.parse(url)
        val userAgent = if (uri.host?.contains("aptv.app", ignoreCase = true) == true) {
            Constants.VIDEO_PLAYER_USER_AGENT_APTV
        } else {
            currentUserAgent?.takeIf { it.isNotBlank() } ?: runCatching {
                SP.getSmartUserAgent(AppGlobal.extractedUserAgent)
            }.getOrDefault("Mozilla/5.0 (Android TV) AppleWebKit/537.36")
        }

        val configuredTimeout = runCatching { SP.videoPlayerLoadTimeout.coerceIn(3_000L, 12_000L).toInt() }
            .getOrDefault(8_000)
        val requestProperties = buildMap {
            currentReferer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
            put("Connection", "keep-alive")
        }
        val dataSourceFactory = DefaultDataSource.Factory(
            context,
            DefaultHttpDataSource.Factory().apply {
                setUserAgent(userAgent)
                setConnectTimeoutMs(configuredTimeout.coerceAtMost(7_000))
                setReadTimeoutMs(configuredTimeout.coerceAtLeast(8_000))
                setKeepPostFor302Redirects(true)
                setAllowCrossProtocolRedirects(true)
                setDefaultRequestProperties(requestProperties)
            },
        )

        val contentType = Util.inferContentType(uri)
        val mediaItemBuilder = MediaItem.Builder().setUri(uri)
        if (contentType == C.CONTENT_TYPE_HLS) {
            // Target the live edge conservatively: 3.5 s is responsive on normal IPTV
            // networks while the min/max range gives Media3 room to absorb jitter.
            mediaItemBuilder.setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(3_500L)
                    .setMinOffsetMs(2_200L)
                    .setMaxOffsetMs(8_000L)
                    .setMinPlaybackSpeed(0.97f)
                    .setMaxPlaybackSpeed(1.03f)
                    .build(),
            )
        }
        val mediaItem = mediaItemBuilder.build()
        val mediaSource: MediaSource = when (contentType) {
            C.CONTENT_TYPE_HLS -> HlsMediaSource.Factory(dataSourceFactory)
                .setAllowChunklessPreparation(true)
                .createMediaSource(mediaItem)
            C.CONTENT_TYPE_RTSP -> RtspMediaSource.Factory().createMediaSource(mediaItem)
            else -> ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
        }

        // Cancel the previous manifest/segment requests immediately before preparing a
        // replacement line. Keep the Surface attached so rebuffer recovery is seamless.
        p.stop()
        p.clearVideoSurface()
        currentSurface?.takeIf { it.isValid }?.let(p::setVideoSurface)
        p.setMediaSource(mediaSource, true)
        p.prepare()
        p.playWhenReady = true
    }
}
