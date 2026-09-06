package top.yogiczy.lemonlnch.ui.screens.leanback.main.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import top.yogiczy.lemonlnch.AppGlobal
import top.yogiczy.lemonlnch.data.entities.EpgList
import top.yogiczy.lemonlnch.data.entities.EpgList.Companion.currentProgrammes
import top.yogiczy.lemonlnch.data.entities.Iptv
import top.yogiczy.lemonlnch.data.entities.IptvGroup
import top.yogiczy.lemonlnch.data.entities.IptvGroupList
import top.yogiczy.lemonlnch.data.entities.IptvList
import top.yogiczy.lemonlnch.data.repositories.iptv.IptvRepository
import top.yogiczy.lemonlnch.data.utils.Constants
import top.yogiczy.lemonlnch.data.entities.IptvGroupList.Companion.iptvIdx
import top.yogiczy.lemonlnch.data.entities.IptvGroupList.Companion.iptvList
import top.yogiczy.lemonlnch.ui.screens.leanback.main.LeanbackMainViewModel
import top.yogiczy.lemonlnch.ui.screens.leanback.classicpanel.LeanbackClassicPanelScreen
import top.yogiczy.lemonlnch.ui.screens.leanback.components.LeanbackVisible
import top.yogiczy.lemonlnch.ui.screens.leanback.monitor.LeanbackMonitorScreen
import top.yogiczy.lemonlnch.ui.screens.leanback.panel.LeanbackPanelChannelNoSelectScreen
import top.yogiczy.lemonlnch.ui.screens.leanback.panel.LeanbackPanelDateTimeScreen
import top.yogiczy.lemonlnch.ui.screens.leanback.panel.LeanbackPanelScreen
import top.yogiczy.lemonlnch.ui.screens.leanback.panel.LeanbackPanelTempScreen
import top.yogiczy.lemonlnch.ui.screens.leanback.panel.rememberLeanbackPanelChannelNoSelectState
import top.yogiczy.lemonlnch.ui.screens.leanback.quickpanel.LeanbackQuickPanelScreen
import top.yogiczy.lemonlnch.ui.screens.leanback.settings.LeanbackSettingsScreen
import top.yogiczy.lemonlnch.ui.screens.leanback.settings.LeanbackSettingsViewModel
import top.yogiczy.lemonlnch.ui.screens.leanback.toast.LeanbackToastState
import top.yogiczy.lemonlnch.ui.screens.leanback.update.LeanBackUpdateViewModel
import top.yogiczy.lemonlnch.ui.screens.leanback.update.LeanbackUpdateScreen
import top.yogiczy.lemonlnch.ui.screens.leanback.video.LeanbackVideoScreen
import top.yogiczy.lemonlnch.ui.screens.leanback.video.rememberLeanbackVideoPlayerState
import top.yogiczy.lemonlnch.ui.utils.SP
import top.yogiczy.lemonlnch.ui.utils.handleLeanbackDragGestures
import top.yogiczy.lemonlnch.ui.utils.handleLeanbackKeyEvents

@Composable
fun LeanbackMainContent(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
    iptvGroupList: IptvGroupList = IptvGroupList(),
    epgList: EpgList = EpgList(),
    settingsViewModel: LeanbackSettingsViewModel = viewModel(),
    updateViewModel: LeanBackUpdateViewModel = viewModel(),  // 新增：更新ViewModel
    mainViewModel: LeanbackMainViewModel? = null,
) {
    val configuration = LocalConfiguration.current
    val coroutineScope = rememberCoroutineScope()
    var allSourceIptvGroupList by remember { mutableStateOf(iptvGroupList) }
    var streamSourceMap by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    val videoPlayerState = rememberLeanbackVideoPlayerState(
        defaultAspectRatioProvider = {
            when (settingsViewModel.videoPlayerAspectRatio) {
                SP.VideoPlayerAspectRatio.ORIGINAL -> null
                SP.VideoPlayerAspectRatio.SIXTEEN_NINE -> 16f / 9f
                SP.VideoPlayerAspectRatio.FOUR_THREE -> 4f / 3f
                SP.VideoPlayerAspectRatio.AUTO -> {
                    configuration.screenHeightDp.toFloat() / configuration.screenWidthDp.toFloat()
                }
            }
        }
    )
    
    // 智能源切换管理器
    val sourceFailureTracker = remember { mutableSetOf<String>() }
    
    // 源切换回调（延迟初始化，避免循环依赖）
    var onSourceSwitchRequiredCallback: ((String) -> Unit)? = null
    var onSameNameSourceRequiredCallback: ((Iptv) -> Unit)? = null
    
    val mainContentState = rememberLeanbackMainContentState(
        videoPlayerState = videoPlayerState,
        iptvGroupList = allSourceIptvGroupList,
        onSourceSwitchRequired = { currentSourceUrl ->
            // 多源合并关闭时禁止跨直播源自动切换。
            if (settingsViewModel.iptvMultiSourceMergeEnable) {
                onSourceSwitchRequiredCallback?.invoke(currentSourceUrl)
            }
        },
        onSameNameSourceRequired = { channelName ->
            // 多源合并关闭时禁止搜索其它直播源的同名频道。
            if (settingsViewModel.iptvMultiSourceMergeEnable) {
                onSameNameSourceRequiredCallback?.invoke(channelName)
            }
        },
    )

    // 多源合并是显式开关：关闭时只使用当前源；开启时先立即显示当前源，随后后台并发补齐其它源。
    LaunchedEffect(
        iptvGroupList,
        SP.iptvSourceUrl,
        SP.iptvSourceUrlHistoryList,
        settingsViewModel.iptvMultiSourceMergeEnable,
    ) {
        val currentSource = SP.iptvSourceUrl
        val repository = IptvRepository()

        allSourceIptvGroupList = iptvGroupList
        val currentSourceMap = withContext(Dispatchers.Default) {
            buildMap {
                iptvGroupList.iptvList.forEach { channel ->
                    channel.urlList.forEach { url -> put(url, currentSource) }
                }
            }
        }
        streamSourceMap = currentSourceMap
        mainContentState.updateStreamSourceMap(currentSourceMap)
        mainContentState.updateIptvGroupList(iptvGroupList)

        if (!settingsViewModel.iptvMultiSourceMergeEnable) return@LaunchedEffect

        val sourceList = (listOf(currentSource) + SP.getIptvSourceList())
            .filter { it.isNotBlank() }
            .distinct()

        mainViewModel?.updateStartupSourceStatus(
            "正在加载中，请稍等…"
        )

        // 先恢复所有已经存在的缓存，不等待任何远程请求。
        val loadedSources = LinkedHashMap<String, IptvGroupList>()
        loadedSources[currentSource] = iptvGroupList
        withContext(Dispatchers.IO) {
            sourceList.filter { it != currentSource }.forEach { source ->
                repository.getCachedIptvGroupList(source, simplify = SP.iptvSourceSimplify)
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { loadedSources[source] = it }
            }
        }

        mainViewModel?.updateStartupSourceStatus(
            "正在加载直播源…（${loadedSources.size}/${sourceList.size}）"
        )

        fun applyMergedSnapshot(snapshot: Map<String, IptvGroupList>) {
            if (!settingsViewModel.iptvMultiSourceMergeEnable) return
            val groups = snapshot.entries.map { it.key to it.value }
            val merged = repository.mergeGroupLists(groups)
            if (merged.isEmpty()) return

            val sourceMap = LinkedHashMap<String, String>()
            groups.forEach { (source, list) ->
                list.forEach { group ->
                    group.iptvList.forEach { channel ->
                        channel.urlList.forEach { url -> sourceMap.putIfAbsent(url, source) }
                    }
                }
            }

            allSourceIptvGroupList = merged
            streamSourceMap = if (sourceMap.isEmpty()) currentSourceMap else sourceMap
            mainContentState.updateStreamSourceMap(streamSourceMap)
            mainContentState.updateIptvGroupList(merged)
        }

        // 缓存源立即可用，先把重复频道合并出来，用户不用等网络。
        applyMergedSnapshot(loadedSources)

        // 没有缓存的源再后台补齐；单个源失败不影响其它源。
        val backgroundSources = sourceList.filter { it != currentSource && it !in loadedSources }
        val completedSources = AtomicInteger(loadedSources.size)
        if (backgroundSources.isEmpty()) {
            mainViewModel?.updateStartupSourceStatus("多源直播源已加载完成，欢迎观看")
        }
        backgroundSources.forEach { source ->
            launch(Dispatchers.IO) {
                try {
                    val list = repository.getIptvGroupList(
                        sourceUrl = source,
                        cacheTime = SP.iptvSourceCacheTime,
                        simplify = SP.iptvSourceSimplify,
                        forceRefresh = false,
                    )
                    if (list.isEmpty()) {
                        val completed = completedSources.incrementAndGet()
                        withContext(Dispatchers.Main.immediate) {
                            if (completed >= sourceList.size) {
                                mainViewModel?.updateStartupSourceStatus("多源直播源已加载完成，欢迎观看")
                            } else {
                                mainViewModel?.updateStartupSourceStatus(
                                    "正在加载直播源…（$completed/${sourceList.size}）"
                                )
                            }
                        }
                        return@launch
                    }
                    val snapshot = synchronized(loadedSources) {
                        loadedSources[source] = list
                        LinkedHashMap(loadedSources)
                    }
                    withContext(Dispatchers.Main.immediate) {
                        applyMergedSnapshot(snapshot)
                        val completed = completedSources.incrementAndGet()
                        if (completed >= sourceList.size) {
                            mainViewModel?.updateStartupSourceStatus("多源直播源已加载完成，欢迎观看")
                        } else {
                            mainViewModel?.updateStartupSourceStatus(
                                "正在加载直播源…（$completed/${sourceList.size}）"
                            )
                        }
                    }
                } catch (error: Exception) {
                    val completed = completedSources.incrementAndGet()
                    withContext(Dispatchers.Main.immediate) {
                        android.util.Log.w(
                            "MainContent",
                            "后台补齐直播源失败: $source / ${error.message}"
                        )
                        if (completed >= sourceList.size) {
                            mainViewModel?.updateStartupSourceStatus("多源直播源已加载完成，欢迎观看")
                        } else {
                            mainViewModel?.updateStartupSourceStatus(
                                "正在加载直播源…（$completed/${sourceList.size}）"
                            )
                        }
                    }
                }
            }
        }
    }

    // 当前源没有同名候选时，优先查看其它本地/缓存源，再以短超时读取其它已配置源。
    onSameNameSourceRequiredCallback = { failedChannel ->
        coroutineScope.launch {
            val targetAliases = setOf(failedChannel.name, failedChannel.channelName)
                .map { it.trim().lowercase().replace(Regex("\\s+"), "").replace("-", "").replace("_", "").replace("频道", "") }
                .filter { it.isNotBlank() }
                .toSet()
            val currentSource = SP.iptvSourceUrl
            val candidates = SP.getIptvSourceList()
                .filter { it != currentSource && !sourceFailureTracker.contains(it) }
                .take(4)
            val repo = IptvRepository()
            var found: Iptv? = null
            var foundSource: String? = null

            for (source in candidates) {
                val list = withTimeoutOrNull(1200L) {
                    repo.getCachedIptvGroupList(source, simplify = false)
                } ?: continue

                found = list
                    .asSequence()
                    .flatMap { group -> group.iptvList.asSequence() }
                    .firstOrNull { item: Iptv ->
                        val aliases = setOf(item.name, item.channelName)
                            .map { name -> name.trim().lowercase().replace(Regex("\\s+"), "").replace("-", "").replace("_", "").replace("频道", "") }
                            .toSet()
                        aliases.intersect(targetAliases).isNotEmpty() && item.urlList.isNotEmpty()
                    }
                if (found != null) {
                    foundSource = source
                    break
                }
            }

            if (mainContentState.currentIptv == failedChannel) {
                if (found != null) {
                    val candidate = found!!
                    mainContentState.addExternalSameNameCandidate(candidate, foundSource ?: currentSource)
                    mainContentState.changeCurrentIptv(candidate, urlIdx = 0, preserveAttemptHistory = true)
                    LeanbackToastState.I.showToast("${failedChannel.name} 无画面，已切换其它直播源同名频道")
                } else {
                    mainContentState.advanceToNextAfterFailure()
                    LeanbackToastState.I.showToast("视频源出错，请切换频道源或更新直播源")
                }
            }
        }
    }

    // 初始化源切换回调
    onSourceSwitchRequiredCallback = { currentSourceUrl ->
        // 当前源失败率过高，自动切换到下一个源
        coroutineScope.launch {
            val allSources = SP.getIptvSourceList()
            val currentIndex = allSources.indexOf(currentSourceUrl)
            
            // 记录失败的源
            sourceFailureTracker.add(currentSourceUrl)
            
            // 查找下一个未失败的源
            var nextSource: String? = null
            for (i in 1 until allSources.size) {
                val candidateIndex = (currentIndex + i) % allSources.size
                val candidate = allSources[candidateIndex]
                if (!sourceFailureTracker.contains(candidate)) {
                    nextSource = candidate
                    break
                }
            }
            
            if (nextSource != null) {
                // 找到可用源，自动切换
                LeanbackToastState.I.showToast("当前源播放失败率过高，正在自动切换到下一个源...")
                android.util.Log.i("MainContent", "自动切换源：$currentSourceUrl -> $nextSource")
                delay(1500)
                settingsViewModel.iptvSourceUrl = nextSource
                mainContentState.resetFailureTracking()
                mainViewModel?.refresh()
            } else {
                // 所有源都失败了
                LeanbackToastState.I.showToast("所有直播源均无法播放，请更新直播源或添加新源")
                android.util.Log.w("MainContent", "所有源都已尝试失败")
                sourceFailureTracker.clear()
            }
        }
    }
    val panelChannelNoSelectState = rememberLeanbackPanelChannelNoSelectState(
        onChannelNoConfirm = {
            val channelNo = it.toInt() - 1

            if (channelNo in allSourceIptvGroupList.iptvList.indices) {
                mainContentState.changeCurrentIptv(allSourceIptvGroupList.iptvList[channelNo])
            }
        }
    )

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        // 只在首帧/状态变化时补焦点，不再每 100ms 无限循环，降低 Android 9 老设备主线程压力。
        while (true) {
            if (!mainContentState.isPanelVisible
                && !mainContentState.isSettingsVisible
                && !mainContentState.isQuickPanelVisible
            ) {
                focusRequester.requestFocus()
            }
            delay(500)
        }
    }

    LeanbackBackPressHandledArea(
        modifier = modifier,
        onBackPressed = {
            if (videoPlayerState.error != null || mainContentState.manualErrorMessage != null) {
                mainContentState.dismissErrorAndNext()
            } else if (mainContentState.isPanelVisible) mainContentState.isPanelVisible = false
            else if (mainContentState.isSettingsVisible) mainContentState.isSettingsVisible = false
            else if (mainContentState.isQuickPanelVisible) mainContentState.isQuickPanelVisible =
                false
            else onBackPressed()
        },
    ) {
        LeanbackVideoScreen(
            state = videoPlayerState,
            errorProvider = { mainContentState.manualErrorMessage ?: videoPlayerState.error },
            showMetadataProvider = { settingsViewModel.debugShowVideoPlayerMetadata },
            retryStatusProvider = { mainContentState.retryStatus },
            modifier = Modifier
                .focusRequester(focusRequester)
                .focusable()
                .handleLeanbackKeyEvents(
                    onUp = {
                        if (settingsViewModel.iptvChannelChangeFlip) mainContentState.changeCurrentIptvToNext()
                        else mainContentState.changeCurrentIptvToPrev()
                    },
                    onDown = {
                        if (settingsViewModel.iptvChannelChangeFlip) mainContentState.changeCurrentIptvToPrev()
                        else mainContentState.changeCurrentIptvToNext()
                    },
                    onLeft = {
                        if (mainContentState.currentIptv.urlList.size > 1) {
                            mainContentState.changeCurrentIptv(
                                iptv = mainContentState.currentIptv,
                                urlIdx = mainContentState.currentIptvUrlIdx - 1,
                            )
                        }
                    },
                    onRight = {
                        if (mainContentState.currentIptv.urlList.size > 1) {
                            mainContentState.changeCurrentIptv(
                                iptv = mainContentState.currentIptv,
                                urlIdx = mainContentState.currentIptvUrlIdx + 1,
                            )
                        }
                    },
                    onSelect = { mainContentState.isPanelVisible = true },
                    onLongSelect = { mainContentState.isQuickPanelVisible = true },
                    onSettings = { mainContentState.isQuickPanelVisible = true },
                    onNumber = {
                        if (settingsViewModel.iptvChannelNoSelectEnable) {
                            panelChannelNoSelectState.input(it)
                        }
                    },
                    onLongDown = { mainContentState.isQuickPanelVisible = true },
                )
                .handleLeanbackDragGestures(
                    onSwipeDown = {
                        if (settingsViewModel.iptvChannelChangeFlip) mainContentState.changeCurrentIptvToNext()
                        else mainContentState.changeCurrentIptvToPrev()
                    },
                    onSwipeUp = {
                        if (settingsViewModel.iptvChannelChangeFlip) mainContentState.changeCurrentIptvToPrev()
                        else mainContentState.changeCurrentIptvToNext()
                    },
                    onSwipeRight = {
                        if (mainContentState.currentIptv.urlList.size > 1) {
                            mainContentState.changeCurrentIptv(
                                iptv = mainContentState.currentIptv,
                                urlIdx = mainContentState.currentIptvUrlIdx - 1,
                            )
                        }
                    },
                    onSwipeLeft = {
                        if (mainContentState.currentIptv.urlList.size > 1) {
                            mainContentState.changeCurrentIptv(
                                iptv = mainContentState.currentIptv,
                                urlIdx = mainContentState.currentIptvUrlIdx + 1,
                            )
                        }
                    },
                ),
        )

        CompositionLocalProvider(
            LocalDensity provides Density(
                density = LocalDensity.current.density * settingsViewModel.uiDensityScaleRatio,
                fontScale = LocalDensity.current.fontScale * settingsViewModel.uiFontScaleRatio,
            )
        ) {
            LeanbackVisible({
                !mainContentState.isTempPanelVisible
                        && !mainContentState.isSettingsVisible
                        && !mainContentState.isPanelVisible
                        && !mainContentState.isQuickPanelVisible
                        && panelChannelNoSelectState.channelNo.isEmpty()
            }) {
                LeanbackPanelDateTimeScreen(
                    showModeProvider = { settingsViewModel.uiTimeShowMode }
                )
            }

            LeanbackPanelChannelNoSelectScreen(
                channelNoProvider = { panelChannelNoSelectState.channelNo }
            )

            LeanbackVisible({
                mainContentState.isTempPanelVisible
                        && !mainContentState.isSettingsVisible
                        && !mainContentState.isPanelVisible
                        && !mainContentState.isQuickPanelVisible
                        && panelChannelNoSelectState.channelNo.isEmpty()
            }) {
                LeanbackPanelTempScreen(
                    channelNoProvider = { allSourceIptvGroupList.iptvIdx(mainContentState.currentIptv) + 1 },
                    currentIptvProvider = { mainContentState.currentIptv },
                    currentIptvUrlIdxProvider = { mainContentState.currentIptvUrlIdx },
                    sourceNameProvider = {
                        SP.iptvSourceNameMap[mainContentState.currentIptvSourceUrl]
                            ?: if (mainContentState.currentIptvSourceUrl == top.yogiczy.lemonlnch.data.utils.Constants.IPTV_SOURCE_URL) "默认源"
                            else mainContentState.currentIptvSourceUrl.substringAfterLast("/").ifBlank { "自定义直播源" }
                    },
                    currentProgrammesProvider = { epgList.currentProgrammes(mainContentState.currentIptv) },
                    showProgrammeProgressProvider = { settingsViewModel.uiShowEpgProgrammeProgress },
                )
            }

            LeanbackVisible({ !settingsViewModel.uiUseClassicPanelScreen && mainContentState.isPanelVisible }) {
                LeanbackPanelScreen(
                    iptvGroupListProvider = { allSourceIptvGroupList },
                    epgListProvider = { epgList },
                    currentIptvProvider = { mainContentState.currentIptv },
                    currentIptvUrlIdxProvider = { mainContentState.currentIptvUrlIdx },
                    sourceNameProvider = {
                        SP.iptvSourceNameMap[mainContentState.currentIptvSourceUrl]
                            ?: if (mainContentState.currentIptvSourceUrl == Constants.IPTV_SOURCE_URL) "默认源"
                            else mainContentState.currentIptvSourceUrl.substringAfterLast("/").ifBlank { "自定义直播源" }
                    },
                    videoPlayerMetadataProvider = { videoPlayerState.metadata },
                    showProgrammeProgressProvider = { settingsViewModel.uiShowEpgProgrammeProgress },
                    onIptvSelected = { mainContentState.changeCurrentIptv(it) },
                    onIptvFavoriteToggle = {
                        if (!settingsViewModel.iptvChannelFavoriteEnable) return@LeanbackPanelScreen

                        if (settingsViewModel.iptvChannelFavoriteList.contains(it.channelName)) {
                            settingsViewModel.iptvChannelFavoriteList -= it.channelName
                            LeanbackToastState.I.showToast("取消收藏: ${it.channelName}")
                        } else {
                            settingsViewModel.iptvChannelFavoriteList += it.channelName
                            LeanbackToastState.I.showToast("已收藏: ${it.channelName}")
                        }
                    },
                    iptvFavoriteListProvider = { settingsViewModel.iptvChannelFavoriteList.toImmutableList() },
                    iptvFavoriteListVisibleProvider = { settingsViewModel.iptvChannelFavoriteListVisible },
                    onIptvFavoriteListVisibleChange = {
                        settingsViewModel.iptvChannelFavoriteListVisible = it
                    },
                    onClose = { mainContentState.isPanelVisible = false },
                )
            }

            LeanbackVisible({ settingsViewModel.uiUseClassicPanelScreen && mainContentState.isPanelVisible }) {
                LeanbackClassicPanelScreen(
                    iptvGroupListProvider = { allSourceIptvGroupList },
                    epgListProvider = { epgList },
                    currentIptvProvider = { mainContentState.currentIptv },
                    showProgrammeProgressProvider = { settingsViewModel.uiShowEpgProgrammeProgress },
                    onIptvSelected = { mainContentState.changeCurrentIptv(it) },
                    onIptvFavoriteToggle = {
                        if (!settingsViewModel.iptvChannelFavoriteEnable) return@LeanbackClassicPanelScreen

                        if (settingsViewModel.iptvChannelFavoriteList.contains(it.channelName)) {
                            settingsViewModel.iptvChannelFavoriteList -= it.channelName
                            LeanbackToastState.I.showToast("取消收藏: ${it.channelName}")
                        } else {
                            settingsViewModel.iptvChannelFavoriteList += it.channelName
                            LeanbackToastState.I.showToast("已收藏: ${it.channelName}")
                        }
                    },
                    iptvFavoriteListProvider = { settingsViewModel.iptvChannelFavoriteList.toImmutableList() },
                    iptvFavoriteListVisibleProvider = { settingsViewModel.iptvChannelFavoriteListVisible },
                    onIptvFavoriteListVisibleChange = {
                        settingsViewModel.iptvChannelFavoriteListVisible = it
                    },
                    onClose = { mainContentState.isPanelVisible = false },
                    iptvFavoriteEnableProvider = { settingsViewModel.iptvChannelFavoriteEnable }
                )
            }
        }

        LeanbackVisible({ mainContentState.isQuickPanelVisible && !mainContentState.isSettingsVisible }) {
            LeanbackQuickPanelScreen(
                currentIptvProvider = { mainContentState.currentIptv },
                currentIptvUrlIdxProvider = { mainContentState.currentIptvUrlIdx },
                sourceNameProvider = {
                    SP.iptvSourceNameMap[mainContentState.currentIptvSourceUrl]
                        ?: if (mainContentState.currentIptvSourceUrl == Constants.IPTV_SOURCE_URL) "默认源"
                        else mainContentState.currentIptvSourceUrl.substringAfterLast("/").ifBlank { "自定义直播源" }
                },
                currentProgrammesProvider = { epgList.currentProgrammes(mainContentState.currentIptv) },
                currentIptvChannelNoProvider = {
                    (allSourceIptvGroupList.iptvIdx(mainContentState.currentIptv) + 1).toString()
                        .padStart(2, '0')
                },
                videoPlayerMetadataProvider = { videoPlayerState.metadata },
                videoPlayerAspectRatioProvider = { videoPlayerState.aspectRatio },
                onChangeVideoPlayerAspectRatio = { videoPlayerState.aspectRatio = it },
                onIptvUrlIdxChange = {
                    mainContentState.changeCurrentIptv(
                        iptv = mainContentState.currentIptv,
                        urlIdx = it,
                    )
                },
                onClearCache = {
                    settingsViewModel.iptvPlayableHostList = emptySet()
                    coroutineScope.launch {
                        AppGlobal.cacheDir.deleteRecursively()
                    }
                    LeanbackToastState.I.showToast("缓存已清除，请重启应用")
                },
                onRefreshSource = {
                    mainViewModel?.refreshCurrentSource()
                    LeanbackToastState.I.showToast("正在刷新当前直播源...")
                },
                onSwitchSource = { url ->
                    // 切换源：保存到SP并触发刷新
                    settingsViewModel.iptvSourceUrl = url
                    mainContentState.isQuickPanelVisible = false
                    LeanbackToastState.I.showToast("正在切换直播源...")
                    // 手动切换源，清除失败记录
                    sourceFailureTracker.clear()
                    mainContentState.resetFailureTracking()
                    mainViewModel?.refresh()
                },
                onMoreSettings = { mainContentState.isSettingsVisible = true },
                onClose = { mainContentState.isQuickPanelVisible = false },
                hasUpdateProvider = { updateViewModel.isUpdateAvailable },  // 传递更新状态
            )
        }

        LeanbackVisible({ mainContentState.isSettingsVisible }) {
            LeanbackSettingsScreen(
                onIptvSourceChanged = {
                    android.util.Log.i("MainContent", "收到 onIptvSourceChanged 回调")
                    // 直播源或节目单变更后，关闭设置并刷新主界面
                    mainContentState.isSettingsVisible = false
                    android.util.Log.i("MainContent", "mainViewModel: $mainViewModel")
                    // 手动切换源，清除失败记录
                    sourceFailureTracker.clear()
                    mainContentState.resetFailureTracking()
                    mainViewModel?.refresh()
                    android.util.Log.i("MainContent", "已调用 mainViewModel.refresh()")
                },
                hasUpdateProvider = { updateViewModel.isUpdateAvailable },  // 传递更新状态
            )
        }

        LeanbackVisible({ settingsViewModel.debugShowFps }) {
            LeanbackMonitorScreen()
        }

        LeanbackUpdateScreen()
    }
}

@Composable
fun LeanbackBackPressHandledArea(
    onBackPressed: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) = Box(
    modifier = Modifier
        .onPreviewKeyEvent {
            if (it.key == Key.Back && it.type == KeyEventType.KeyUp) {
                onBackPressed()
                true
            } else {
                false
            }
        }
        .then(modifier),
    content = content,
    )
