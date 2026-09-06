package top.yogiczy.lemonlnch.data.repositories.epg

import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import top.yogiczy.lemonlnch.data.entities.Epg
import top.yogiczy.lemonlnch.data.entities.EpgList
import top.yogiczy.lemonlnch.data.entities.EpgProgramme
import top.yogiczy.lemonlnch.data.entities.EpgProgrammeList
import top.yogiczy.lemonlnch.data.repositories.FileCacheRepository
import top.yogiczy.lemonlnch.data.repositories.epg.fetcher.EpgFetcher
import top.yogiczy.lemonlnch.data.utils.Constants
import top.yogiczy.lemonlnch.utils.Logger
import top.yogiczy.lemonlnch.ui.utils.SP
import java.io.File
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * 节目单获取
 */
class EpgRepository : FileCacheRepository("epg.json") {
    private val log = Logger.create(javaClass.simpleName)
    private val epgXmlRepository = EpgXmlRepository()

    /**
     * 解析节目单xml
     */
    private suspend fun parseFromXml(
        xmlString: String,
        filteredChannels: List<String> = emptyList(),
    ): EpgList = withContext(Dispatchers.Default) {
        if (xmlString.isBlank()) return@withContext EpgList()

        val wantedChannels = filteredChannels
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toHashSet()

        val parser: XmlPullParser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xmlString))

        val channelNames = HashMap<String, String>(wantedChannels.size.coerceAtLeast(16))
        val programmesByChannel = HashMap<String, MutableList<EpgProgramme>>()
        val dateFormat = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)

        fun parseTime(value: String?): Long {
            if (value.isNullOrBlank() || value.length < 14) return 0L
            return runCatching { dateFormat.parse(value)?.time ?: 0L }.getOrDefault(0L)
        }

        var totalChannels = 0
        var matchedChannels = 0
        var parsedProgrammes = 0
        var eventType = parser.eventType

        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "channel" -> {
                        val channelId = parser.getAttributeValue(null, "id").orEmpty()
                        var channelName = channelId
                        val channelDepth = parser.depth

                        var childEvent = parser.next()
                        while (childEvent != XmlPullParser.END_DOCUMENT) {
                            if (childEvent == XmlPullParser.START_TAG && parser.name == "display-name") {
                                val text = parser.nextText().trim()
                                if (text.isNotBlank()) channelName = text
                            }
                            if (childEvent == XmlPullParser.END_TAG && parser.name == "channel" && parser.depth == channelDepth) {
                                break
                            }
                            childEvent = parser.next()
                        }

                        totalChannels++
                        val shouldInclude = wantedChannels.isEmpty() ||
                            channelId in wantedChannels ||
                            channelName in wantedChannels
                        if (shouldInclude && channelId.isNotBlank()) {
                            channelNames[channelId] = channelName
                            programmesByChannel.getOrPut(channelId) { ArrayList(64) }
                            matchedChannels++
                        }
                    }

                    "programme" -> {
                        val channelId = parser.getAttributeValue(null, "channel").orEmpty()
                        val startAt = parser.getAttributeValue(null, "start")
                        val endAt = parser.getAttributeValue(null, "stop")

                        // 无需关注的频道直接跳过整个 programme，避免在超大 XML 上创建大量临时对象。
                        val programmeDepth = parser.depth
                        var title = ""
                        var childEvent = parser.next()
                        while (childEvent != XmlPullParser.END_DOCUMENT) {
                            if (childEvent == XmlPullParser.START_TAG && parser.name == "title") {
                                title = parser.nextText().trim()
                            }
                            if (childEvent == XmlPullParser.END_TAG && parser.name == "programme" && parser.depth == programmeDepth) {
                                break
                            }
                            childEvent = parser.next()
                        }

                        val list = programmesByChannel[channelId] ?: continue
                        if (title.isBlank()) continue

                        list.add(
                            EpgProgramme(
                                startAt = parseTime(startAt),
                                endAt = parseTime(endAt),
                                title = title,
                            )
                        )
                        parsedProgrammes++
                    }
                }
            }
            eventType = parser.next()
        }

        val epgList = channelNames.map { (channelId, channelName) ->
            Epg(
                channel = channelName,
                programmes = EpgProgrammeList(programmesByChannel[channelId].orEmpty()),
            )
        }

        log.i(
            "节目单解析完成: XML=${xmlString.length} 字符, 频道=$totalChannels, " +
                "匹配=$matchedChannels, 节目=$parsedProgrammes"
        )
        EpgList(epgList)
    }

    suspend fun getEpgList(
        xmlUrl: String,
        filteredChannels: List<String> = emptyList(),
        refreshTimeThreshold: Int,
        userAgent: String? = null,
    ) = withContext(Dispatchers.Default) {
        try {
            if (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < refreshTimeThreshold) {
                log.d("未到时间点，不刷新节目单")
                return@withContext EpgList()
            }

            val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            
            // 为每个 URL 生成独立的缓存策略
            val urlHash = xmlUrl.hashCode().toString(16)
            val cacheFile = File(top.yogiczy.lemonlnch.AppGlobal.cacheDir, "epg_$urlHash.json")
            cacheFile.parentFile?.mkdirs()
            
            // 检查缓存是否过期（按日期）
            val needRefresh = if (cacheFile.exists()) {
                val lastModified = cacheFile.lastModified()
                dateFormat.format(System.currentTimeMillis()) != dateFormat.format(lastModified)
            } else {
                true
            }
            
            val xmlJson = if (needRefresh) {
                log.i("下载EPG: $xmlUrl${if (userAgent != null) " (UA: $userAgent)" else ""}")
                val xmlString = epgXmlRepository.getEpgXml(xmlUrl, userAgent)
                val parsed = parseFromXml(xmlString, filteredChannels)
                log.i("解析节目单成功，共 ${parsed.value.size} 个频道")
                val json = Json.encodeToString(parsed.value)
                
                // 保存缓存
                cacheFile.writeText(json)
                log.d("缓存已保存: ${cacheFile.absolutePath}")
                json
            } else {
                log.d("使用缓存数据: ${cacheFile.name}")
                cacheFile.readText()
            }

            val epgList = EpgList(Json.decodeFromString<List<Epg>>(xmlJson))
            log.i("最终返回节目单：共 ${epgList.value.size} 个频道")
            epgList
        } catch (ex: Exception) {
            log.e("获取节目单失败", ex)
            throw Exception(ex)
        }
    }
    
    /**
     * 智能降级获取节目单：按优先级尝试多个 EPG 地址
     * @param primaryUrl 主 EPG 地址（如从直播源中提取的）
     * @param fallbackUrls 降级 EPG 地址列表（按优先级排序）
     * @param filteredChannels 需要过滤的频道列表
     * @param refreshTimeThreshold 刷新时间阈值
     * @return EPG 列表和实际使用的 URL
     */
    suspend fun getEpgListWithFallback(
        primaryUrl: String?,
        fallbackUrls: List<String>,
        filteredChannels: List<String> = emptyList(),
        refreshTimeThreshold: Int,
        userAgent: String? = null,
    ): Pair<EpgList, String?> = withContext(Dispatchers.Default) {
        val urlsToTry = listOfNotNull(primaryUrl) + fallbackUrls
        
        log.i("开始智能降级加载节目单，共 ${urlsToTry.size} 个地址${if (userAgent != null) "，UA: $userAgent" else ""}")
        
        for ((index, url) in urlsToTry.withIndex()) {
            if (url.isBlank()) continue
            
            try {
                log.i("尝试加载节目单 [${index + 1}/${urlsToTry.size}]: $url")
                val epgList = getEpgList(url, filteredChannels, refreshTimeThreshold, userAgent)
                
                // 检查是否有足够多的频道有当前直播节目
                // 判断标准：如果超过20%的频道有当前节目，就认为是有效的EPG数据
                val currentTime = System.currentTimeMillis()
                val channelsWithLiveProgramme = epgList.value.count { epg ->
                    epg.programmes.any { programme ->
                        currentTime in programme.startAt..<programme.endAt
                    }
                }
                val totalChannels = epgList.value.size
                val liveRatio = if (totalChannels > 0) channelsWithLiveProgramme.toFloat() / totalChannels else 0f
                
                log.i("节目单统计: 总频道数=$totalChannels, 有当前节目的频道数=$channelsWithLiveProgramme, 比例=${String.format("%.1f%%", liveRatio * 100)}")
                
                if (epgList.isNotEmpty() && liveRatio >= 0.2f) {
                    log.i("成功加载节目单（${String.format("%.1f%%", liveRatio * 100)}频道有当前节目），使用地址: $url")
                    return@withContext Pair(epgList, url)
                } else if (epgList.isEmpty()) {
                    log.w("节目单为空，尝试下一个地址")
                } else {
                    log.w("节目单有效频道比例过低（${String.format("%.1f%%", liveRatio * 100)}），尝试下一个地址")
                }
            } catch (ex: Exception) {
                log.w("加载节目单失败 [$url]: ${ex.message}，尝试下一个地址")
            }
        }
        
        log.e("所有节目单地址均加载失败")
        return@withContext Pair(EpgList(), null)
    }
}

/**
 * 节目单xml获取
 */
private class EpgXmlRepository : FileCacheRepository("epg.xml") {
    private val log = Logger.create(javaClass.simpleName)

    /**
     * 获取远程xml
     * @param userAgent 可选的 User-Agent，来自直播源 #EXT-X-APP 参数
     */
    private suspend fun fetchXml(url: String, userAgent: String? = null): String = withContext(Dispatchers.IO) {
        log.d("获取远程节目单xml: $url${if (userAgent != null) ", UA: $userAgent" else ""}")

        val client = OkHttpClient()
        val requestBuilder = Request.Builder().url(url)
        
            // 计算最终 UA：当链接域名是 aptv.app 时，强制使用 APTV 专用 UA
            val host = try {
                android.net.Uri.parse(url).host ?: ""
            } catch (e: Exception) { "" }
            val effectiveUserAgent =
                if (host.contains("aptv.app")) Constants.VIDEO_PLAYER_USER_AGENT_APTV else userAgent

            if (!effectiveUserAgent.isNullOrBlank()) {
                // 用 User-Agent 构造请求头（同时保留 X-App-Name 兼容旧逻辑）
                requestBuilder
                    .header("User-Agent", effectiveUserAgent)
                    .header("X-App-Name", effectiveUserAgent)

                // 针对 aptv.app 域名，添加其服务器期望的 Referer/Origin
                if (host.contains("aptv.app")) {
                    requestBuilder
                        .header("Referer", "https://aptv.app/")
                        .header("Origin", "https://aptv.app")
                } else {
                    // 通用策略：用 EPG 域名本身作为 Referer
                    if (host.isNotBlank()) {
                        requestBuilder.header("Referer", "https://$host/")
                    }
                }

                log.i(
                    "EPG请求头 - UA: $effectiveUserAgent, Referer: ${
                        if (host.contains("aptv.app")) "https://aptv.app/" else "https://$host/"
                    }"
                )
            }
        
        val request = requestBuilder.build()

        var lastError: Exception? = null
        val maxAttempts = SP.httpRetryCount.coerceIn(0L, 20L).toInt() + 1
        repeat(maxAttempts) { attempt ->
            try {
                with(client.newCall(request).execute()) {
                    if (!isSuccessful) {
                        throw Exception("获取远程节目单xml失败: $code")
                    }

                    val fetcher = EpgFetcher.instances.first { it.isSupport(url) }
                    return@withContext fetcher.fetch(this)
                }
            } catch (ex: Exception) {
                lastError = ex
                if (attempt + 1 < maxAttempts && SP.httpRetryInterval > 0L) {
                    kotlinx.coroutines.delay(SP.httpRetryInterval)
                }
            }
        }
        throw Exception("获取远程节目单xml失败，请检查网络连接", lastError)
    }

    /**
     * 获取xml
     * @param userAgent 可选的 User-Agent，来自直播源 #EXT-X-APP 参数
     */
    suspend fun getEpgXml(url: String, userAgent: String? = null): String {
        return getOrRefresh(0) {
            fetchXml(url, userAgent)
        }
    }
}
