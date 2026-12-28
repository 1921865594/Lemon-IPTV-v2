package top.yogiczy.mytv.ui.screens.leanback.main.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yogiczy.mytv.data.entities.Iptv
import top.yogiczy.mytv.data.entities.IptvGroupList
import top.yogiczy.mytv.data.entities.IptvGroupList.Companion.iptvIdx
import top.yogiczy.mytv.data.entities.IptvGroupList.Companion.iptvList
import top.yogiczy.mytv.data.utils.Constants
import top.yogiczy.mytv.ui.screens.leanback.video.LeanbackVideoPlayerState
import top.yogiczy.mytv.ui.screens.leanback.video.rememberLeanbackVideoPlayerState
import top.yogiczy.mytv.ui.utils.SP
import top.yogiczy.mytv.utils.Loggable
import java.util.Locale

@Stable
class LeanbackMainContentState(
    coroutineScope: CoroutineScope,
    private val videoPlayerState: LeanbackVideoPlayerState,
    iptvGroupList: IptvGroupList,
    private val allSourceChannelsHidden: Boolean = false,
    private val onChannelsUnplayable: (() -> Unit)? = null,
    private val onSourceRejected: (() -> Unit)? = null,
    private val onPlaybackSucceeded: (() -> Unit)? = null,
) : Loggable() {
    private var activeIptvGroupList by mutableStateOf(iptvGroupList)

    /** 分类/排序配置变化后更新播放序列，保证遥控器换台和列表显示使用同一顺序。 */
    fun updateIptvGroupList(value: IptvGroupList) {
        if (activeIptvGroupList == value) return
        val previousChannels = activeIptvGroupList.iptvList
        val previousIndex = previousChannels.indexOf(_currentIptv)
        activeIptvGroupList = value
        val currentIndex = activeIptvGroupList.iptvIdx(_currentIptv)
        if (currentIndex >= 0) {
            SP.iptvLastIptvIdx = currentIndex
            return
        }

        val availableChannels = activeIptvGroupList.iptvList
        if (availableChannels.isNotEmpty()) {
            // 当前频道因分类隐藏而被移出序列时，选取原顺序中它后面的第一个可见频道。
            val visibleChannelsBeforeCurrent = if (previousIndex >= 0) {
                previousChannels.take(previousIndex).count { it in availableChannels }
            } else {
                SP.iptvLastIptvIdx.coerceAtLeast(0)
            }
            val nextIndex = visibleChannelsBeforeCurrent.coerceIn(0, availableChannels.lastIndex)
            val nextChannel = availableChannels[nextIndex]
            log.i("当前频道所属分类已隐藏，自动跳过并切换到：${nextChannel.name}")
            resetFailureTracking()
            changeCurrentIptv(nextChannel)
        } else {
            // 所有分类均不可用时停止旧频道，避免继续播放已隐藏分类中的内容。
            log.w("当前没有可播放的可见频道分类，暂停播放器")
            videoPlayerState.pause()
            _currentIptv = Iptv()
            _currentIptvUrlIdx = 0
            SP.iptvLastIptvIdx = 0
            SP.iptvLastChannelKey = ""
        }
    }

    private var _currentIptv by mutableStateOf(Iptv())
    val currentIptv get() = _currentIptv

    private var _currentIptvUrlIdx by mutableIntStateOf(0)
    val currentIptvUrlIdx get() = _currentIptvUrlIdx
    
    // 本轮已失败的频道下标，避免只有一两个频道时反复空转
    private val failedChannelIndices = mutableSetOf<Int>()
    // 当前频道本轮已经尝试过的线路；从当前线路之后循环查找下一条，避免每次从第1条开始。
    private val triedUrlIndices = mutableSetOf<Int>()
    // 同一线路的 onError / onCutoff 可能连续触发，确保一次失败只推进一次线路。
    private var failureHandledForCurrentLine = false
    // 连续切频道失败次数
    private var consecutiveChannelFailures = 0
    // 已交给上层清理缓存 / 换源，避免错误回调重复触发
    private var sourceRecoveryTriggered = false
    // 重试状态描述（供UI显示）
    private var _retryStatus by mutableStateOf<String?>(null)
    val retryStatus get() = _retryStatus

    companion object {
        /** 连续失败这么多个频道后，提示直播源链接失效并切换源 */
        private const val MAX_CHANNEL_FAILURES_BEFORE_RELOAD = 3
    }

    private var _isPanelVisible by mutableStateOf(false)
    var isPanelVisible
        get() = _isPanelVisible
        set(value) {
            _isPanelVisible = value
        }

    private var _isSettingsVisible by mutableStateOf(false)
    var isSettingsVisible
        get() = _isSettingsVisible
        set(value) {
            _isSettingsVisible = value
        }

    private var _isTempPanelVisible by mutableStateOf(false)
    var isTempPanelVisible
        get() = _isTempPanelVisible
        set(value) {
            _isTempPanelVisible = value
        }

    private var _isQuickPanelVisible by mutableStateOf(false)
    var isQuickPanelVisible
        get() = _isQuickPanelVisible
        set(value) {
            _isQuickPanelVisible = value
        }

    init {
        if (activeIptvGroupList.iptvList.isEmpty()) {
            if (allSourceChannelsHidden) {
                // 原始直播源有频道，只是全部被用户隐藏；不能误判为直播源无效并自动换源。
                log.w("当前直播源的频道均已隐藏，等待用户在频道分类管理中恢复")
                videoPlayerState.pause()
                _currentIptv = Iptv()
                _currentIptvUrlIdx = 0
                SP.iptvLastIptvIdx = 0
                SP.iptvLastChannelKey = ""
            } else {
                log.w("直播源没有频道，直接切换源")
                onSourceRejected?.invoke()
            }
        } else {
            changeCurrentIptv(activeIptvGroupList.iptvList.getOrElse(SP.iptvLastIptvIdx) {
                activeIptvGroupList.firstOrNull()?.iptvList?.firstOrNull() ?: Iptv()
            })
        }

        videoPlayerState.onReady {
            coroutineScope.launch {
                val name = _currentIptv.name
                val urlIdx = _currentIptvUrlIdx
                delay(Constants.UI_TEMP_PANEL_SCREEN_SHOW_DURATION)
                if (name == _currentIptv.name && urlIdx == _currentIptvUrlIdx) {
                    _isTempPanelVisible = false
                }
            }

            // 记忆可播放的域名，并持久化该频道上一次成功播放的具体线路。
            _currentIptv.urlList.getOrNull(_currentIptvUrlIdx)?.let { successfulUrl ->
                SP.iptvPlayableHostList += getUrlHost(successfulUrl)
                SP.setIptvLastSuccessfulUrl(iptvPlaybackKey(_currentIptv), successfulUrl)
                log.i("已记住频道线路：${_currentIptv.name}（${_currentIptvUrlIdx + 1}/${_currentIptv.urlList.size}）")
            }

            // 播放成功表示当前频道可用，重置频道级失败计数。
            // 不清空 triedUrlIndices，保留本轮已经失败的线路，防止线路故障后反复循环重试。
            failureHandledForCurrentLine = false
            consecutiveChannelFailures = 0
            failedChannelIndices.clear()
            sourceRecoveryTriggered = false
            _retryStatus = null
            onPlaybackSucceeded?.invoke()
        }

        // 播放失败、加载超时、播出后中断，都按当前线路 -> 后续线路循环 -> 下一频道处理。
        videoPlayerState.onError {
            if (sourceRecoveryTriggered) return@onError
            handlePlaybackFailure()
        }

        videoPlayerState.onCutoff {
            if (sourceRecoveryTriggered) return@onCutoff
            log.w("直播中断，按播放失败处理：${_currentIptv.name}")
            handlePlaybackFailure()
        }
    }

    /**
     * 当前线路加载失败后，立即从它的下一条线路开始循环尝试。
     * 例如当前是第2条，则依次尝试第3条、第1条；全部线路都失败才切换频道。
     */
    private fun handlePlaybackFailure() {
        if (failureHandledForCurrentLine) {
            log.d("忽略当前线路重复触发的播放失败回调：${_currentIptv.name} / ${_currentIptvUrlIdx + 1}")
            return
        }
        failureHandledForCurrentLine = true

        if (_currentIptv.urlList.isNotEmpty() && _currentIptvUrlIdx in _currentIptv.urlList.indices) {
            SP.iptvPlayableHostList -= getUrlHost(_currentIptv.urlList[_currentIptvUrlIdx])
        }

        val lineNo = _currentIptvUrlIdx + 1
        val lineTotal = _currentIptv.urlList.size.coerceAtLeast(1)
        val where = failoverPlace(lineNo, lineTotal)
        val nextUrlIdx = IptvLineSelection.nextUntriedIndex(
            currentIndex = _currentIptvUrlIdx,
            urlCount = _currentIptv.urlList.size,
            triedIndices = triedUrlIndices,
        )

        if (nextUrlIdx != null) {
            log.w("线路加载失败，按循环顺序切换：${_currentIptv.name}（${lineNo}/${lineTotal} -> ${nextUrlIdx + 1}/${lineTotal}）")
            _retryStatus = "$where · 正在切换到线路 ${nextUrlIdx + 1}/$lineTotal"
            changeCurrentIptv(_currentIptv, nextUrlIdx, fromFailover = true)
            return
        }

        log.w("频道 ${_currentIptv.name} 的全部 $lineTotal 条线路均加载失败")
        _retryStatus = "$where · 全部线路失败，正在切换频道"
        failCurrentChannel()
    }

    private fun failCurrentChannel() {
        consecutiveChannelFailures++
        val currentIdx = activeIptvGroupList.iptvIdx(_currentIptv)
        if (currentIdx >= 0) failedChannelIndices.add(currentIdx)

        val next = getNextIptv()
        val nextIdx = activeIptvGroupList.iptvIdx(next)
        val noMoreChannel = nextIdx < 0 || nextIdx in failedChannelIndices
        log.w("频道 ${_currentIptv.name} 无法播放（$consecutiveChannelFailures/$MAX_CHANNEL_FAILURES_BEFORE_RELOAD）")

        if (consecutiveChannelFailures >= MAX_CHANNEL_FAILURES_BEFORE_RELOAD || noMoreChannel) {
            if (sourceRecoveryTriggered) return
            sourceRecoveryTriggered = true
            log.w("已测试 $consecutiveChannelFailures 个频道仍无法播放，判定直播源链接失效")
            _retryStatus = "第 $consecutiveChannelFailures/$MAX_CHANNEL_FAILURES_BEFORE_RELOAD 个频道失败，直播源链接失效"
            onChannelsUnplayable?.invoke()
        } else {
            val nextNo = (consecutiveChannelFailures + 1)
                .coerceAtMost(MAX_CHANNEL_FAILURES_BEFORE_RELOAD)
            log.i("自动切换到下一个频道：${next.name}")
            _retryStatus = "第 $nextNo/$MAX_CHANNEL_FAILURES_BEFORE_RELOAD 个频道 ${next.name} · 正在切换"
            changeCurrentIptv(next, urlIdx = null, fromFailover = true)
        }
    }

    /** 当前失败频道序号、频道名与线路序号。 */
    private fun failoverPlace(lineNo: Int, lineTotal: Int): String {
        val channelNo = (consecutiveChannelFailures + 1)
            .coerceIn(1, MAX_CHANNEL_FAILURES_BEFORE_RELOAD)
        val name = _currentIptv.name.ifBlank { "未命名频道" }
        return "第 $channelNo/$MAX_CHANNEL_FAILURES_BEFORE_RELOAD 个频道 $name · 线路 $lineNo/$lineTotal"
    }

    private fun getPrevIptv(): Iptv {
        val currentIndex = activeIptvGroupList.iptvIdx(_currentIptv)
        return activeIptvGroupList.iptvList.getOrElse(currentIndex - 1) {
            activeIptvGroupList.lastOrNull()?.iptvList?.lastOrNull() ?: Iptv()
        }
    }

    private fun getNextIptv(): Iptv {
        val currentIndex = activeIptvGroupList.iptvIdx(_currentIptv)
        return activeIptvGroupList.iptvList.getOrElse(currentIndex + 1) {
            activeIptvGroupList.firstOrNull()?.iptvList?.firstOrNull() ?: Iptv()
        }
    }

    fun changeCurrentIptv(iptv: Iptv, urlIdx: Int? = null, fromFailover: Boolean = false) {
        _isPanelVisible = false
        // 手动切换时清除旧提示；自动切线路时保留“正在切换”状态。
        if (!fromFailover) _retryStatus = null

        if (iptv == _currentIptv && urlIdx == null) return

        // 用户手动换台时重新计数；自动换线路/换台不打断本轮失败统计
        if (!fromFailover && iptv != _currentIptv) {
            consecutiveChannelFailures = 0
            failedChannelIndices.clear()
            sourceRecoveryTriggered = false
        }
        if (iptv != _currentIptv || !fromFailover) {
            triedUrlIndices.clear()
        }

        if (iptv == _currentIptv && urlIdx != _currentIptvUrlIdx &&
            _currentIptv.urlList.isNotEmpty() && _currentIptvUrlIdx in _currentIptv.urlList.indices
        ) {
            SP.iptvPlayableHostList -= getUrlHost(_currentIptv.urlList[_currentIptvUrlIdx])
        }

        _isTempPanelVisible = true

        _currentIptv = iptv
        SP.iptvLastIptvIdx = activeIptvGroupList.iptvIdx(_currentIptv)
        SP.iptvLastChannelKey = iptvPlaybackKey(_currentIptv)

        if (iptv.urlList.isEmpty()) {
            log.w("频道 ${iptv.name} 的 URL 列表为空，切换下一个频道")
            failCurrentChannel()
            return
        }

        _currentIptvUrlIdx = if (urlIdx == null) {
            // 优先使用该频道上一次成功播放的完整URL；若源更新导致URL有变化，
            // 再尝试匹配上次URL的host，最后才回退到全局已验证host或第1条线路。
            val rememberedUrl = SP.getIptvLastSuccessfulUrl(iptvPlaybackKey(_currentIptv))
            val exactRememberedIdx = IptvLineSelection.findRememberedIndex(
                urls = _currentIptv.urlList,
                rememberedUrl = rememberedUrl,
            )
            val rememberedHostIdx = rememberedUrl?.let(::getUrlHost)?.let { rememberedHost ->
                _currentIptv.urlList.indexOfFirst { getUrlHost(it) == rememberedHost }
                    .takeIf { it >= 0 }
            }
            val playableHostIdx = _currentIptv.urlList.indexOfFirst {
                SP.iptvPlayableHostList.contains(getUrlHost(it))
            }.takeIf { it >= 0 }

            exactRememberedIdx ?: rememberedHostIdx ?: playableHostIdx ?: 0
        } else {
            (urlIdx + _currentIptv.urlList.size) % _currentIptv.urlList.size
        }
        triedUrlIndices += _currentIptvUrlIdx
        failureHandledForCurrentLine = false

        val url = iptv.urlList[_currentIptvUrlIdx]
        log.d("播放${iptv.name}（${_currentIptvUrlIdx + 1}/${_currentIptv.urlList.size}）: $url")
        
        // 传入频道的 User-Agent 和 Referer
        videoPlayerState.prepare(
            url = url,
            userAgent = iptv.userAgent,
            referer = iptv.referer
        )
    }

    fun changeCurrentIptvToPrev() {
        changeCurrentIptv(getPrevIptv())
    }

    fun changeCurrentIptvToNext() {
        changeCurrentIptv(getNextIptv())
    }
    
    /**
     * 重置失败记录（手动切换源后调用）
     */
    fun resetFailureTracking() {
        failedChannelIndices.clear()
        triedUrlIndices.clear()
        consecutiveChannelFailures = 0
        sourceRecoveryTriggered = false
        _retryStatus = null
        log.i("已重置失败跟踪记录")
    }
}

@Composable
fun rememberLeanbackMainContentState(
    coroutineScope: CoroutineScope = rememberCoroutineScope(),
    videoPlayerState: LeanbackVideoPlayerState = rememberLeanbackVideoPlayerState(),
    iptvGroupList: IptvGroupList = IptvGroupList(),
    allSourceChannelsHidden: Boolean = false,
    onChannelsUnplayable: (() -> Unit)? = null,
    onSourceRejected: (() -> Unit)? = null,
    onPlaybackSucceeded: (() -> Unit)? = null,
) = remember {
    LeanbackMainContentState(
        coroutineScope = coroutineScope,
        videoPlayerState = videoPlayerState,
        iptvGroupList = iptvGroupList,
        allSourceChannelsHidden = allSourceChannelsHidden,
        onChannelsUnplayable = onChannelsUnplayable,
        onSourceRejected = onSourceRejected,
        onPlaybackSucceeded = onPlaybackSucceeded,
    )
}

private fun iptvPlaybackKey(iptv: Iptv): String {
    val channelName = iptv.channelName.trim().lowercase(Locale.ROOT)
    val displayName = iptv.name.trim().lowercase(Locale.ROOT)
    return if (channelName.isNotBlank()) "channel:$channelName|name:$displayName" else "name:$displayName"
}

private fun getUrlHost(url: String): String {
    return url.split("://").getOrElse(1) { "" }.split("/").firstOrNull() ?: url
}