package top.yogiczy.lemonlnch.ui.screens.leanback.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yogiczy.lemonlnch.AppGlobal
import top.yogiczy.lemonlnch.data.entities.EpgList
import top.yogiczy.lemonlnch.data.entities.IptvGroupList
import top.yogiczy.lemonlnch.data.entities.IptvGroupList.Companion.iptvList
import top.yogiczy.lemonlnch.data.repositories.epg.EpgRepository
import top.yogiczy.lemonlnch.data.repositories.iptv.IptvRepository
import top.yogiczy.lemonlnch.data.utils.Constants
import top.yogiczy.lemonlnch.ui.screens.leanback.toast.LeanbackToastState
import top.yogiczy.lemonlnch.ui.utils.HttpServer
import top.yogiczy.lemonlnch.ui.utils.SP
import top.yogiczy.lemonlnch.utils.Logger

class LeanbackMainViewModel : ViewModel() {
    private val log = Logger.create(javaClass.simpleName)
    private val iptvRepository = IptvRepository()
    private val epgRepository = EpgRepository()

    private val _uiState = MutableStateFlow<LeanbackMainUiState>(LeanbackMainUiState.Loading(isInitial = true))
    val uiState: StateFlow<LeanbackMainUiState> = _uiState.asStateFlow()

    private val _startupSourceStatus = MutableStateFlow("正在加载中，请稍等…")
    val startupSourceStatus: StateFlow<String> = _startupSourceStatus.asStateFlow()

    private var backgroundRefreshJob: Job? = null
    private var epgJob: Job? = null

    init {
        // 先恢复本地数据，网络请求绝不阻塞首页首帧。
        // 初始读取和解析全部从主线程移出，Compose 只负责接收最终 StateFlow 结果。
        viewModelScope.launch(Dispatchers.IO) {
            loadInitialIptv()
        }

        // 局域网上传 .m3u/.txt 后，直接切成当前源并刷新。
        viewModelScope.launch {
            HttpServer.iptvSourceImported.collect { sourceUrl ->
                SP.iptvSourceUrl = sourceUrl
                log.i("收到局域网本地直播源: $sourceUrl")
                refresh(showToast = true)
            }
        }
    }

    private suspend fun loadInitialIptv() {
        val sourceUrl = SP.iptvSourceUrl
        val cached = withContext(Dispatchers.IO) {
            iptvRepository.getCachedIptvGroupList(sourceUrl, SP.iptvSourceSimplify)
        }
        if (cached != null && cached.isNotEmpty()) {
            publishIptv(cached)
            scheduleBackgroundTasks()
            return
        }

        // 首次安装无缓存时，使用 APK 内置源，保证 Android 9 老设备立即进入主页。
        val bundled = withContext(Dispatchers.IO) {
            iptvRepository.getBundledFallbackIptvGroupList(SP.iptvSourceSimplify)
        }
        if (bundled != null && bundled.isNotEmpty()) {
            publishIptv(bundled)
            scheduleBackgroundTasks()
        } else {
            refresh(showToast = false)
        }
    }

    fun updateStartupSourceStatus(message: String) {
        _startupSourceStatus.value = message
    }

    private fun publishIptv(groupList: IptvGroupList) {
        val current = _uiState.value
        if (current is LeanbackMainUiState.Ready && current.iptvGroupList == groupList) {
            return
        }
        _uiState.value = when (current) {
            is LeanbackMainUiState.Ready -> current.copy(iptvGroupList = groupList)
            else -> LeanbackMainUiState.Ready(iptvGroupList = groupList)
        }
        AppGlobal.extractedUserAgent = iptvRepository.extractedUserAgent
        AppGlobal.extractedAppName = iptvRepository.extractedAppName
        val currentSource = SP.iptvSourceUrl
        val history = SP.iptvSourceUrlHistoryList
        if (currentSource.isNotBlank() && currentSource !in history) {
            SP.iptvSourceUrlHistoryList = history + currentSource
        }
        _startupSourceStatus.value = if (SP.iptvMultiSourceMergeEnable) {
            "正在加载中，请稍等…"
        } else {
            "${resolveSourceDisplayName(currentSource)}直播源已加载完成，欢迎观看"
        }
    }

    private fun resolveSourceDisplayName(sourceUrl: String): String {
        return SP.iptvSourceNameMap[sourceUrl]
            ?: if (sourceUrl == Constants.IPTV_SOURCE_URL) "默认"
            else sourceUrl.substringAfterLast('/').substringBefore('?').ifBlank { "当前" }
    }

    private fun scheduleBackgroundTasks() {
        backgroundRefreshJob?.cancel()
        backgroundRefreshJob?.cancel()
        backgroundRefreshJob = viewModelScope.launch {
            // 给首屏和首播留出稳定窗口；不要在播放器刚启动时同时解析/刷新直播源。
            kotlinx.coroutines.delay(3500L)
            launchBackgroundSourceRefresh(showToastOnError = false)
        }

        epgJob?.cancel()
        epgJob = viewModelScope.launch {
            // EPG 与首播错开，避免 Android 9 冷启动阶段出现 CPU/IO 峰值。
            kotlinx.coroutines.delay(5500L)
            if (_uiState.value is LeanbackMainUiState.Ready) {
                refreshEpg()
            }
        }
    }

    private fun launchBackgroundSourceRefresh(showToastOnError: Boolean) {
        backgroundRefreshJob = viewModelScope.launch(Dispatchers.IO) {
            val requestedSource = SP.iptvSourceUrl
            try {
                // 缓存仍然有效时，首屏已经解析过一次，不再重复做整套解析。
                if (iptvRepository.isCachedSourceFresh(requestedSource, SP.iptvSourceCacheTime)) {
                    return@launch
                }
                val groupList = iptvRepository.getIptvGroupList(
                    sourceUrl = requestedSource,
                    cacheTime = SP.iptvSourceCacheTime,
                    simplify = SP.iptvSourceSimplify,
                )
                if (requestedSource != SP.iptvSourceUrl) return@launch
                withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                    publishIptv(groupList)
                }
            } catch (error: Exception) {
                log.w("后台刷新直播源失败: ${error.message}")
                if (showToastOnError) {
                    withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                        LeanbackToastState.I.showToast("直播源刷新失败: ${error.message}")
                    }
                }
            }
        }
    }

    /**
     * 对外刷新：保持当前页面，不再切换成全屏 Loading 等待网络。
     */
    fun refresh(showToast: Boolean = false) {
        backgroundRefreshJob?.cancel()
        epgJob?.cancel()
        val requestedSource = SP.iptvSourceUrl
        log.i("开始后台刷新直播源: $requestedSource")
        if (showToast) LeanbackToastState.I.showToast("正在加载直播源...")

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val groupList = iptvRepository.getIptvGroupList(
                    sourceUrl = requestedSource,
                    cacheTime = SP.iptvSourceCacheTime,
                    simplify = SP.iptvSourceSimplify,
                    forceRefresh = true,
                )
                if (requestedSource != SP.iptvSourceUrl) return@launch
                withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                    publishIptv(groupList)
                    resetSourceFailureState()
                    launchBackgroundEpg()
                    if (showToast) LeanbackToastState.I.showToast("直播源加载完成")
                }
            } catch (error: Exception) {
                log.e("刷新直播源失败", error)
                withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                    if (_uiState.value !is LeanbackMainUiState.Ready && requestedSource == SP.iptvSourceUrl) {
                        _uiState.value = LeanbackMainUiState.Error(error.message)
                    } else if (showToast) {
                        LeanbackToastState.I.showToast("直播源刷新失败，继续使用当前数据")
                    }
                }
            }
        }
    }

    fun refreshCurrentSource() {
        backgroundRefreshJob?.cancel()
        log.i("手动刷新当前直播源")
        val requestedSource = SP.iptvSourceUrl
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val groupList = iptvRepository.getIptvGroupList(
                    sourceUrl = requestedSource,
                    cacheTime = SP.iptvSourceCacheTime,
                    simplify = SP.iptvSourceSimplify,
                    forceRefresh = true,
                )
                withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                    if (requestedSource != SP.iptvSourceUrl) return@withContext
                    _uiState.update { state ->
                        if (state is LeanbackMainUiState.Ready) state.copy(iptvGroupList = groupList) else state
                    }
                    AppGlobal.extractedUserAgent = iptvRepository.extractedUserAgent
                    AppGlobal.extractedAppName = iptvRepository.extractedAppName
                    launchBackgroundEpg()
                    LeanbackToastState.I.showToast("直播源刷新成功")
                }
            } catch (error: Exception) {
                withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                    LeanbackToastState.I.showToast("刷新失败: ${error.message}")
                }
            }
        }
    }

    private fun resetSourceFailureState() {
        // MainContent 由新的 IptvGroupList 实例驱动，失败计数会随频道切换自动重置。
    }

    private fun launchBackgroundEpg() {
        if (_uiState.value !is LeanbackMainUiState.Ready) return
        epgJob?.cancel()
        epgJob = viewModelScope.launch(Dispatchers.IO) {
            refreshEpg()
        }
    }

    private suspend fun refreshEpg() {
        val state = _uiState.value as? LeanbackMainUiState.Ready ?: return
        val iptvGroupList = state.iptvGroupList
        runCatching {
            flow {
                val extractedUrls = iptvRepository.extractedEpgUrls
                val defaultUrls = listOf(Constants.EPG_XML_URL, Constants.EPG_XML_URL_BACKUP)
                val primaryUrl = extractedUrls.firstOrNull() ?: Constants.EPG_XML_URL
                val fallbackUrls = extractedUrls.drop(1) + defaultUrls
                emit(
                    epgRepository.getEpgListWithFallback(
                        primaryUrl = primaryUrl,
                        fallbackUrls = fallbackUrls,
                        filteredChannels = iptvGroupList.iptvList.map { it.channelName },
                        refreshTimeThreshold = SP.epgRefreshTimeThreshold,
                        userAgent = iptvRepository.extractedAppName,
                    )
                )
            }
                .retryWhen { _, attempt ->
                    if (attempt >= SP.httpRetryCount) return@retryWhen false
                    kotlinx.coroutines.delay(SP.httpRetryInterval)
                    true
                }
                .catch { throw it }
                .collect { (epgList, usedUrl) ->
                    if (usedUrl != null && usedUrl in iptvRepository.extractedEpgUrls) {
                        SP.epgXmlUrlHistoryList += usedUrl
                    }
                    _uiState.update { current ->
                        (current as? LeanbackMainUiState.Ready)?.copy(epgList = epgList) ?: current
                    }
                }
        }.onFailure {
            log.w("所有 EPG 地址均加载失败: ${it.message}")
            _uiState.update { current ->
                (current as? LeanbackMainUiState.Ready)?.copy(epgList = EpgList()) ?: current
            }
        }
    }
}

sealed interface LeanbackMainUiState {
    data class Loading(val message: String? = null, val isInitial: Boolean = false) : LeanbackMainUiState
    data class Error(val message: String? = null) : LeanbackMainUiState
    data class Ready(
        val iptvGroupList: IptvGroupList = IptvGroupList(),
        val epgList: EpgList = EpgList(),
    ) : LeanbackMainUiState
}
