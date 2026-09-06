package top.yogiczy.lemonlnch.ui.utils

import android.content.Context
import android.widget.Toast
import com.koushikdutta.async.AsyncServer
import com.koushikdutta.async.http.body.JSONObjectBody
import com.koushikdutta.async.http.body.MultipartFormDataBody
import com.koushikdutta.async.http.server.AsyncHttpServer
import com.koushikdutta.async.http.server.AsyncHttpServerRequest
import com.koushikdutta.async.http.server.AsyncHttpServerResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import top.yogiczy.lemonlnch.AppGlobal
import top.yogiczy.lemonlnch.R
import top.yogiczy.lemonlnch.data.repositories.iptv.LocalIptvSourceRepository
import top.yogiczy.lemonlnch.data.repositories.iptv.IptvRepository
import top.yogiczy.lemonlnch.data.utils.Constants
import top.yogiczy.lemonlnch.utils.ApkInstaller
import top.yogiczy.lemonlnch.utils.Loggable
import top.yogiczy.lemonlnch.utils.Logger
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.SocketException

object HttpServer : Loggable() {
    private const val SERVER_PORT = 10481

    private val uploadedApkFile = File(AppGlobal.cacheDir, "uploaded_apk.apk").apply {
        deleteOnExit()
    }

    private var server: AsyncHttpServer? = null
    private var showToast: (String) -> Unit = {}

    private val _iptvSourceImported = MutableSharedFlow<String>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val iptvSourceImported = _iptvSourceImported.asSharedFlow()

    val serverUrl: String
        get() = "http://${getLocalIpAddress()}:$SERVER_PORT"

    @Synchronized
    fun start(context: Context, showToast: (String) -> Unit) {
        this.showToast = showToast
        if (server != null) return

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val httpServer = AsyncHttpServer()
                httpServer.listen(AsyncServer.getDefault(), SERVER_PORT)
                server = httpServer

                httpServer.get("/") { _, response ->
                    handleRawResource(response, context, "text/html", R.raw.index)
                }
                httpServer.get("/index_css.css") { _, response ->
                    handleRawResource(response, context, "text/css", R.raw.index_css)
                }
                httpServer.get("/index_js.js") { _, response ->
                    handleRawResource(response, context, "text/javascript", R.raw.index_js)
                }

                httpServer.get("/api/settings") { _, response ->
                    handleGetSettings(response)
                }

                httpServer.post("/api/settings") { request, response ->
                    handleSetSettings(request, response)
                }

                // 网页端直接上传本地 .m3u/.txt 文件，上传后立即设为当前直播源。
                httpServer.post("/api/upload/iptv") { request, response ->
                    handleUploadIptv(request, response, context)
                }

                httpServer.post("/api/upload/apk") { request, response ->
                    handleUploadApk(request, response, context)
                }

                log.i("服务已启动: 0.0.0.0:$SERVER_PORT")
            } catch (ex: Exception) {
                server = null
                log.e("服务启动失败: ${ex.message}", ex)
                launch(Dispatchers.Main) {
                    Toast.makeText(context, "设置服务启动失败", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun wrapResponse(response: AsyncHttpServerResponse) = response.apply {
        headers.set("Access-Control-Allow-Methods", "POST, GET, DELETE, PUT, OPTIONS")
        headers.set("Access-Control-Allow-Origin", "*")
        headers.set("Access-Control-Allow-Headers", "Origin, Content-Type, X-Auth-Token")
    }

    private fun handleRawResource(
        response: AsyncHttpServerResponse,
        context: Context,
        contentType: String,
        id: Int,
    ) {
        wrapResponse(response).apply {
            setContentType(contentType)
            send(context.resources.openRawResource(id).bufferedReader().use { it.readText() })
        }
    }

    private fun handleGetSettings(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            setContentType("application/json")
            send(
                Json.encodeToString(
                    AllSettings(
                        appTitle = Constants.APP_TITLE,
                        appRepo = Constants.APP_REPO,
                        iptvSourceUrl = SP.iptvSourceUrl,
                        iptvSourceName = SP.iptvSourceNameMap[SP.iptvSourceUrl]
                            ?: LocalIptvSourceRepository.displayName(AppGlobal.applicationContext, SP.iptvSourceUrl).orEmpty(),
                        epgXmlUrl = SP.epgXmlUrl,
                        epgXmlUrlName = SP.iptvSourceNameMap[SP.epgXmlUrl] ?: "",
                        videoPlayerUserAgent = SP.videoPlayerUserAgent,
                        logHistory = Logger.history,
                    )
                )
            )
        }
    }

    private fun handleSetSettings(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val iptvSourceUrl = body.optString("iptvSourceUrl", "")
        val iptvSourceName = body.optString("iptvSourceName", "")
        val epgXmlUrl = body.optString("epgXmlUrl", "")
        val epgXmlUrlName = body.optString("epgXmlUrlName", "")
        val videoPlayerUserAgent = body.optString("videoPlayerUserAgent", "")

        if (iptvSourceUrl.isNotBlank()) {
            if (LocalIptvSourceRepository.isLocalSource(iptvSourceUrl) &&
                LocalIptvSourceRepository.fileFor(AppGlobal.applicationContext, iptvSourceUrl) == null
            ) {
                wrapResponse(response).apply {
                    code(400)
                    setContentType("application/json")
                    send(Json.encodeToString(IptvUploadResult(false, message = "本地直播源文件不存在")))
                }
                return
            }

            SP.iptvSourceUrlHistoryList = SP.iptvSourceUrlHistoryList + iptvSourceUrl
            SP.iptvSourceDeletedList = SP.iptvSourceDeletedList - iptvSourceUrl
            if (iptvSourceName.isNotBlank()) {
                SP.iptvSourceNameMap = SP.iptvSourceNameMap + (iptvSourceUrl to iptvSourceName.trim().take(80))
            }
            SP.iptvSourceUrl = iptvSourceUrl
            _iptvSourceImported.tryEmit(iptvSourceUrl)
        }

        if (epgXmlUrl.isNotBlank()) {
            SP.epgXmlUrlHistoryList = SP.epgXmlUrlHistoryList + epgXmlUrl
            if (epgXmlUrlName.isNotBlank()) {
                SP.iptvSourceNameMap = SP.iptvSourceNameMap + (epgXmlUrl to epgXmlUrlName)
            }
        }

        if (videoPlayerUserAgent.isNotBlank()) {
            SP.videoPlayerUserAgentHistoryList = SP.videoPlayerUserAgentHistoryList + videoPlayerUserAgent
        }

        wrapResponse(response).send("success")
    }

    private fun handleUploadIptv(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
        context: Context,
    ) {
        val body = runCatching { request.getBody<MultipartFormDataBody>() }.getOrNull()
        if (body == null) {
            wrapResponse(response).code(400).send("请使用 multipart/form-data 上传文件")
            return
        }

        var tempFile: File? = null
        var output: java.io.OutputStream? = null
        var total = 0L
        var sawFile = false
        var completed = false
        val requestLength = request.headers["Content-Length"]?.toLongOrNull() ?: -1L

        body.setMultipartCallback { part ->
            if (part.isFile && output == null) {
                sawFile = true
                // 文件名通过独立 multipart 字段 originalName 传输，兼容 AndroidAsync 的不同版本。
                val target = File(
                    LocalIptvSourceRepository.directory(context),
                    "upload_${System.currentTimeMillis()}.txt"
                )
                tempFile = File(target.parentFile, ".${target.name}.part")
                output = tempFile!!.outputStream()
            }
            if (part.isFile) {
                body.setDataCallback { _, bb ->
                    val size = bb.remaining()
                    total += size
                    if (total > 20L * 1024L * 1024L) {
                        throw IllegalArgumentException("直播源文件不能超过 20 MB")
                    }
                    output?.write(bb.allByteArray)
                    if (requestLength > 0L) {
                        showToast("正在接收直播源: ${(total * 100 / requestLength).coerceIn(0, 100)}%")
                    }
                }
            }
        }

        // 不再手动 close dataEmitter。AndroidAsync 会在请求体完整解析后触发 request 的 end callback；
        // 提前关闭 emitter 会导致浏览器上传尚未结束时连接被截断。
        request.setEndCallback { error ->
            if (completed) return@setEndCallback
            completed = true
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    if (error != null) throw IllegalArgumentException("上传失败: ${error.message ?: "网络连接中断"}")
                    output?.flush()
                    output?.close()
                    if (!sawFile || tempFile == null) throw IllegalArgumentException("没有收到直播源文件")
                    val temp = tempFile!!
                    if (!temp.exists() || temp.length() == 0L) throw IllegalArgumentException("直播源文件为空")

                    val originalName = body.getField("originalName") ?: "iptv.txt"
                    val safeName = originalName
                        .substringAfterLast('/')
                        .substringAfterLast('\\')
                        .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                        .ifBlank { "iptv.txt" }
                    val extension = safeName.substringAfterLast('.', "txt").lowercase()
                    if (extension !in setOf("m3u", "m3u8", "txt")) {
                        throw IllegalArgumentException("仅支持 .m3u、.m3u8、.txt 文件")
                    }
                    val finalFile = File(
                        temp.parentFile,
                        "upload_${System.currentTimeMillis()}_${safeName.take(80)}"
                    )
                    if (finalFile.exists()) finalFile.delete()
                    if (!temp.renameTo(finalFile)) {
                        temp.copyTo(finalFile, overwrite = true)
                        temp.delete()
                    }

                    // 先解析再写入设置。格式错误的文件不会污染当前直播源。
                    val sourceUrl = LocalIptvSourceRepository.sourceUrl(finalFile.name)
                    val parsed = IptvRepository().getIptvGroupList(
                        sourceUrl = sourceUrl,
                        cacheTime = 0L,
                        simplify = false,
                        forceRefresh = false,
                    )
                    val channelCount = parsed.flatMap { it.iptvList }.size
                    if (channelCount == 0) throw IllegalArgumentException("直播源中没有可用频道")
                    val groupCount = parsed.size

                    // 上传阶段只完成文件落盘+解析验证，不切换当前源。
                    // 网页端编辑源名称后点击“推送本地直播源”时，再通过 /api/settings 正式启用。
                    SP.iptvSourceUrlHistoryList = SP.iptvSourceUrlHistoryList + sourceUrl
                    SP.iptvSourceDeletedList = SP.iptvSourceDeletedList - sourceUrl
                    showToast("文件上传并解析成功：$groupCount 个分组，$channelCount 个频道，请确认源名称后推送")

                    wrapResponse(response).apply {
                        setContentType("application/json")
                        send(Json.encodeToString(
                            IptvUploadResult(
                                success = true,
                                sourceUrl = sourceUrl,
                                name = finalFile.name,
                                groupCount = groupCount,
                                channelCount = channelCount,
                                message = "上传并解析成功，请编辑源名称后点击推送",
                            )
                        ))
                    }
                } catch (e: Exception) {
                    runCatching { output?.close() }
                    tempFile?.delete()
                    log.e("导入本地直播源失败", e)
                    wrapResponse(response).apply {
                        code(400)
                        setContentType("application/json")
                        send(Json.encodeToString(
                            IptvUploadResult(
                                success = false,
                                message = e.message ?: "导入直播源失败",
                            )
                        ))
                    }
                }
            }
        }
    }

    private fun handleUploadApk(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
        context: Context,
    ) {
        val body = request.getBody<MultipartFormDataBody>()
        val os = uploadedApkFile.outputStream()
        val contentLength = request.headers["Content-Length"]?.toLong() ?: 1
        var hasReceived = 0L

        body.setMultipartCallback { part ->
            if (part.isFile) {
                body.setDataCallback { _, bb ->
                    val byteArray = bb.allByteArray
                    hasReceived += byteArray.size
                    showToast("正在接收文件: ${(hasReceived * 100f / contentLength).toInt()}%")
                    os.write(byteArray)
                }
            }
        }

        body.setEndCallback {
            showToast("文件接收完成")
            os.flush()
            os.close()
            ApkInstaller.installApk(context, uploadedApkFile.path)
        }

        wrapResponse(response).send("success")
    }

    private fun getLocalIpAddress(): String {
        val defaultIp = "0.0.0.0"
        try {
            val en = NetworkInterface.getNetworkInterfaces()
            while (en.hasMoreElements()) {
                val intf = en.nextElement()
                val enumIpAddr = intf.inetAddresses
                while (enumIpAddr.hasMoreElements()) {
                    val inetAddress = enumIpAddr.nextElement()
                    if (!inetAddress.isLoopbackAddress && inetAddress is Inet4Address) {
                        return inetAddress.hostAddress ?: defaultIp
                    }
                }
            }
            return defaultIp
        } catch (ex: SocketException) {
            log.e("IP Address: ${ex.message}", ex)
            return defaultIp
        }
    }
}

@Serializable
private data class IptvUploadResult(
    val success: Boolean,
    val sourceUrl: String = "",
    val name: String = "",
    val groupCount: Int = 0,
    val channelCount: Int = 0,
    val message: String = "",
)

@Serializable
private data class AllSettings(
    val appTitle: String,
    val appRepo: String,
    val iptvSourceUrl: String,
    val iptvSourceName: String,
    val epgXmlUrl: String,
    val epgXmlUrlName: String,
    val videoPlayerUserAgent: String,
    val logHistory: List<Logger.HistoryItem>,
)
