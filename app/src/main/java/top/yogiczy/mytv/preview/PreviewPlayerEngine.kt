package top.yogiczy.mytv.preview

import android.content.Context
import android.net.Uri
import android.view.Surface
import android.util.Log
import android.os.Handler
import android.os.Looper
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
 * 桌面预览专用播放器。
 *
 * 与现有 Compose 播放器使用同一 Media3 技术栈，但实例独立在 PreviewService 进程中，
 * Surface 可以在“桌面卡片”和“全屏 Activity”之间动态切换。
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

    var onError: ((Int, String?) -> Unit)? = null
    var onStateChanged: ((Int) -> Unit)? = null

    companion object {
        const val STATE_IDLE = 0
        const val STATE_PLAYING = 1
        const val STATE_PAUSED = 2
        const val STATE_ERROR = 3
        private const val MAX_RETRIES = 3
    }

    fun attachSurface(surface: Surface?) {
        currentSurface = surface
        val p = player ?: return
        if (surface != null && surface.isValid) {
            p.setVideoSurface(surface)
        } else {
            p.clearVideoSurface()
        }
    }

    fun start(url: String, userAgent: String? = null, referer: String? = null) {
        if (url.isBlank()) return
        currentUrl = url
        currentUserAgent = userAgent?.takeIf { it.isNotBlank() }
        currentReferer = referer?.takeIf { it.isNotBlank() }
        retryCount = 0
        ensurePlayer()
        prepareInternal(url)
    }

    fun pause() {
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
        onStateChanged?.invoke(STATE_PLAYING)
    }

    /** True only after the decoder is actually rendering, not merely after playWhenReady is set. */
    fun isPlaying(): Boolean = player?.isPlaying == true

    fun currentPosition(): Long = player?.currentPosition ?: 0L

    fun stop() {
        player?.stop()
        onStateChanged?.invoke(STATE_IDLE)
    }

    fun release() {
        retryHandler.removeCallbacksAndMessages(null)
        currentSurface = null
        player?.release()
        player = null
        currentUrl = null
        currentUserAgent = null
        currentReferer = null
        retryCount = 0
        onStateChanged?.invoke(STATE_IDLE)
    }

    private fun ensurePlayer() {
        if (player != null) return

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                1000, // min
                2000, // max
                500,  // playback
                1000  // rebuffer
            )
            .build()

        val newPlayer = try {
            ExoPlayer.Builder(
                context,
                DefaultRenderersFactory(context)
                    .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            ).setLoadControl(loadControl).build()
        } catch (failure: Exception) {
            createPlatformOnlyPlayer(loadControl, failure)
        } catch (failure: LinkageError) {
            createPlatformOnlyPlayer(loadControl, failure)
        }

        player = newPlayer.also { p ->
                p.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY && p.playWhenReady) {
                            retryCount = 0
                            onStateChanged?.invoke(STATE_PLAYING)
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        if (retryCount < MAX_RETRIES) {
                            retryCount++
                            // 统一使用简单重试，避免桌面端轮询。
                            retryHandler.postDelayed({
                                val url = currentUrl
                                if (!url.isNullOrBlank() && player === p) prepareInternal(url)
                            }, 1000L * retryCount)
                        } else {
                            onStateChanged?.invoke(STATE_ERROR)
                            onError?.invoke(error.errorCode, error.message)
                        }
                    }
                })
                currentSurface?.let { surface ->
                    if (surface.isValid) p.setVideoSurface(surface)
                }
            }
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
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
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

        val dataSourceFactory = DefaultDataSource.Factory(
            context,
            DefaultHttpDataSource.Factory().apply {
                setUserAgent(userAgent)
                setConnectTimeoutMs(SP.videoPlayerLoadTimeout.coerceIn(2000L, 10_000L).toInt())
                setReadTimeoutMs(SP.videoPlayerLoadTimeout.coerceIn(5000L, 10_000L).toInt())
                setKeepPostFor302Redirects(true)
                setAllowCrossProtocolRedirects(true)
                currentReferer?.takeIf { it.isNotBlank() }?.let { referer ->
                    setDefaultRequestProperties(mapOf("Referer" to referer))
                }
            }
        )

        val mediaItem = MediaItem.fromUri(uri)
        val mediaSource: MediaSource = when (Util.inferContentType(uri)) {
            C.CONTENT_TYPE_HLS ->
                HlsMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
            C.CONTENT_TYPE_RTSP ->
                RtspMediaSource.Factory().createMediaSource(mediaItem)
            else ->
                ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
        }

        // 立刻终止上一个 URL 的加载，避免切换频道时旧请求继续占用连接/解码资源。
        p.stop()
        p.clearVideoSurface()
        currentSurface?.let { surface ->
            if (surface.isValid) p.setVideoSurface(surface)
        }
        p.setMediaSource(mediaSource, true)
        p.prepare()
        p.playWhenReady = true
    }
}
