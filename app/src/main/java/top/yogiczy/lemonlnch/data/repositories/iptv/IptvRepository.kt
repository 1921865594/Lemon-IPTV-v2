package top.yogiczy.lemonlnch.data.repositories.iptv

import android.net.Uri
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import top.yogiczy.lemonlnch.AppGlobal
import top.yogiczy.lemonlnch.R
import top.yogiczy.lemonlnch.data.entities.Iptv
import top.yogiczy.lemonlnch.data.entities.IptvGroup
import top.yogiczy.lemonlnch.data.entities.IptvGroupList
import top.yogiczy.lemonlnch.data.entities.IptvList
import top.yogiczy.lemonlnch.data.repositories.FileCacheRepository
import top.yogiczy.lemonlnch.data.repositories.iptv.parser.IptvParser
import top.yogiczy.lemonlnch.data.repositories.iptv.parser.M3uIptvParser
import top.yogiczy.lemonlnch.data.utils.Constants
import top.yogiczy.lemonlnch.ui.utils.SP
import top.yogiczy.lemonlnch.utils.Logger

/**
 * 直播源获取/缓存。
 *
 * 启动路径只读当前源缓存，不联网；网络刷新与跨源处理由 ViewModel 在后台执行。
 * 每个远程源使用独立缓存文件，避免多源互相覆盖。
 */
class IptvRepository : FileCacheRepository("iptv.txt") {
    private val log = Logger.create(javaClass.simpleName)

    var extractedEpgUrls: List<String> = emptyList()
        private set
    var extractedUserAgent: String? = null
        private set
    var extractedAppName: String? = null
        private set

    private val legacyCacheFile: File
        get() = File(AppGlobal.cacheDir, "iptv.txt")

    private val legacySourceMarker: File
        get() = File(AppGlobal.cacheDir, "iptv_source.url")

    companion object {
        private val sourceHttpClient: OkHttpClient by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }

        private const val SOURCE_CACHE_PREFIX = "iptv_"
        private const val SOURCE_CACHE_SUFFIX = ".txt"
    }

    private fun cacheFileFor(sourceUrl: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(sourceUrl.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(32)
        return File(AppGlobal.cacheDir, "$SOURCE_CACHE_PREFIX$digest$SOURCE_CACHE_SUFFIX")
    }

    /** 只检查缓存文件时间，不读取/解析内容。用于冷启动阶段避免重复解析。 */
    suspend fun isCachedSourceFresh(sourceUrl: String, cacheTime: Long): Boolean = withContext(Dispatchers.IO) {
        if (LocalIptvSourceRepository.isLocalSource(sourceUrl)) return@withContext true
        if (cacheTime <= 0L) return@withContext false
        val file = cacheFileFor(sourceUrl)
        if (!file.isFile || file.length() <= 0L) return@withContext false
        (System.currentTimeMillis() - file.lastModified()) < cacheTime
    }

    private suspend fun readCachedSource(sourceUrl: String): String? = withContext(Dispatchers.IO) {
        val file = cacheFileFor(sourceUrl)
        if (file.isFile && file.length() > 0L) {
            return@withContext runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
        }

        // 兼容旧版本的一次性 iptv.txt 缓存，读取成功后迁移到新文件。
        val legacyMatches = runCatching {
            legacySourceMarker.isFile && legacySourceMarker.readText(Charsets.UTF_8).trim() == sourceUrl
        }.getOrDefault(false)
        if (legacyMatches && legacyCacheFile.isFile && legacyCacheFile.length() > 0L) {
            val data = runCatching { legacyCacheFile.readText(Charsets.UTF_8) }.getOrNull()
            if (!data.isNullOrBlank()) {
                runCatching {
                    AppGlobal.cacheDir.mkdirs()
                    file.writeText(data, Charsets.UTF_8)
                }
                return@withContext data
            }
        }
        null
    }

    private suspend fun writeCachedSource(sourceUrl: String, data: String) = withContext(Dispatchers.IO) {
        runCatching {
            val file = cacheFileFor(sourceUrl)
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, ".${file.name}.part")
            tmp.writeText(data, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }.onFailure {
            log.w("保存直播源缓存失败: ${it.message}")
        }
    }

    private suspend fun fetchSource(sourceUrl: String, forceRefresh: Boolean = false): String =
        withContext(Dispatchers.IO) {
            if (LocalIptvSourceRepository.isLocalSource(sourceUrl)) {
                return@withContext LocalIptvSourceRepository.read(AppGlobal.applicationContext, sourceUrl)
            }

            val requestBuilder = Request.Builder().url(sourceUrl)
            val host = runCatching { Uri.parse(sourceUrl).host.orEmpty() }.getOrDefault("")
            if (host.contains("aptv.app", ignoreCase = true)) {
                requestBuilder
                    .header("User-Agent", Constants.VIDEO_PLAYER_USER_AGENT_APTV)
                    .header("X-App-Name", Constants.VIDEO_PLAYER_USER_AGENT_APTV)
            }
            if (forceRefresh) {
                requestBuilder
                    .cacheControl(
                        CacheControl.Builder().noCache().noStore().build()
                    )
                    .header("Pragma", "no-cache")
                    .header("Cache-Control", "no-cache, no-store, must-revalidate")
            }

            var lastError: Exception? = null
            val maxAttempts = SP.httpRetryCount.coerceIn(0L, 20L).toInt() + 1
            repeat(maxAttempts) { attempt ->
                try {
                    sourceHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                        if (!response.isSuccessful) {
                            throw IllegalStateException("获取远程直播源失败: HTTP ${response.code}")
                        }
                        val content = response.body?.string().orEmpty()
                        if (content.isBlank()) throw IllegalStateException("直播源内容为空")
                        log.i("下载完成，内容长度: ${content.length} 字符，尝试次数: ${attempt + 1}")
                        return@withContext content
                    }
                } catch (ex: Exception) {
                    lastError = ex
                    if (attempt + 1 < maxAttempts && SP.httpRetryInterval > 0L) {
                        kotlinx.coroutines.delay(SP.httpRetryInterval)
                    }
                }
            }
            throw IllegalStateException("获取远程直播源失败，请检查网络连接", lastError)
        }

    private fun simplifyTest(group: IptvGroup, iptv: Iptv): Boolean =
        iptv.name.lowercase().startsWith("cctv") || iptv.name.endsWith("卫视")

    suspend fun getCachedIptvGroupList(
        sourceUrl: String,
        simplify: Boolean = false,
    ): IptvGroupList? = withContext(Dispatchers.IO) {
        val sourceData = if (LocalIptvSourceRepository.isLocalSource(sourceUrl)) {
            runCatching { LocalIptvSourceRepository.read(AppGlobal.applicationContext, sourceUrl) }
                .getOrNull()
        } else {
            readCachedSource(sourceUrl)
        }
        if (sourceData.isNullOrBlank()) return@withContext null

        runCatching { parseSource(sourceUrl, sourceData, simplify) }
            .onFailure { log.w("缓存直播源解析失败: ${it.message}") }
            .getOrNull()
    }

    /** 首次安装无缓存时使用 APK 内置源，保证首页不被网络阻塞。 */
    suspend fun getBundledFallbackIptvGroupList(
        simplify: Boolean = false,
    ): IptvGroupList? = withContext(Dispatchers.IO) {
        runCatching {
            val data = AppGlobal.applicationContext.resources
                .openRawResource(R.raw.iptv_default)
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            parseSource(Constants.IPTV_SOURCE_URL, data, simplify)
        }.onFailure { log.e("读取内置直播源失败", it) }.getOrNull()
    }

    private suspend fun parseSource(
        sourceUrl: String,
        sourceData: String,
        simplify: Boolean,
    ): IptvGroupList = withContext(Dispatchers.Default) {
        val parser = IptvParser.instances.first { it.isSupport(sourceUrl, sourceData) }
        val groupList = parser.parse(sourceData)
        // 只有当前源才更新全局播放器/EPG 元数据；后台并行解析其它缓存源不能覆盖它。
        if (sourceUrl == SP.iptvSourceUrl) {
            updateExtractedMetadata(parser)
        }
        if (!simplify) return@withContext groupList

        IptvGroupList(
            groupList.map { group ->
                IptvGroup(
                    name = group.name,
                    iptvList = IptvList(group.iptvList.filter { iptv -> simplifyTest(group, iptv) }),
                )
            }.filter { it.iptvList.isNotEmpty() }
        )
    }

    private fun updateExtractedMetadata(parser: IptvParser) {
        if (parser is M3uIptvParser) {
            extractedEpgUrls = parser.extractedEpgUrls
            extractedUserAgent = parser.extractedUserAgent
            extractedAppName = parser.extractedAppName
            AppGlobal.extractedUserAgent = parser.extractedUserAgent
            AppGlobal.extractedAppName = parser.extractedAppName
        } else {
            extractedEpgUrls = emptyList()
            extractedUserAgent = null
            extractedAppName = null
        }
    }

    /**
     * 合并多个直播源。当前源优先保证可立即播放，其余源并发加载。
     * 单个源失败不会影响其它源；去重/合并在结果层统一处理。
     */
    suspend fun getMergedIptvGroupList(
        currentSourceUrl: String,
        sourceUrls: List<String>,
        cacheTime: Long,
        simplify: Boolean = false,
        forceRefresh: Boolean = false,
    ): IptvGroupList = coroutineScope {
        val orderedSources = (listOf(currentSourceUrl) + sourceUrls)
            .filter { it.isNotBlank() }
            .distinct()

        val loaded = orderedSources.map { source ->
            async(Dispatchers.IO) {
                try {
                    source to getIptvGroupList(
                        sourceUrl = source,
                        cacheTime = cacheTime,
                        simplify = simplify,
                        // 首次合并也允许命中缓存；无缓存时再联网。
                        forceRefresh = forceRefresh && source == currentSourceUrl,
                    )
                } catch (error: Exception) {
                    log.w("多源合并跳过 $source: ${error.message}")
                    null
                }
            }
        }.awaitAll().filterNotNull()

        mergeGroupLists(loaded)
    }

    /** 将多个已解析直播源合并成一份列表：同名频道只保留一个 UI 项，所有 URL 汇聚到该频道。 */
    fun mergeGroupLists(sourceGroups: List<Pair<String, IptvGroupList>>): IptvGroupList {
        if (sourceGroups.isEmpty()) return IptvGroupList()

        fun canonical(value: String): String = value.trim().lowercase()
            .replace(Regex("\\s+"), "")
            .replace("-", "")
            .replace("_", "")
            .replace("频道", "")

        fun aliases(channel: Iptv): Set<String> = setOf(channel.name, channel.channelName)
            .map { canonical(it) }
            .filter { it.isNotBlank() }
            .toSet()

        data class MergedEntry(
            var iptv: Iptv,
            val aliases: MutableSet<String>,
            val groupName: String,
        )

        val entries = mutableListOf<MergedEntry>()
        val groups = LinkedHashMap<String, MutableList<Iptv>>()

        for ((source, list) in sourceGroups) {
            for (group in list) {
                val groupName = group.name.ifBlank { "其他" }
                val bucket = groups.getOrPut(groupName) { mutableListOf() }

                for (channel in group.iptvList) {
                    if (channel.urlList.isEmpty()) continue
                    val channelAliases = aliases(channel)
                    if (channelAliases.isEmpty()) continue

                    val entry = entries.firstOrNull { it.aliases.intersect(channelAliases).isNotEmpty() }
                    if (entry == null) {
                        val first = channel.copy(
                            urlList = channel.urlList.distinct(),
                            urlUserAgentMap = channel.urlUserAgentMap.filterKeys { it in channel.urlList },
                            urlRefererMap = channel.urlRefererMap.filterKeys { it in channel.urlList },
                        )
                        val newEntry = MergedEntry(first, channelAliases.toMutableSet(), groupName)
                        entries += newEntry
                        bucket += first
                    } else {
                        entry.aliases += channelAliases
                        val mergedUrls = (entry.iptv.urlList + channel.urlList).distinct()
                        val merged = entry.iptv.copy(
                            urlList = mergedUrls,
                            userAgent = entry.iptv.userAgent ?: channel.userAgent,
                            referer = entry.iptv.referer ?: channel.referer,
                            urlUserAgentMap = (entry.iptv.urlUserAgentMap + channel.urlUserAgentMap)
                                .filterKeys { it in mergedUrls },
                            urlRefererMap = (entry.iptv.urlRefererMap + channel.urlRefererMap)
                                .filterKeys { it in mergedUrls },
                        )
                        entry.iptv = merged
                        val target = groups[entry.groupName]
                        val idx = target?.indexOfFirst { existing ->
                            val existingAliases = aliases(existing)
                            existingAliases.intersect(entry.aliases).isNotEmpty()
                        } ?: -1
                        if (target != null && idx >= 0) target[idx] = merged
                    }
                }
            }
        }

        return IptvGroupList(
            groups.filterValues { it.isNotEmpty() }
                .map { (name, channels) -> IptvGroup(name, IptvList(channels)) }
        )
    }

    suspend fun getIptvGroupList(
        sourceUrl: String,
        cacheTime: Long,
        simplify: Boolean = false,
        forceRefresh: Boolean = false,
    ): IptvGroupList {
        if (LocalIptvSourceRepository.isLocalSource(sourceUrl)) {
            return parseSource(sourceUrl, fetchSource(sourceUrl), simplify)
        }

        if (!forceRefresh) {
            val cached = readCachedSource(sourceUrl)
            if (!cached.isNullOrBlank()) {
                val file = cacheFileFor(sourceUrl)
                val fresh = cacheTime > 0L && (System.currentTimeMillis() - file.lastModified()) < cacheTime
                if (fresh) {
                    return parseSource(sourceUrl, cached, simplify)
                }
            }
        }

        // 刷新失败时优先返回旧缓存，离线/弱网场景不要把首页直接打成 Error。
        val oldCache = readCachedSource(sourceUrl)
        return try {
            val sourceData = fetchSource(sourceUrl, forceRefresh)
            writeCachedSource(sourceUrl, sourceData)
            parseSource(sourceUrl, sourceData, simplify)
        } catch (error: Exception) {
            if (!oldCache.isNullOrBlank()) {
                log.w("直播源刷新失败，回退旧缓存: ${error.message}")
                parseSource(sourceUrl, oldCache, simplify)
            } else {
                throw error
            }
        }
    }

    override fun clearCache() {
        runCatching {
            AppGlobal.cacheDir.listFiles()?.forEach { file ->
                if (file.name.startsWith(SOURCE_CACHE_PREFIX) && file.name.endsWith(SOURCE_CACHE_SUFFIX)) {
                    file.delete()
                }
            }
            legacyCacheFile.delete()
            legacySourceMarker.delete()
        }.onFailure { log.w("清理直播源缓存失败: ${it.message}") }
    }
}
