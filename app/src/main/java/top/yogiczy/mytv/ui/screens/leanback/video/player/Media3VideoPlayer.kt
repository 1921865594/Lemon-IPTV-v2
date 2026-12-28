package top.yogiczy.mytv.ui.screens.leanback.video.player

import android.content.Context
import android.net.Uri
import android.view.SurfaceView
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.util.EventLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yogiczy.mytv.ui.utils.SP
import androidx.media3.common.PlaybackException as Media3PlaybackException
import top.yogiczy.mytv.data.utils.Constants
import top.yogiczy.mytv.utils.CrashReporter

@OptIn(UnstableApi::class)
class LeanbackMedia3VideoPlayer(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
) : LeanbackVideoPlayer(coroutineScope) {
    private val videoPlayer = createPlayerSafely(context).apply {
        playWhenReady = true
    }

    /**
     * FFmpeg 是可选扩展，不应成为应用首屏的硬依赖。
     * 某些 Android TV 固件/ABI 的 JNI 加载可能失败；此时退回 MediaCodec，
     * 至少保证应用能够启动并播放设备本身支持的格式。
     */
    private fun createPlayerSafely(context: Context): ExoPlayer {
        return try {
            ExoPlayer.Builder(
                context,
                // 系统 MediaCodec 优先；FFmpeg 仅补充系统不支持的音轨。
                DefaultRenderersFactory(context)
                    .setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
            ).build()
        } catch (failure: Exception) {
            createPlatformOnlyPlayer(context, failure)
        } catch (failure: LinkageError) {
            // Covers UnsatisfiedLinkError / NoClassDefFoundError from an optional JNI extension.
            createPlatformOnlyPlayer(context, failure)
        }
    }

    private fun createPlatformOnlyPlayer(context: Context, failure: Throwable): ExoPlayer {
        CrashReporter.recordException("LemonTVPlayer", "FFmpeg 扩展初始化失败，回退系统解码器", failure)
        Log.e("LemonTVPlayer", "FFmpeg 扩展初始化失败，回退系统解码器", failure)
        return ExoPlayer.Builder(
            context,
            DefaultRenderersFactory(context)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
        ).build()
    }

    private val contentTypeAttempts = mutableMapOf<Int, Boolean>()
    private var updatePositionJob: Job? = null
    
    // 保存当前频道的 UA 和 Referer，供重试时使用
    private var currentUserAgent: String? = null
    private var currentReferer: String? = null

    @OptIn(UnstableApi::class)
    private fun prepare(
        uri: Uri,
        contentType: Int? = null,
        userAgent: String? = null,
        referer: String? = null,
    ) {
        try {
            // 保存 UA 和 Referer
            if (contentType == null) {
                currentUserAgent = userAgent
                currentReferer = referer
            }

            // 使用智能降级的 User-Agent（优先级：频道UA > 全局UA > 设置UA > 默认UA）
            val host = uri.host ?: ""
            val smartUA = if (host.contains("aptv.app")) {
                log.i("使用 aptv.app 专用 User-Agent: ${Constants.VIDEO_PLAYER_USER_AGENT_APTV}")
                Constants.VIDEO_PLAYER_USER_AGENT_APTV
            } else {
                when {
                    !userAgent.isNullOrBlank() -> {
                        log.i("使用频道级 User-Agent: $userAgent")
                        userAgent
                    }
                    else -> SP.getSmartUserAgent(top.yogiczy.mytv.AppGlobal.extractedUserAgent)
                }
            }

            val dataSourceFactory = DefaultDataSource.Factory(
                context,
                DefaultHttpDataSource.Factory().apply {
                    setUserAgent(smartUA)
                    setConnectTimeoutMs(SP.videoPlayerLoadTimeout.toInt())
                    setReadTimeoutMs(SP.videoPlayerLoadTimeout.toInt())
                    setKeepPostFor302Redirects(true)
                    setAllowCrossProtocolRedirects(true)

                    // 如果有 Referer，添加到请求头
                    if (!referer.isNullOrBlank()) {
                        log.i("使用频道级 Referer: $referer")
                        setDefaultRequestProperties(mapOf("Referer" to referer))
                    }
                },
            )

            val mediaItem = MediaItem.fromUri(uri)
            val inferredContentType = contentType ?: Util.inferContentType(uri)
            val mediaSource = when (val type = inferredContentType) {
                C.CONTENT_TYPE_HLS -> HlsMediaSource.Factory(dataSourceFactory)
                    .createMediaSource(mediaItem)

                C.CONTENT_TYPE_RTSP -> RtspMediaSource.Factory()
                    .createMediaSource(mediaItem)

                C.CONTENT_TYPE_OTHER -> ProgressiveMediaSource.Factory(dataSourceFactory)
                    .createMediaSource(mediaItem)

                else -> {
                    triggerError(
                        PlaybackException.UNSUPPORTED_TYPE.copy(
                            errorCodeName = "${PlaybackException.UNSUPPORTED_TYPE.message}_$type",
                        ),
                    )
                    null
                }
            }

            if (mediaSource != null) {
                contentTypeAttempts[inferredContentType] = true
                videoPlayer.setMediaSource(mediaSource)
                videoPlayer.prepare()
                triggerPrepared()
            }

            updatePositionJob?.cancel()
            updatePositionJob = null
        } catch (failure: Exception) {
            // 频道地址/媒体源构建异常只应使当前频道播放失败，不应导致应用整体闪退。
            log.e("创建播放器媒体源失败：$uri", failure)
            CrashReporter.recordException(
                "LemonTVPlayer",
                "创建播放器媒体源失败：$uri",
                failure,
            )
            triggerError(PlaybackException("PREPARE_FAILED", 10004))
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            triggerResolution(videoSize.width, videoSize.height)
        }

        override fun onPlayerError(ex: Media3PlaybackException) {
            // 如果是直播加载位置错误，尝试重新播放
            if (ex.errorCode == Media3PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                videoPlayer.seekToDefaultPosition()
                videoPlayer.prepare()
            }
            // 当解析容器不支持时，尝试使用其他解析容器
            else if (ex.errorCode == Media3PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED) {
                val uri = videoPlayer.currentMediaItem?.localConfiguration?.uri
                if (uri != null) {
                    if (contentTypeAttempts[C.CONTENT_TYPE_HLS] != true) {
                        prepare(uri, C.CONTENT_TYPE_HLS, currentUserAgent, currentReferer)
                    } else if (contentTypeAttempts[C.CONTENT_TYPE_OTHER] != true) {
                        prepare(uri, C.CONTENT_TYPE_OTHER, currentUserAgent, currentReferer)
                    } else if (contentTypeAttempts[C.CONTENT_TYPE_OTHER] != true) {
                        prepare(uri, C.CONTENT_TYPE_OTHER, currentUserAgent, currentReferer)
                    } else {
                        triggerError(PlaybackException.UNSUPPORTED_TYPE)
                    }
                }
            } else {
                triggerError(
                    PlaybackException(ex.errorCodeName, ex.errorCode)
                )
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_BUFFERING) {
                triggerError(null)
                triggerBuffering(true)
            } else if (playbackState == Player.STATE_READY) {
                triggerReady()

                updatePositionJob?.cancel()
                updatePositionJob = coroutineScope.launch {
                    triggerCurrentPosition(-1)
                    while (true) {
                        triggerCurrentPosition(videoPlayer.currentPosition)
                        delay(1000)
                    }
                }
            }

            if (playbackState != Player.STATE_BUFFERING) {
                triggerBuffering(false)
            }
        }
    }

    private val metadataListener = @UnstableApi object : AnalyticsListener {
        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            metadata = metadata.copy(
                videoMimeType = format.sampleMimeType ?: "",
                videoWidth = format.width,
                videoHeight = format.height,
                videoColor = format.colorInfo?.toLogString() ?: "",
                // TODO 帧率、比特率目前是从tag中获取，有的返回空，后续需要实时计算
                videoFrameRate = format.frameRate,
                videoBitrate = format.bitrate,
            )
            triggerMetadata(metadata)
        }

        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            metadata = metadata.copy(videoDecoder = decoderName)
            triggerMetadata(metadata)
        }

        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            metadata = metadata.copy(
                audioMimeType = format.sampleMimeType ?: "",
                audioChannels = format.channelCount,
                audioSampleRate = format.sampleRate,
            )
            triggerMetadata(metadata)
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            metadata = metadata.copy(audioDecoder = decoderName)
            triggerMetadata(metadata)
        }
    }

    private val eventLogger = EventLogger()

    override fun initialize() {
        super.initialize()
        videoPlayer.addListener(playerListener)
        videoPlayer.addAnalyticsListener(metadataListener)
        videoPlayer.addAnalyticsListener(eventLogger)
    }

    override fun release() {
        videoPlayer.removeListener(playerListener)
        videoPlayer.removeAnalyticsListener(metadataListener)
        videoPlayer.removeAnalyticsListener(eventLogger)
        videoPlayer.release()
        super.release()
    }

    @UnstableApi
    override fun prepare(url: String, userAgent: String?, referer: String?) {
        resetTimeoutJobsForNewPrepare()
        contentTypeAttempts.clear()
        try {
            val normalizedUrl = url.trim()
            require(normalizedUrl.isNotEmpty()) { "播放地址为空" }
            prepare(Uri.parse(normalizedUrl), userAgent = userAgent, referer = referer)
        } catch (failure: Exception) {
            log.e("准备播放地址失败：$url", failure)
            CrashReporter.recordException("LemonTVPlayer", "准备播放地址失败：$url", failure)
            triggerError(PlaybackException("PREPARE_FAILED", 10004))
        }
    }

    override fun play() {
        videoPlayer.play()
    }

    override fun pause() {
        videoPlayer.pause()
    }

    override fun setVideoSurfaceView(surfaceView: SurfaceView) {
        videoPlayer.setVideoSurfaceView(surfaceView)
    }
}