package top.yogiczy.mytv.ui.utils

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.widget.Toast
import com.koushikdutta.async.AsyncServer
import com.koushikdutta.async.http.body.JSONObjectBody
import com.koushikdutta.async.http.body.MultipartFormDataBody
import com.koushikdutta.async.http.server.AsyncHttpServer
import com.koushikdutta.async.http.server.AsyncHttpServerRequest
import com.koushikdutta.async.http.server.AsyncHttpServerResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import top.yogiczy.mytv.AppGlobal
import top.yogiczy.mytv.R
import top.yogiczy.mytv.data.repositories.iptv.IptvRepository
import top.yogiczy.mytv.data.repositories.iptv.LocalIptvSourceRepository
import top.yogiczy.mytv.data.utils.Constants
import top.yogiczy.mytv.utils.ApkInstaller
import top.yogiczy.mytv.utils.Loggable
import top.yogiczy.mytv.utils.Logger
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketException
import java.util.Collections

object HttpServer : Loggable() {
    const val SERVER_PORT = 10481

    // Do not access AppGlobal.cacheDir in the object initializer. HttpServer can be
    // referenced while the first Activity is being created; resolve the cache file
    // only after init(context) has supplied a valid application Context.
    @Volatile
    private var uploadedApkFile: File? = null

    private var showToast: (String) -> Unit = { }
    private var appContext: Context? = null
    private var server: AsyncHttpServer? = null
    private val _iptvSourceImported = MutableSharedFlow<String>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val iptvSourceImported = _iptvSourceImported.asSharedFlow()
    @Volatile
    private var started = false
    @Volatile
    private var starting = false

    val serverUrl: String
        get() = "http://${getLocalIpAddress()}:${SERVER_PORT}"

    /** 仅注册回调，不立刻开端口（进入二维码界面时再 startIfNeeded） */
    fun init(context: Context, showToast: (String) -> Unit) {
        val app = context.applicationContext
        appContext = app
        uploadedApkFile = File(app.cacheDir, "uploaded_apk.apk")
        this.showToast = showToast
    }

    /** 进入后台二维码/设置页时按需启动；已启动则忽略 */
    fun startIfNeeded() {
        val context = appContext ?: return
        synchronized(this) {
            if (started || starting) return
            starting = true
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val httpServer = AsyncHttpServer()
                httpServer.listen(AsyncServer.getDefault(), SERVER_PORT)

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

                httpServer.post("/api/upload/iptv") { request, response ->
                    handleUploadIptv(request, response, context)
                }

                httpServer.post("/api/proxy/test") { request, response ->
                    handleTestProxies(request, response)
                }

                httpServer.post("/api/upload/apk") { request, response ->
                    handleUploadApk(request, response, context)
                }

                synchronized(this@HttpServer) {
                    server = httpServer
                    started = true
                    starting = false
                }
                log.i("设置服务已启动: 0.0.0.0:${SERVER_PORT}")
            } catch (ex: Exception) {
                synchronized(this@HttpServer) {
                    started = false
                    starting = false
                    server = null
                }
                log.e("服务启动失败: ${ex.message}", ex)
                launch(Dispatchers.Main) {
                    Toast.makeText(context, "设置服务启动失败", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /** 应用退出时关闭端口 */
    fun stop() {
        synchronized(this) {
            try {
                server?.stop()
            } catch (ex: Exception) {
                log.e("关闭设置服务失败: ${ex.message}", ex)
            } finally {
                server = null
                started = false
                starting = false
            }
        }
        log.i("设置服务已关闭")
    }

    fun isLocalSettingsUrl(url: String): Boolean {
        return url.contains(":${SERVER_PORT}")
    }

    private fun wrapResponse(response: AsyncHttpServerResponse) = response.apply {
        headers.set(
            "Access-Control-Allow-Methods", "POST, GET, DELETE, PUT, OPTIONS"
        )
        headers.set("Access-Control-Allow-Origin", "*")
        headers.set(
            "Access-Control-Allow-Headers", "Origin, Content-Type, X-Auth-Token"
        )
    }

    private fun handleRawResource(
        response: AsyncHttpServerResponse,
        context: Context,
        contentType: String,
        id: Int,
    ) {
        wrapResponse(response).apply {
            setContentType(contentType)
            send(context.resources.openRawResource(id).readBytes().decodeToString())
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
                            ?: LocalIptvSourceRepository.displayName(
                                appContext ?: AppGlobal.applicationContext,
                                SP.iptvSourceUrl,
                            ).orEmpty(),
                        epgXmlUrl = SP.epgXmlUrl,
                        epgXmlUrlName = SP.iptvSourceNameMap[SP.epgXmlUrl] ?: "",
                        videoPlayerUserAgent = SP.videoPlayerUserAgent,
                        githubProxy = SP.githubProxy,
                        githubProxyEnabled = SP.githubProxyEnabled,
                        githubProxyAutoSelectEnable = SP.githubProxyAutoSelectEnable,
                        githubProxyCandidates = SP.getGithubProxyList(),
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
        val githubProxy = body.optString("githubProxy", "")
        val activateIptvSource = body.optBoolean("activateIptvSource", false)

        if (body.has("githubProxyEnabled")) {
            SP.githubProxyEnabled = body.optBoolean("githubProxyEnabled", true)
        }
        if (body.has("githubProxyAutoSelectEnable")) {
            SP.githubProxyAutoSelectEnable =
                body.optBoolean("githubProxyAutoSelectEnable", true)
        }

        // 自定义 GitHub 加速器：开启时保存后迁移已有源地址
        if (body.has("githubProxy")) {
            val normalized = Constants.normalizeGithubProxy(
                githubProxy.ifBlank { Constants.GITHUB_PROXY }
            )
            SP.rememberGithubProxy(normalized)
            if (normalized != SP.githubProxy) {
                SP.rewriteGithubProxyUrls(normalized)
                showToast("加速器已更新为 $normalized，请重启应用生效")
            } else {
                SP.githubProxy = normalized
            }
        }

        // 普通在线源推送默认只更新历史列表，不自动改变当前源；
        // 本地文件只有在网页显式传入 activateIptvSource=true 后才切换并通知主界面刷新。
        if (iptvSourceUrl.isNotBlank()) {
            val migratedUrl = SP.mapIptvSourceUrl(iptvSourceUrl)
            if (LocalIptvSourceRepository.isLocalSource(migratedUrl) &&
                LocalIptvSourceRepository.fileFor(
                    appContext ?: AppGlobal.applicationContext,
                    migratedUrl,
                ) == null
            ) {
                wrapResponse(response).apply {
                    code(400)
                    setContentType("application/json")
                    send(Json.encodeToString(IptvUploadResult(false, message = "本地直播源文件不存在或已被删除")))
                }
                return
            }
            SP.iptvSourceUrlHistoryList = SP.iptvSourceUrlHistoryList + migratedUrl
            SP.iptvSourceDeletedList = SP.iptvSourceDeletedList - migratedUrl
            // 新源加入后尽快纳入多源融合探测
            SP.markIptvSourceMergeProbeDue()
            // 保存名称映射（同时用于节目单列表展示）
            if (iptvSourceName.isNotBlank()) {
                SP.iptvSourceNameMap = SP.iptvSourceNameMap + (migratedUrl to iptvSourceName.trim().take(80))
            }
            // 本地文件上传后由网页显式确认推送：设为当前源并通知主界面重新加载。
            if (activateIptvSource) {
                SP.iptvSourceUrl = migratedUrl
                SP.setIptvSourceFailReason(migratedUrl, null)
                _iptvSourceImported.tryEmit(migratedUrl)
            }
        }

        if (epgXmlUrl.isNotBlank()) {
            SP.epgXmlUrlHistoryList = SP.epgXmlUrlHistoryList + epgXmlUrl
            // 保存名称映射
            if (epgXmlUrlName.isNotBlank()) {
                SP.iptvSourceNameMap = SP.iptvSourceNameMap + (epgXmlUrl to epgXmlUrlName)
            }
        }

        if (videoPlayerUserAgent.isNotBlank()) {
            SP.videoPlayerUserAgentHistoryList = SP.videoPlayerUserAgentHistoryList + videoPlayerUserAgent
        }

        wrapResponse(response).send("success")
    }

    /**
     * 接收设置网页上传的 .m3u/.m3u8/.txt 文件。
     * 先保存到私有 filesDir，再单独解析验证；验证通过后才纳入源历史列表。
     */
    private fun handleUploadIptv(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
        context: Context,
    ) {
        val body = runCatching { request.getBody<MultipartFormDataBody>() }.getOrNull()
        if (body == null) {
            wrapResponse(response).apply {
                code(400)
                setContentType("application/json")
                send(Json.encodeToString(IptvUploadResult(false, message = "请使用 multipart/form-data 上传文件")))
            }
            return
        }

        var tempFile: File? = null
        var output: java.io.OutputStream? = null
        var total = 0L
        var sawFile = false
        var completed = false
        var savedSourceUrl: String? = null
        val requestLength = request.headers["Content-Length"]?.toLongOrNull() ?: -1L

        body.setMultipartCallback { part ->
            if (part.isFile && output == null) {
                sawFile = true
                val uploadFile = File(
                    LocalIptvSourceRepository.directory(context),
                    "upload_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(8)}.part",
                )
                tempFile = uploadFile
                output = uploadFile.outputStream()
            }
            if (part.isFile) {
                body.setDataCallback { _, bb ->
                    val size = bb.remaining()
                    total += size
                    if (total > LocalIptvSourceRepository.MAX_SOURCE_BYTES) {
                        throw IllegalArgumentException("直播源文件不能超过 20 MB")
                    }
                    output?.write(bb.allByteArray)
                    if (requestLength > 0L) {
                        showToast("正在接收直播源: ${(total * 100 / requestLength).coerceIn(0, 100)}%")
                    }
                }
            }
        }

        request.setEndCallback { error ->
            if (completed) return@setEndCallback
            completed = true
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    if (error != null) {
                        throw IllegalArgumentException("上传失败: ${error.message ?: "网络连接中断"}")
                    }
                    output?.flush()
                    output?.close()
                    if (!sawFile || tempFile == null) throw IllegalArgumentException("没有收到直播源文件")
                    val temp = tempFile!!
                    if (!temp.isFile || temp.length() <= 0L) throw IllegalArgumentException("直播源文件为空")

                    val originalName = body.getField("originalName") ?: "iptv.txt"
                    val extension = originalName.substringAfterLast('.', "txt").lowercase()
                    if (extension !in setOf("m3u", "m3u8", "txt")) {
                        throw IllegalArgumentException("仅支持 .m3u、.m3u8、.txt 文件")
                    }
                    val sourceUrl = LocalIptvSourceRepository.save(
                        context = context,
                        originalName = originalName,
                        input = temp.inputStream(),
                    )
                    savedSourceUrl = sourceUrl
                    temp.delete()

                    // 无论是否开启多源融合，都只解析上传的这一个文件以统计实际分组/频道数。
                    val parsed = IptvRepository().getIptvGroupListForSingleSource(sourceUrl)
                    val channelCount = parsed.sumOf { it.iptvList.size }
                    if (channelCount <= 0) throw IllegalArgumentException("直播源中没有可用频道")
                    val groupCount = parsed.count { it.iptvList.isNotEmpty() }

                    SP.iptvSourceUrlHistoryList = SP.iptvSourceUrlHistoryList + sourceUrl
                    SP.iptvSourceDeletedList = SP.iptvSourceDeletedList - sourceUrl
                    SP.markIptvSourceMergeProbeDue()
                    showToast("文件上传并解析成功：$groupCount 个分组，$channelCount 个频道，请确认源名称后推送")

                    wrapResponse(response).apply {
                        setContentType("application/json")
                        send(Json.encodeToString(
                            IptvUploadResult(
                                success = true,
                                sourceUrl = sourceUrl,
                                name = originalName,
                                groupCount = groupCount,
                                channelCount = channelCount,
                                message = "上传并解析成功，请编辑源名称后点击推送",
                            )
                        ))
                    }
                } catch (ex: Exception) {
                    runCatching { output?.close() }
                    tempFile?.delete()
                    savedSourceUrl?.let { LocalIptvSourceRepository.delete(context, it) }
                    log.e("导入本地直播源失败", ex)
                    wrapResponse(response).apply {
                        code(400)
                        setContentType("application/json")
                        send(Json.encodeToString(
                            IptvUploadResult(
                                success = false,
                                message = ex.message ?: "导入直播源失败",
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

        val apkFile = uploadedApkFile ?: File(context.cacheDir, "uploaded_apk.apk").also {
            uploadedApkFile = it
        }
        val os = apkFile.outputStream()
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
            body.dataEmitter.close()
            os.flush()
            os.close()
            ApkInstaller.installApk(context, apkFile.path)
        }

        wrapResponse(response).send("success")
    }

    /**
     * 用电视本机网络测速加速器（比手机浏览器测更贴近实际播放环境）
     * body: { "proxies": ["https://ghproxy.net/", "https://ghfast.top/"] } 可省略，默认测推荐+历史
     */
    private fun handleTestProxies(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val body = try {
                    request.getBody<JSONObjectBody>()?.get()
                } catch (_: Exception) {
                    null
                }

                val proxies = mutableListOf<String>()
                val arr = body?.optJSONArray("proxies")
                if (arr != null && arr.length() > 0) {
                    for (i in 0 until arr.length()) {
                        val p = arr.optString(i, "").trim()
                        if (p.isNotBlank()) proxies.add(Constants.normalizeGithubProxy(p))
                    }
                }
                if (proxies.isEmpty()) {
                    proxies.addAll(SP.getGithubProxyList())
                }

                val results = GithubProxyTester.testProxies(proxies).map {
                    ProxyTestResult(
                        proxy = it.proxy,
                        ok = it.ok,
                        ms = it.ms,
                        error = it.error,
                    )
                }

                wrapResponse(response).apply {
                    setContentType("application/json")
                    send(Json.encodeToString(ProxyTestResponse(results = results)))
                }
            } catch (ex: Exception) {
                log.e("加速器测速失败", ex)
                wrapResponse(response).apply {
                    code(500)
                    send("test failed: ${ex.message}")
                }
            }
        }
    }

    /**
     * 获取当前设备在实际网络上的 IPv4 地址。
     * 优先读取系统默认/已连接网络的 LinkProperties，不能按 NetworkInterface 的枚举顺序
     * 取第一个地址，因为 Android 电视可能同时存在 VPN、虚拟网卡、以太网和 Wi-Fi 网卡。
     */
    private fun getLocalIpAddress(): String {
        val context = appContext
        val connectivityManager = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

        if (connectivityManager != null) {
            try {
                val activeNetwork = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    connectivityManager.activeNetwork
                } else {
                    null
                }

                val networkCandidates = connectivityManager.allNetworks.mapNotNull { network ->
                    val capabilities = connectivityManager.getNetworkCapabilities(network)
                        ?: return@mapNotNull null

                    // VPN 虚拟网卡地址通常不能被同一局域网内的手机直接访问。
                    if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        return@mapNotNull null
                    }

                    val addresses = connectivityManager.getLinkProperties(network)
                        ?.linkAddresses
                        ?.mapNotNull { it.address as? Inet4Address }
                        ?.filter(::isUsableLocalIpv4)
                        .orEmpty()
                    if (addresses.isEmpty()) return@mapNotNull null

                    val isWifiOrEthernet =
                        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                    val priority = when {
                        network == activeNetwork && isWifiOrEthernet -> 0
                        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> 1
                        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> 2
                        network == activeNetwork -> 3
                        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> 4
                        else -> 5
                    }
                    priority to addresses
                }.sortedBy { it.first }

                networkCandidates.firstOrNull()?.second
                    ?.sortedByDescending { it.isSiteLocalAddress }
                    ?.firstOrNull()
                    ?.hostAddress
                    ?.let { return it }
            } catch (ex: Exception) {
                // 某些精简电视 ROM 的 ConnectivityManager 实现不完整，继续使用网卡回退方案。
                log.w("通过 ConnectivityManager 获取本机 IP 失败：${ex.message}")
            }
        }

        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
                ?.let { Collections.list(it) }
                .orEmpty()
                .filter { intf ->
                    runCatching { intf.isUp && !intf.isLoopback }.getOrDefault(false) &&
                        !intf.name.startsWith("tun", ignoreCase = true) &&
                        !intf.name.startsWith("ppp", ignoreCase = true) &&
                        !intf.name.startsWith("wg", ignoreCase = true) &&
                        !intf.name.startsWith("tap", ignoreCase = true) &&
                        !intf.name.startsWith("ipsec", ignoreCase = true) &&
                        !intf.name.startsWith("utun", ignoreCase = true)
                }
                .sortedBy { intf ->
                    when {
                        intf.name.startsWith("wlan", ignoreCase = true) ||
                            intf.name.startsWith("wifi", ignoreCase = true) -> 0
                        intf.name.startsWith("eth", ignoreCase = true) ||
                            intf.name.startsWith("en", ignoreCase = true) -> 1
                        else -> 2
                    }
                }

            interfaces.asSequence()
                .flatMap { Collections.list(it.inetAddresses).asSequence() }
                .filterIsInstance<Inet4Address>()
                .filter(::isUsableLocalIpv4)
                .sortedByDescending { it.isSiteLocalAddress }
                .firstOrNull()
                ?.hostAddress
                ?: "0.0.0.0"
        } catch (ex: SocketException) {
            log.e("获取本机 IPv4 地址失败：${ex.message}", ex)
            "0.0.0.0"
        }
    }

    private fun isUsableLocalIpv4(address: InetAddress): Boolean =
        !address.isAnyLocalAddress &&
            !address.isLoopbackAddress &&
            !address.isLinkLocalAddress &&
            !address.isMulticastAddress
}

@Serializable
private data class AllSettings(
    val appTitle: String,
    val appRepo: String,
    val iptvSourceUrl: String,
    val iptvSourceName: String,
    val epgXmlUrl: String,
    val epgXmlUrlName: String,
    val videoPlayerUserAgent: String,
    val githubProxy: String,
    val githubProxyEnabled: Boolean = true,
    val githubProxyAutoSelectEnable: Boolean = true,
    val githubProxyCandidates: List<String> = emptyList(),

    val logHistory: List<Logger.HistoryItem>,
)

@Serializable
private data class IptvUploadResult(
    val success: Boolean,
    val sourceUrl: String? = null,
    val name: String? = null,
    val groupCount: Int = 0,
    val channelCount: Int = 0,
    val message: String? = null,
)

@Serializable
private data class ProxyTestResult(
    val proxy: String,
    val ok: Boolean,
    val ms: Long,
    val error: String? = null,
)

@Serializable
private data class ProxyTestResponse(
    val results: List<ProxyTestResult>,
)