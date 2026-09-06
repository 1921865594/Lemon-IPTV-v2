package top.yogiczy.lemonlnch.ui.screens.leanback.video.player

import android.content.Context
import android.net.Uri
import android.view.SurfaceView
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
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import top.yogiczy.lemonlnch.ui.utils.SP
import androidx.media3.common.PlaybackException as Media3PlaybackException
import top.yogiczy.lemonlnch.data.utils.Constants

@OptIn(UnstableApi::class)
class LeanbackMedia3VideoPlayer(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
) : LeanbackVideoPlayer(coroutineScope) {
    private val videoPlayer = ExoPlayer.Builder(
        context,
        // ON：系统解码优先（4K 视频走 MediaCodec）；FFmpeg 仅补充 AC3/DTS 等系统不支持的音轨。
        // PREFER 会让 FFmpeg 优先于硬件解码，4K HEVC 软解易 OOM/闪退。
        DefaultRenderersFactory(context).setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
    ).setLoadControl(
        DefaultLoadControl.Builder()
            .setBufferDurationsMs(500, 3500, 150, 500)
            .build()
    ).build().apply {
        playWhenReady = false
        // 直播场景更强调首帧响应，降低默认缓冲深度，避免 Android 9 低性能设备长时间积压。
        volume = 1f
    }

    private val contentTypeAttempts = mutableMapOf<Int, Boolean>()
    private var updatePositionJob: Job? = null
    private var prepareGeneration = 0L
    private var activePrepareGeneration = 0L
    
    // 保存当前频道的 UA 和 Referer，供重试时使用
    private var currentUserAgent: String? = null
    private var currentReferer: String? = null

    @OptIn(UnstableApi::class)
    private fun prepare(uri: Uri, contentType: Int? = null, userAgent: String? = null, referer: String? = null) {
        val generation = ++prepareGeneration
        activePrepareGeneration = generation
        updatePositionJob?.cancel()
        updatePositionJob = null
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
                else -> SP.getSmartUserAgent(top.yogiczy.lemonlnch.AppGlobal.extractedUserAgent)
            }
        }
        
        val dataSourceFactory =
            DefaultDataSource.Factory(context, DefaultHttpDataSource.Factory().apply {
                setUserAgent(smartUA)
                // 换台场景不能把坏地址的等待时间带到下一台；Android 9 TV 使用较短连接超时，
                // 但保留足够长的读取超时，避免正常直播分片被误判。
                setConnectTimeoutMs(SP.videoPlayerLoadTimeout.coerceIn(2000L, 3500L).toInt())
                setReadTimeoutMs(SP.videoPlayerLoadTimeout.coerceIn(5000L, 8000L).toInt())
                setKeepPostFor302Redirects(true)
                setAllowCrossProtocolRedirects(true)
                
                // 如果有 Referer，添加到请求头
                if (!referer.isNullOrBlank()) {
                    log.i("使用频道级 Referer: $referer")
                    setDefaultRequestProperties(mapOf("Referer" to referer))
                }
            })

        val mediaItem = MediaItem.fromUri(uri)

        val mediaSource = when (val type = contentType ?: Util.inferContentType(uri)) {
            C.CONTENT_TYPE_HLS -> {
                HlsMediaSource.Factory(dataSourceFactory)
                    .setAllowChunklessPreparation(true)
                    .createMediaSource(mediaItem)
            }

            C.CONTENT_TYPE_RTSP -> {
                RtspMediaSource.Factory().createMediaSource(mediaItem)
            }

            C.CONTENT_TYPE_OTHER -> {
                ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
            }

            else -> {
                triggerError(
                    PlaybackException.UNSUPPORTED_TYPE.copy(
                        errorCodeName = "${PlaybackException.UNSUPPORTED_TYPE.message}_$type"
                    )
                )
                null
            }
        }

        if (mediaSource != null) {
            contentTypeAttempts[contentType ?: Util.inferContentType(uri)] = true
            // 切换频道时先停止旧媒体源，立即取消旧请求；否则旧流可能继续占用连接/解码器。
            videoPlayer.stop()
            // SurfaceView 由 UI 层持有；切台时不要访问不存在的 currentSurface，
            // ExoPlayer 保留现有 SurfaceView 绑定即可。
            videoPlayer.setMediaSource(mediaSource, true)
            videoPlayer.prepare()
            triggerPrepared()
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            triggerResolution(videoSize.width, videoSize.height)
        }

        override fun onPlayerError(ex: Media3PlaybackException) {
            if (activePrepareGeneration != prepareGeneration) return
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
            if (activePrepareGeneration != prepareGeneration) return
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    triggerError(null)
                    triggerBuffering(true)
                }
                Player.STATE_READY -> {
                    triggerReady()

                    updatePositionJob?.cancel()
                    updatePositionJob = coroutineScope.launch {
                        triggerCurrentPosition(-1)
                        while (isActive) {
                            triggerCurrentPosition(videoPlayer.currentPosition)
                            delay(1000)
                        }
                    }
                }
                Player.STATE_IDLE -> {
                    triggerBuffering(false)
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


    override fun initialize() {
        super.initialize()
        videoPlayer.addListener(playerListener)
        videoPlayer.addAnalyticsListener(metadataListener)

    }

    override fun release() {
        prepareGeneration++
        activePrepareGeneration = prepareGeneration
        updatePositionJob?.cancel()
        updatePositionJob = null
        videoPlayer.removeListener(playerListener)
        videoPlayer.removeAnalyticsListener(metadataListener)

        videoPlayer.release()
        super.release()
    }

    @UnstableApi
    override fun prepare(url: String, userAgent: String?, referer: String?) {
        contentTypeAttempts.clear()
        prepare(Uri.parse(url), userAgent = userAgent, referer = referer)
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