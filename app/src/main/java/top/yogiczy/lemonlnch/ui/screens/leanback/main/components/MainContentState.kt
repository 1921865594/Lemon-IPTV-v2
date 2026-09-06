package top.yogiczy.lemonlnch.ui.screens.leanback.main.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yogiczy.lemonlnch.data.entities.Iptv
import top.yogiczy.lemonlnch.data.entities.IptvGroupList
import top.yogiczy.lemonlnch.data.entities.IptvGroupList.Companion.iptvIdx
import top.yogiczy.lemonlnch.data.entities.IptvGroupList.Companion.iptvList
import top.yogiczy.lemonlnch.data.utils.Constants
import top.yogiczy.lemonlnch.ui.screens.leanback.toast.LeanbackToastState
import top.yogiczy.lemonlnch.ui.screens.leanback.video.LeanbackVideoPlayerState
import top.yogiczy.lemonlnch.ui.screens.leanback.video.rememberLeanbackVideoPlayerState
import top.yogiczy.lemonlnch.ui.utils.SP
import top.yogiczy.lemonlnch.utils.Loggable

@Stable
class LeanbackMainContentState(
    private val coroutineScope: CoroutineScope,
    private val videoPlayerState: LeanbackVideoPlayerState,
    initialIptvGroupList: IptvGroupList,
    private val onSourceSwitchRequired: ((currentSourceUrl: String) -> Unit)? = null,
    private val onSameNameSourceRequired: ((channel: Iptv) -> Unit)? = null,
) : Loggable() {
    private var iptvGroupList by mutableStateOf(initialIptvGroupList)
    private var streamSourceMap by mutableStateOf<Map<String, String>>(emptyMap())
    private var _manualErrorMessage by mutableStateOf<String?>(null)
    val manualErrorMessage get() = _manualErrorMessage

    private var _currentIptv by mutableStateOf(Iptv())
    val currentIptv get() = _currentIptv

    private var _currentIptvUrlIdx by mutableIntStateOf(0)
    val currentIptvUrlIdx get() = _currentIptvUrlIdx

    private var _currentIptvSourceUrl by mutableStateOf(SP.iptvSourceUrl)
    val currentIptvSourceUrl get() = _currentIptvSourceUrl

    private val failedChannels = mutableSetOf<String>()
    private val triedSameNameCandidates = mutableSetOf<String>()
    private var retryCount = 0
    private var retryJob: Job? = null
    private var tempPanelHideJob: Job? = null
    private var consecutiveChannelFailures = 0
    private var sourceSwitchInProgress = false
    private val externalSameNameCandidates = mutableListOf<Iptv>()
    private val externalSameNameCandidateSources = mutableMapOf<String, String>()
    private var sourceSessionId = 0L

    // 记录每个地址的实际播放质量：成功首帧耗时、连续失败次数和最近成功时间。
    private data class StreamQuality(
        var successCount: Int = 0,
        var failureCount: Int = 0,
        var lastReadyLatencyMs: Long = Long.MAX_VALUE,
        var lastReadyAtMs: Long = 0L,
    )

    private val streamQuality = mutableMapOf<String, StreamQuality>()
    private val prepareStartedAt = mutableMapOf<String, Long>()

    private var _retryStatus by mutableStateOf<String?>(null)
    val retryStatus get() = _retryStatus

    companion object {
        private val CHANNEL_NORMALIZE_REGEX = Regex("\\s+")
        // 坏源只允许一次极短重试，避免一个地址卡住几十秒。
        private const val MAX_RETRY_COUNT = 1
        private const val RETRY_INTERVAL_MS = 500L
        private const val MAX_CHANNEL_FAILURES_BEFORE_SOURCE_SWITCH = 5
    }

    private var _isPanelVisible by mutableStateOf(false)
    var isPanelVisible
        get() = _isPanelVisible
        set(value) { _isPanelVisible = value }

    private var _isSettingsVisible by mutableStateOf(false)
    var isSettingsVisible
        get() = _isSettingsVisible
        set(value) { _isSettingsVisible = value }

    private var _isTempPanelVisible by mutableStateOf(false)
    var isTempPanelVisible
        get() = _isTempPanelVisible
        set(value) { _isTempPanelVisible = value }

    private var _isQuickPanelVisible by mutableStateOf(false)
    var isQuickPanelVisible
        get() = _isQuickPanelVisible
        set(value) { _isQuickPanelVisible = value }

    init {
        bindPlayerCallbacks()
        val initial = iptvGroupList.iptvList.getOrNull(SP.iptvLastIptvIdx)
            ?: iptvGroupList.iptvList.firstOrNull()
            ?: Iptv()

        // 数据进入 Ready 后立即启动首播；播放器本身在后台线程连接网络，避免人为延迟首帧。
        if (iptvGroupList.iptvList.isNotEmpty() && _currentIptv.urlList.isEmpty()) {
            changeCurrentIptv(initial)
        }
    }

    /** 当主 ViewModel 从缓存切换到后台刷新的新直播源时更新数据，但不重复绑定播放器回调。 */
    fun updateStreamSourceMap(newMap: Map<String, String>) {
        if (newMap != streamSourceMap) {
            streamSourceMap = newMap
            val currentUrl = _currentIptv.urlList.getOrNull(_currentIptvUrlIdx)
            if (!currentUrl.isNullOrBlank()) {
                _currentIptvSourceUrl = newMap[currentUrl] ?: _currentIptvSourceUrl
            }
        }
    }

    fun updateIptvGroupList(newList: IptvGroupList) {
        if (newList === iptvGroupList) return
        val oldName = normalizeChannelName(_currentIptv.name)
        val currentUrl = _currentIptv.urlList.getOrNull(_currentIptvUrlIdx)
        sourceSessionId++
        iptvGroupList = newList

        // 刷新直播源后，如果当前频道/当前 URL 仍存在，不重新 prepare。
        // 这样可以避免后台刷新与播放器抢资源，也不会因为同一个 URL 被重复 prepare 导致黑屏/卡顿。
        val retained = currentUrl?.let { url ->
            iptvGroupList.iptvList.firstOrNull { url in it.urlList }
        } ?: iptvGroupList.iptvList.firstOrNull { normalizeChannelName(it.name) == oldName }

        triedSameNameCandidates.clear()
        externalSameNameCandidates.clear()
        externalSameNameCandidateSources.clear()
        failedChannels.clear()
        sourceSwitchInProgress = false
        retryCount = 0
        consecutiveChannelFailures = 0

        if (retained != null && currentUrl != null && currentUrl in retained.urlList) {
            _currentIptv = retained
            _currentIptvUrlIdx = retained.urlList.indexOf(currentUrl).coerceAtLeast(0)
            _currentIptvSourceUrl = streamSourceMap[currentUrl] ?: _currentIptvSourceUrl
            return
        }

        val next = retained ?: iptvGroupList.iptvList.getOrNull(SP.iptvLastIptvIdx)
            ?: iptvGroupList.iptvList.firstOrNull()
            ?: Iptv()
        changeCurrentIptv(next)
    }

    private fun bindPlayerCallbacks() {
        videoPlayerState.onReady {
            val url = _currentIptv.urlList.getOrNull(_currentIptvUrlIdx)
            if (url != null) {
                SP.iptvPlayableHostList += getUrlHost(url)
                val quality = streamQuality.getOrPut(url) { StreamQuality() }
                quality.successCount++
                quality.failureCount = 0
                prepareStartedAt.remove(url)?.let { startedAt ->
                    val latency = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
                    // 使用指数移动平均，避免偶发慢启动污染排序。
                    quality.lastReadyLatencyMs = if (quality.lastReadyLatencyMs == Long.MAX_VALUE) {
                        latency
                    } else {
                        (quality.lastReadyLatencyMs * 3L + latency) / 4L
                    }
                }
                quality.lastReadyAtMs = System.currentTimeMillis()
            }

            retryCount = 0
            retryJob?.cancel()
            retryJob = null
            consecutiveChannelFailures = 0
            _retryStatus = null
            _manualErrorMessage = null
            val readyUrl = _currentIptv.urlList.getOrNull(_currentIptvUrlIdx)
            if (!readyUrl.isNullOrBlank()) {
                _currentIptvSourceUrl = streamSourceMap[readyUrl] ?: _currentIptvSourceUrl
            }
        }

        videoPlayerState.onError {
            retryJob?.cancel()
            val failedIptv = _currentIptv
            val failedUrlIdx = _currentIptvUrlIdx
            val failedUrl = failedIptv.urlList.getOrNull(failedUrlIdx)

            if (failedUrl != null) {
                SP.iptvPlayableHostList -= getUrlHost(failedUrl)
                val quality = streamQuality.getOrPut(failedUrl) { StreamQuality() }
                quality.failureCount = (quality.failureCount + 1).coerceAtMost(20)
                prepareStartedAt.remove(failedUrl)
            }
            if (failedIptv.urlList.isEmpty()) return@onError

            // 首帧超时意味着当前地址已经占用了用户的等待窗口：不再重复撞同一个坏地址，直接尝试下一路。
            val loadTimedOut = videoPlayerState.error?.contains("LOAD_TIMEOUT") == true
            if (!loadTimedOut && retryCount < MAX_RETRY_COUNT) {
                retryCount++
                val retryIptv = failedIptv
                val retryIndex = failedUrlIdx
                retryJob = coroutineScope.launch {
                    _retryStatus = "当前地址连接失败，正在快速重试..."
                    delay(RETRY_INTERVAL_MS)
                    if (_currentIptv == retryIptv && _currentIptvUrlIdx == retryIndex) {
                        val retryUrl = retryIptv.urlList[retryIndex]
                        videoPlayerState.prepare(
                            retryUrl,
                            retryIptv.urlUserAgentMap[retryUrl] ?: retryIptv.userAgent,
                            retryIptv.urlRefererMap[retryUrl] ?: retryIptv.referer,
                        )
                    }
                }
                return@onError
            }

            retryCount = 0

            // 第二层：当前频道其它地址。
            val nextUrlIdx = nextUntriedUrlIndex(failedIptv, failedUrlIdx)
            if (nextUrlIdx != null) {
                _retryStatus = "当前地址无画面，正在切换本频道备用源..."
                triedSameNameCandidates.add(candidateKey(failedIptv, failedUrlIdx))
                changeCurrentIptv(failedIptv, nextUrlIdx, preserveAttemptHistory = true)
                return@onError
            }

            // 第三层：同名频道（来自同一直播源中的其它分组/重复条目）。
            val sameNameCandidate = findSameNameAlternative(failedIptv)
            if (sameNameCandidate == null) {
                // 当前源没有同名候选：先异步查其它已配置源；查找期间不能立即跳到下一个频道。
                onSameNameSourceRequired?.invoke(failedIptv)
                return@onError
            }
            if (sameNameCandidate != null) {
                val (candidate, index) = sameNameCandidate
                triedSameNameCandidates.add(candidateKey(candidate, index))
                _retryStatus = "${failedIptv.name} 无画面，正在切换同名备用频道..."
                log.w("同名频道自动切换: ${failedIptv.name} -> ${candidate.name}")
                changeCurrentIptv(candidate, index, preserveAttemptHistory = true)
                return@onError
            }

            // 第四层：当前频道的所有同名播放地址都失败，切换到下一个唯一频道，并显示错误提示。
            failedChannels.add(normalizeChannelName(failedIptv.name))
            consecutiveChannelFailures++
            _retryStatus = null
            if (consecutiveChannelFailures >= MAX_CHANNEL_FAILURES_BEFORE_SOURCE_SWITCH) {
                if (!sourceSwitchInProgress) {
                    sourceSwitchInProgress = true
                    log.w("连续频道失败 $consecutiveChannelFailures 个，触发直播源切换")
                    onSourceSwitchRequired?.invoke(SP.iptvSourceUrl)
                }
                consecutiveChannelFailures = 0
            } else {
                advanceToNextAfterFailure()
            }
        }

        videoPlayerState.onCutoff {
            // 流被服务器中断时，优先重用当前 URL，避免不必要地切频道。
            retryCount = 0
            _retryStatus = "直播流中断，正在重连..."
            val current = _currentIptv
            val index = _currentIptvUrlIdx
            coroutineScope.launch {
                delay(250)
                if (_currentIptv == current && _currentIptvUrlIdx == index) {
                    val retryUrl = current.urlList.getOrNull(index).orEmpty()
                    videoPlayerState.prepare(
                        retryUrl,
                        current.urlUserAgentMap[retryUrl] ?: current.userAgent,
                        current.urlRefererMap[retryUrl] ?: current.referer,
                    )
                }
            }
        }
    }

    private fun nextUntriedUrlIndex(iptv: Iptv, currentIndex: Int): Int? {
        return iptv.urlList.indices
            .filter { it != currentIndex && candidateKey(iptv, it) !in triedSameNameCandidates }
            .minWithOrNull(compareBy<Int> { streamScore(iptv.urlList[it]) }.thenBy {
                circularDistance(currentIndex, it, iptv.urlList.size)
            })
    }

    private fun circularDistance(from: Int, to: Int, size: Int): Int {
        if (size <= 0) return Int.MAX_VALUE
        return (to - from + size) % size
    }

    /** 在当前直播源以及已经从其它直播源发现的候选中寻找同名频道。 */
    private fun findSameNameAlternative(current: Iptv): Pair<Iptv, Int>? {
        val aliases = normalizedChannelAliases(current)
        if (aliases.isEmpty()) return null

        val candidates = buildList {
            addAll(iptvGroupList.iptvList)
            addAll(externalSameNameCandidates)
        }
        for (candidate in candidates) {
            if (candidate === current) continue
            if (normalizedChannelAliases(candidate).intersect(aliases).isEmpty()) continue
            for (index in candidate.urlList.indices) {
                if (candidateKey(candidate, index) !in triedSameNameCandidates) {
                    return candidate to index
                }
            }
        }
        return null
    }

    fun addExternalSameNameCandidate(candidate: Iptv, sourceUrl: String = SP.iptvSourceUrl) {
        val aliases = normalizedChannelAliases(_currentIptv)
        if (aliases.isEmpty()) return
        if (normalizedChannelAliases(candidate).intersect(aliases).isEmpty()) return
        if (candidate.urlList.isEmpty()) return
        if (externalSameNameCandidates.none { it.urlList == candidate.urlList && normalizedChannelAliases(it) == normalizedChannelAliases(candidate) }) {
            externalSameNameCandidates.add(candidate)
            externalSameNameCandidateSources[candidateIdentity(candidate)] = sourceUrl
        }
    }

    private fun candidateIdentity(iptv: Iptv): String =
        normalizedChannelAliases(iptv).sorted().joinToString("/") + "|" + iptv.urlList.joinToString("|@|")

    private fun candidateKey(iptv: Iptv, index: Int): String =
        normalizedChannelAliases(iptv).sorted().joinToString("/") + "|" + iptv.urlList.getOrNull(index).orEmpty()

    private fun normalizedChannelAliases(iptv: Iptv): Set<String> =
        setOf(iptv.name, iptv.channelName)
            .mapNotNull { normalizeChannelName(it).takeIf(String::isNotBlank) }
            .toSet()

    private fun normalizeChannelName(value: String): String =
        value.trim()
            .lowercase()
            .replace(CHANNEL_NORMALIZE_REGEX, "")
            .replace("-", "")
            .replace("_", "")
            .replace("频道", "")

    private fun streamScore(url: String): Long {
        val quality = streamQuality[url]
        val knownPlayablePenalty = if (SP.iptvPlayableHostList.contains(getUrlHost(url))) 0L else 2_000L
        val failurePenalty = (quality?.failureCount ?: 0).toLong() * 30_000L
        val latencyPenalty = when (val latency = quality?.lastReadyLatencyMs ?: Long.MAX_VALUE) {
            Long.MAX_VALUE -> 10_000L
            else -> latency.coerceAtMost(10_000L)
        }
        // 已验证可播放优先，其次是历史首帧更快的地址，再考虑失败次数。
        return knownPlayablePenalty + latencyPenalty + failurePenalty
    }

    private fun bestUrlIndex(iptv: Iptv): Int {
        return iptv.urlList.indices.minWithOrNull(
            compareBy<Int> { streamScore(iptv.urlList[it]) }
                .thenBy { it }
        ) ?: 0
    }

    private fun getPrevIptv(): Iptv {
        val currentIndex = iptvGroupList.iptvIdx(_currentIptv)
        return iptvGroupList.iptvList.getOrElse(currentIndex - 1) {
            iptvGroupList.iptvList.lastOrNull() ?: Iptv()
        }
    }

    private fun getNextIptv(): Iptv {
        val currentIndex = iptvGroupList.iptvIdx(_currentIptv)
        return iptvGroupList.iptvList.getOrElse(currentIndex + 1) {
            iptvGroupList.iptvList.firstOrNull() ?: Iptv()
        }
    }

    fun changeCurrentIptv(iptv: Iptv, urlIdx: Int? = null, preserveAttemptHistory: Boolean = false) {
        _isPanelVisible = false
        if (iptv.urlList.isEmpty()) {
            retryJob?.cancel()
            retryJob = null
            retryCount = 0
            _retryStatus = "该频道没有可用播放地址"
            _currentIptv = iptv
            _currentIptvUrlIdx = 0
            return
        }
        retryJob?.cancel()
        retryJob = null
        retryCount = 0
        _retryStatus = null
        if (!preserveAttemptHistory) {
            triedSameNameCandidates.clear()
            externalSameNameCandidates.clear()
            externalSameNameCandidateSources.clear()
        }

        if (iptv == _currentIptv && urlIdx == null) return

        val oldUrl = _currentIptv.urlList.getOrNull(_currentIptvUrlIdx)
        if (oldUrl != null && iptv != _currentIptv) {
            // 不删除可播放 host；它仍可能属于其它频道的可用地址。
        }

        _isTempPanelVisible = true
        tempPanelHideJob?.cancel()
        tempPanelHideJob = coroutineScope.launch {
            delay(2000L)
            _isTempPanelVisible = false
        }
        _currentIptv = iptv

        _currentIptvUrlIdx = if (urlIdx == null) {
            bestUrlIndex(iptv)
        } else {
            ((urlIdx % iptv.urlList.size) + iptv.urlList.size) % iptv.urlList.size
        }

        val url = iptv.urlList[_currentIptvUrlIdx]
        prepareStartedAt[url] = System.currentTimeMillis()
        _currentIptvSourceUrl = externalSameNameCandidateSources[candidateIdentity(iptv)]
            ?: streamSourceMap[url]
            ?: SP.iptvSourceUrl
        SP.iptvLastIptvIdx = iptvGroupList.iptvIdx(iptv).coerceAtLeast(0)
        triedSameNameCandidates.add(candidateKey(iptv, _currentIptvUrlIdx))
        // 多源合并后，每个 URL 可能来自不同直播源，必须使用 URL 自己的 UA/Referer。
        val selectedUserAgent = iptv.urlUserAgentMap[url] ?: iptv.userAgent
        val selectedReferer = iptv.urlRefererMap[url] ?: iptv.referer
        videoPlayerState.prepare(url, selectedUserAgent, selectedReferer)
    }

    fun changeCurrentIptvToPrev() = changeCurrentIptv(getPrevIptv())

    fun changeCurrentIptvToNext() = changeCurrentIptv(getNextIptv())

    /** 所有同名地址均失败：切换到下一个唯一频道，并显示错误提示。 */
    fun advanceToNextAfterFailure() {
        _manualErrorMessage = null
        retryJob?.cancel()
        retryJob = null
        retryCount = 0
        _retryStatus = null
        val next = getNextIptv()
        if (next.urlList.isNotEmpty() && next != _currentIptv) {
            changeCurrentIptv(next)
        }
        _manualErrorMessage = "视频源出错，请切换频道源或更新直播源"
    }

    /** 错误提示按返回：关闭提示并直接切换到下一个唯一频道。 */
    fun dismissErrorAndNext() {
        _manualErrorMessage = null
        retryJob?.cancel()
        retryJob = null
        retryCount = 0
        _retryStatus = null
        changeCurrentIptvToNext()
    }

    fun resetFailureTracking() {
        failedChannels.clear()
        triedSameNameCandidates.clear()
        externalSameNameCandidates.clear()
        externalSameNameCandidateSources.clear()
        sourceSwitchInProgress = false
        retryCount = 0
        consecutiveChannelFailures = 0
        retryJob?.cancel()
        retryJob = null
        _retryStatus = null
    }
}

@Composable
fun rememberLeanbackMainContentState(
    coroutineScope: CoroutineScope = rememberCoroutineScope(),
    videoPlayerState: LeanbackVideoPlayerState = rememberLeanbackVideoPlayerState(),
    iptvGroupList: IptvGroupList = IptvGroupList(),
    onSourceSwitchRequired: ((currentSourceUrl: String) -> Unit)? = null,
    onSameNameSourceRequired: ((channel: Iptv) -> Unit)? = null,
) = remember {
    LeanbackMainContentState(
        coroutineScope = coroutineScope,
        videoPlayerState = videoPlayerState,
        initialIptvGroupList = iptvGroupList,
        onSourceSwitchRequired = onSourceSwitchRequired,
        onSameNameSourceRequired = onSameNameSourceRequired,
    )
}

private fun getUrlHost(url: String): String {
    return url.substringAfter("://", "").substringBefore('/').substringBefore('?').trim()
}
