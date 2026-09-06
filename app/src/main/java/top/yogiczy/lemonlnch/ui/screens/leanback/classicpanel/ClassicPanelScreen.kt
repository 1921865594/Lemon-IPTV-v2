package top.yogiczy.lemonlnch.ui.screens.leanback.classicpanel

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import top.yogiczy.lemonlnch.data.entities.Epg
import top.yogiczy.lemonlnch.data.entities.EpgList
import top.yogiczy.lemonlnch.data.entities.EpgProgramme
import top.yogiczy.lemonlnch.data.entities.EpgProgrammeList
import top.yogiczy.lemonlnch.data.entities.Iptv
import top.yogiczy.lemonlnch.data.entities.IptvGroup
import top.yogiczy.lemonlnch.data.entities.IptvGroupList
import top.yogiczy.lemonlnch.data.entities.IptvGroupList.Companion.iptvGroupIdx
import top.yogiczy.lemonlnch.data.entities.IptvGroupList.Companion.iptvList
import top.yogiczy.lemonlnch.data.entities.IptvList
import top.yogiczy.lemonlnch.data.utils.Constants
import top.yogiczy.lemonlnch.ui.rememberLeanbackChildPadding
import top.yogiczy.lemonlnch.ui.screens.leanback.classicpanel.components.LeanbackClassicPanelEpgList
import top.yogiczy.lemonlnch.ui.screens.leanback.classicpanel.components.LeanbackClassicPanelIptvGroupList
import top.yogiczy.lemonlnch.ui.screens.leanback.classicpanel.components.LeanbackClassicPanelIptvList
import top.yogiczy.lemonlnch.ui.screens.leanback.components.LeanbackVisible
import top.yogiczy.lemonlnch.ui.screens.leanback.panel.PanelAutoCloseState
import top.yogiczy.lemonlnch.ui.screens.leanback.panel.rememberPanelAutoCloseState
import top.yogiczy.lemonlnch.ui.theme.LeanbackTheme
import top.yogiczy.lemonlnch.ui.utils.handleLeanbackKeyEvents
import kotlin.math.max

@Composable
fun LeanbackClassicPanelScreen(
    modifier: Modifier = Modifier,
    iptvGroupListProvider: () -> IptvGroupList = { IptvGroupList() },
    epgListProvider: () -> EpgList = { EpgList() },
    currentIptvProvider: () -> Iptv = { Iptv() },
    showProgrammeProgressProvider: () -> Boolean = { false },
    iptvFavoriteEnableProvider: () -> Boolean = { true },
    iptvFavoriteListProvider: () -> ImmutableList<String> = { persistentListOf() },
    iptvFavoriteListVisibleProvider: () -> Boolean = { false },
    onIptvFavoriteListVisibleChange: (Boolean) -> Unit = {},
    onIptvSelected: (Iptv) -> Unit = {},
    onIptvFavoriteToggle: (Iptv) -> Unit = {},
    onClose: () -> Unit = {},
    autoCloseState: PanelAutoCloseState = rememberPanelAutoCloseState(
        timeout = Constants.UI_SCREEN_AUTO_CLOSE_DELAY,
        onTimeout = onClose,
    ),
) {
    LaunchedEffect(Unit) {
        autoCloseState.active()
    }

    LeanbackClassicPanelScreenWrapper(
        modifier = modifier,
        onClose = onClose,
    ) {
        LeanbackClassicPanelScreenContent(
            iptvGroupListProvider = iptvGroupListProvider,
            epgListProvider = epgListProvider,
            currentIptvProvider = currentIptvProvider,
            showProgrammeProgressProvider = showProgrammeProgressProvider,
            onIptvSelected = onIptvSelected,
            iptvFavoriteEnableProvider = iptvFavoriteEnableProvider,
            iptvFavoriteListProvider = iptvFavoriteListProvider,
            iptvFavoriteListVisibleProvider = iptvFavoriteListVisibleProvider,
            onIptvFavoriteListVisibleChange = onIptvFavoriteListVisibleChange,
            onIptvFavoriteToggle = onIptvFavoriteToggle,
            onUserAction = { autoCloseState.active() },
        )
    }
}

@Composable
private fun LeanbackClassicPanelScreenWrapper(
    modifier: Modifier = Modifier,
    onClose: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val childPadding = rememberLeanbackChildPadding()

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onTap = { onClose() }) }
    ) {
        Box(
            modifier = Modifier
                .pointerInput(Unit) { detectTapGestures(onTap = { }) }
                .padding(
                    top = childPadding.top,
                    start = childPadding.start,
                    bottom = childPadding.bottom,
                    end = childPadding.end,
                )
                .clip(MaterialTheme.shapes.small),
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun LeanbackClassicPanelScreenContent(
    modifier: Modifier = Modifier,
    iptvGroupListProvider: () -> IptvGroupList = { IptvGroupList() },
    epgListProvider: () -> EpgList = { EpgList() },
    currentIptvProvider: () -> Iptv = { Iptv() },
    showProgrammeProgressProvider: () -> Boolean = { false },
    onIptvSelected: (Iptv) -> Unit = {},
    iptvFavoriteEnableProvider: () -> Boolean = { true },
    iptvFavoriteListProvider: () -> ImmutableList<String> = { persistentListOf() },
    iptvFavoriteListVisibleProvider: () -> Boolean = { false },
    onIptvFavoriteListVisibleChange: (Boolean) -> Unit = {},
    onIptvFavoriteToggle: (Iptv) -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val originalIptvGroupList = iptvGroupListProvider()

    // 构建固定分组：央视、卫视、地方台、其他（收藏分组在 UI 层单独前置）
    val adjustedIptvGroupList = remember(originalIptvGroupList) {
        buildFixedGroupList(originalIptvGroupList)
    }

    var focusedIptvGroup by remember(originalIptvGroupList, iptvFavoriteListVisibleProvider()) {
        mutableStateOf(
            if (iptvFavoriteListVisibleProvider())
                LeanbackClassicPanelScreenFavoriteIptvGroup
            else {
                adjustedIptvGroupList.find { group ->
                    group.iptvList.any { it == currentIptvProvider() }
                } ?: adjustedIptvGroupList.firstOrNull { it.iptvList.isNotEmpty() }
                    ?: adjustedIptvGroupList.firstOrNull()
                    ?: IptvGroup()
            }
        )
    }

    LaunchedEffect(adjustedIptvGroupList, currentIptvProvider(), iptvFavoriteListVisibleProvider()) {
        if (iptvFavoriteListVisibleProvider()) {
            focusedIptvGroup = LeanbackClassicPanelScreenFavoriteIptvGroup
        } else {
            focusedIptvGroup = adjustedIptvGroupList.find { group ->
                group.iptvList.any { it == currentIptvProvider() }
            } ?: adjustedIptvGroupList.firstOrNull { it.iptvList.isNotEmpty() }
                ?: adjustedIptvGroupList.firstOrNull()
                ?: IptvGroup()
        }
    }

    var focusedIptv by remember { mutableStateOf(currentIptvProvider()) }
    var focusedIptvFocusRequester by remember { mutableStateOf(FocusRequester.Default) }

    var epgListVisible by remember { mutableStateOf(false) }

    Row(modifier = modifier) {
        LeanbackClassicPanelIptvGroupList(
            iptvGroupListProvider = {
                if (iptvFavoriteEnableProvider())
                    IptvGroupList(listOf(LeanbackClassicPanelScreenFavoriteIptvGroup) + adjustedIptvGroupList)
                else
                    adjustedIptvGroupList
            },
            initialIptvGroupProvider = {
                if (iptvFavoriteListVisibleProvider())
                    LeanbackClassicPanelScreenFavoriteIptvGroup
                else {
                    adjustedIptvGroupList.find { group ->
                        group.iptvList.any { it == currentIptvProvider() }
                    } ?: adjustedIptvGroupList.getOrNull(0) ?: IptvGroup()
                }
            },
            onIptvGroupFocused = {
                focusedIptvGroup = it
                onIptvFavoriteListVisibleChange(it == LeanbackClassicPanelScreenFavoriteIptvGroup)
            },
            exitFocusRequesterProvider = { focusedIptvFocusRequester },
            onUserAction = onUserAction,
        )

        LeanbackClassicPanelIptvList(
            modifier = Modifier
                .handleLeanbackKeyEvents(
                    onRight = { epgListVisible = true },
                    onLeft = { epgListVisible = false }
                )
                .focusProperties {
                    exit = {
                        if (epgListVisible && it == FocusDirection.Left) {
                            epgListVisible = false
                            FocusRequester.Cancel
                        } else {
                            FocusRequester.Default
                        }
                    }
                },
            iptvGroupProvider = { focusedIptvGroup },
            iptvListProvider = {
                if (focusedIptvGroup == LeanbackClassicPanelScreenFavoriteIptvGroup)
                    IptvList(adjustedIptvGroupList.iptvList
                        .filter { iptvFavoriteListProvider().contains(it.channelName) })
                else
                    focusedIptvGroup.iptvList
            },
            epgListProvider = epgListProvider,
            initialIptvProvider = currentIptvProvider,
            onIptvSelected = onIptvSelected,
            onIptvFavoriteToggle = onIptvFavoriteToggle,
            onIptvFocused = { iptv, focusRequester ->
                focusedIptv = iptv
                focusedIptvFocusRequester = focusRequester
            },
            showProgrammeProgressProvider = showProgrammeProgressProvider,
            onUserAction = onUserAction,
            isFavoriteListProvider = { focusedIptvGroup == LeanbackClassicPanelScreenFavoriteIptvGroup },
        )

        LeanbackVisible({ epgListVisible }) {
            LeanbackClassicPanelEpgList(
                epgProvider = { epgListProvider().firstOrNull { it.channel == focusedIptv.channelName } },
                exitFocusRequesterProvider = { focusedIptvFocusRequester },
                onUserAction = onUserAction,
            )
        }
        LeanbackVisible({ !epgListVisible }) {
            LeanbackClassicPanelVerticalTip(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.background.copy(0.7f))
                    .padding(horizontal = 4.dp),
                text = "向右查看节目单",
                onTap = { epgListVisible = true },
            )
        }
    }
}

/**
 * 根据原始分组列表构建固定顺序的分组列表：央视、卫视、地方台、其他。
 * 分类逻辑：
 * 1. 央视：名称或频道名以 "CCTV" 开头，或包含 "央视"。
 * 2. 卫视：名称或频道名以 "卫视" 结尾。
 * 3. 地方台：名称或频道名包含丰富的地方台关键词（如市级、县级、各类地方频道命名等）。
 * 4. 其他：所有剩余频道（包括名称含 "故事" 的频道）。
 * 每个分组都会创建，即使为空也保留，确保固定 5 个分组（含收藏）。
 */
private fun buildFixedGroupList(original: IptvGroupList): IptvGroupList {
    // 获取所有频道（扁平列表）
    val allIptv = original.iptvList

    // 央视筛选
    fun isCCTV(iptv: Iptv): Boolean {
        val name = iptv.name.trim()
        val channelName = iptv.channelName.trim()
        return name.startsWith("CCTV", ignoreCase = true) ||
                channelName.startsWith("CCTV", ignoreCase = true) ||
                name.contains("央视") || channelName.contains("央视")
    }

    // 卫视筛选
    fun isWeishi(iptv: Iptv): Boolean {
        val name = iptv.name.trim()
        val channelName = iptv.channelName.trim()
        return name.endsWith("卫视") || channelName.endsWith("卫视")
    }

    // 地方台筛选（关键词丰富）
    fun isLocalChannel(iptv: Iptv): Boolean {
        val name = iptv.name.trim()
        val channelName = iptv.channelName.trim()

        // 先排除央视和卫视
        if (isCCTV(iptv) || isWeishi(iptv)) return false

        // 地方台关键词：行政区划、频道类型、常见命名
        val keywords = listOf(
            // 行政区划单位
            "市", "县", "区", "州", "盟", "旗",
            // 地方台特定称谓
            "新闻综合", "第一财经", "新闻频道", "城市频道",
            "地方", "电视台", "电视",
            // 频道内容类型
            "新闻", "影视", "科教", "文旅", "少儿", "经济", "民生", "法制", "农业", "党建",
            "导视", "公共", "都市", "生活", "综合",
            // 常见序号（地方台常用一套、二套等）
            "一套", "二套", "三套", "四套", "五套", "六套", "七套", "八套", "九套", "十套",
            // 地方特色称呼
            "有线", "移动", "电信", "联通", "数字"
        )
        return keywords.any { name.contains(it) || channelName.contains(it) }
    }

    val cctvChannels = allIptv.filter { isCCTV(it) }
    val weishiChannels = allIptv.filter { isWeishi(it) && !isCCTV(it) }
    val localChannels = allIptv.filter { isLocalChannel(it) && !isCCTV(it) && !isWeishi(it) }

    // 地方台中，将频道名称包含指定地区关键词的频道稳定置顶。
    // 只判断频道显示名称(name)和节目单名称(channelName)，不依赖原始分组顺序。
    val localPriorityKeywords = listOf("湖州", "长兴", "安吉", "德清")
    val prioritizedLocalChannels = localChannels
        .withIndex()
        .sortedWith(
            compareByDescending<IndexedValue<Iptv>> { indexed ->
                val iptv = indexed.value
                val name = "${iptv.name} ${iptv.channelName}"
                localPriorityKeywords.any { keyword -> name.contains(keyword, ignoreCase = true) }
            }.thenBy { it.index }
        )
        .map { it.value }

    val otherChannels = allIptv.filter {
        !isCCTV(it) && !isWeishi(it) && !isLocalChannel(it)
    }

    val groups = listOf(
        IptvGroup(name = "央视", iptvList = IptvList(cctvChannels)),
        IptvGroup(name = "卫视", iptvList = IptvList(weishiChannels)),
        IptvGroup(name = "地方台", iptvList = IptvList(prioritizedLocalChannels)),
        IptvGroup(name = "其他", iptvList = IptvList(otherChannels)),
    )

    return IptvGroupList(groups)
}

@Composable
private fun LeanbackClassicPanelVerticalTip(
    modifier: Modifier = Modifier,
    text: String,
    onTap: () -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onTap() })
            },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        text.map {
            Text(text = it.toString(), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun LeanbackClassicPanelScreenPreview() {
    LeanbackTheme {
        LeanbackClassicPanelScreen(
            iptvGroupListProvider = { IptvGroupList.EXAMPLE },
            epgListProvider = {
                EpgList(IptvGroupList.EXAMPLE.iptvList.map {
                    Epg(
                        channel = it.channelName,
                        programmes = EpgProgrammeList(List(5) { idx ->
                            EpgProgramme(
                                startAt = System.currentTimeMillis() + idx * 60 * 60 * 1000L,
                                endAt = System.currentTimeMillis() + (idx + 1) * 60 * 60 * 1000L,
                                title = "${it.channelName}节目${idx + 1}",
                            )
                        })
                    )
                })
            },
        )
    }
}

val LeanbackClassicPanelScreenFavoriteIptvGroup = IptvGroup(name = "我的收藏")