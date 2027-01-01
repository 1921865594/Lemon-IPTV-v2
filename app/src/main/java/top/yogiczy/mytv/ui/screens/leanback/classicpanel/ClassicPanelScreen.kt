package top.yogiczy.mytv.ui.screens.leanback.classicpanel

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.delay
import kotlinx.collections.immutable.persistentListOf
import top.yogiczy.mytv.data.entities.Epg
import top.yogiczy.mytv.data.entities.EpgList
import top.yogiczy.mytv.data.entities.EpgProgramme
import top.yogiczy.mytv.data.entities.EpgProgrammeList
import top.yogiczy.mytv.data.entities.Iptv
import top.yogiczy.mytv.data.entities.IptvGroup
import top.yogiczy.mytv.data.entities.IptvGroupList
import top.yogiczy.mytv.data.entities.IptvGroupList.Companion.iptvGroupIdx
import top.yogiczy.mytv.data.entities.IptvGroupList.Companion.iptvList
import top.yogiczy.mytv.data.entities.IptvList
import top.yogiczy.mytv.data.repositories.iptv.IptvChannelListCustomization
import top.yogiczy.mytv.data.utils.Constants
import top.yogiczy.mytv.ui.rememberLeanbackChildPadding
import top.yogiczy.mytv.ui.screens.leanback.classicpanel.components.LeanbackClassicPanelEpgList
import top.yogiczy.mytv.ui.screens.leanback.classicpanel.components.LeanbackClassicPanelChannelMenuDialog
import top.yogiczy.mytv.ui.screens.leanback.classicpanel.components.LeanbackClassicPanelCategoryDialog
import top.yogiczy.mytv.ui.screens.leanback.classicpanel.components.LeanbackClassicPanelIptvGroupList
import top.yogiczy.mytv.ui.screens.leanback.classicpanel.components.LeanbackClassicPanelIptvList
import top.yogiczy.mytv.ui.screens.leanback.components.LeanbackVisible
import top.yogiczy.mytv.ui.screens.leanback.panel.PanelAutoCloseState
import top.yogiczy.mytv.ui.screens.leanback.panel.rememberPanelAutoCloseState
import top.yogiczy.mytv.ui.screens.leanback.toast.LeanbackToastState
import top.yogiczy.mytv.ui.theme.LeanbackTheme
import top.yogiczy.mytv.ui.utils.handleLeanbackKeyEvents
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
    onIptvCategoryChange: (Iptv, String) -> Unit = { _, _ -> },
    onIptvAddToLocal: (Iptv) -> Unit = {},
    onIptvOrderSave: (String, List<Iptv>) -> Unit = { _, _ -> },
    onIptvCategoryHide: (String) -> Boolean = { false },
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
            onIptvCategoryChange = onIptvCategoryChange,
            onIptvAddToLocal = onIptvAddToLocal,
            onIptvOrderSave = onIptvOrderSave,
            onIptvCategoryHide = onIptvCategoryHide,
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
    onIptvCategoryChange: (Iptv, String) -> Unit = { _, _ -> },
    onIptvAddToLocal: (Iptv) -> Unit = {},
    onIptvOrderSave: (String, List<Iptv>) -> Unit = { _, _ -> },
    onIptvCategoryHide: (String) -> Boolean = { false },
    onUserAction: () -> Unit = {},
) {
    val iptvGroupList = iptvGroupListProvider()

    var focusedIptvGroup by remember {
        mutableStateOf(
            if (iptvFavoriteListVisibleProvider())
                LeanbackClassicPanelScreenFavoriteIptvGroup
            else
                iptvGroupList.getOrNull(iptvGroupList.iptvGroupIdx(currentIptvProvider()).coerceAtLeast(0))
                    ?: iptvGroupList.firstOrNull()
                    ?: IptvGroup()
        )
    }

    var focusedIptv by remember { mutableStateOf(currentIptvProvider()) }
    var focusedIptvFocusRequester by remember { mutableStateOf(FocusRequester.Default) }

    var menuIptv by remember { mutableStateOf<Iptv?>(null) }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var focusCategoryAfterMove by remember { mutableStateOf<String?>(null) }
    var focusCategoryIptv by remember { mutableStateOf<Iptv?>(null) }
    var reorderingIptv by remember { mutableStateOf<Iptv?>(null) }
    var reorderingGroupName by remember { mutableStateOf<String?>(null) }
    var pendingOrderList by remember { mutableStateOf<List<Iptv>>(emptyList()) }
    var hideCategoryCandidate by remember { mutableStateOf<IptvGroup?>(null) }
    var hideCategoryDialogInputEnabled by remember { mutableStateOf(false) }
    val hideCategoryConfirmFocusRequester = remember { FocusRequester() }

    // 长按分类触发弹窗时，遥控器当前按键仍可能处于按下/抬起阶段。
    // 弹窗出现后的第一秒屏蔽全部遥控输入，避免同一次长按的抬起事件误触“取消”。
    LaunchedEffect(hideCategoryCandidate?.name) {
        hideCategoryDialogInputEnabled = false
        if (hideCategoryCandidate != null) {
            delay(1_000)
            hideCategoryDialogInputEnabled = true
            androidx.compose.runtime.withFrameNanos { }
            runCatching { hideCategoryConfirmFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(iptvGroupList, focusCategoryAfterMove) {
        val targetName = focusCategoryAfterMove
        if (targetName != null) {
            val target = iptvGroupList.firstOrNull { it.name == targetName }
            if (target != null) {
                focusedIptvGroup = target
                focusedIptv = focusCategoryIptv ?: target.iptvList.firstOrNull() ?: Iptv()
                focusCategoryAfterMove = null
            }
        } else if (focusedIptvGroup != LeanbackClassicPanelScreenFavoriteIptvGroup) {
            val stillVisibleGroup = iptvGroupList.firstOrNull { it.name == focusedIptvGroup.name }
            if (stillVisibleGroup != null) {
                focusedIptvGroup = stillVisibleGroup
            } else {
                // 当前分类被隐藏或从源中移除时，焦点转到第一个仍可见的分类。
                val fallbackGroup = iptvGroupList.firstOrNull()
                if (fallbackGroup != null) {
                    focusedIptvGroup = fallbackGroup
                    focusedIptv = fallbackGroup.iptvList.firstOrNull() ?: Iptv()
                    focusedIptvFocusRequester = FocusRequester.Default
                    reorderingIptv = null
                    reorderingGroupName = null
                    pendingOrderList = emptyList()
                    focusCategoryIptv = null
                }
            }
        }
    }

    val currentGroup = iptvGroupList.firstOrNull { it.name == focusedIptvGroup.name }
        ?: focusedIptvGroup
    val currentIptvList = when {
        focusedIptvGroup == LeanbackClassicPanelScreenFavoriteIptvGroup ->
            IptvList(iptvGroupList.iptvList.filter { iptvFavoriteListProvider().contains(it.channelName) })
        reorderingGroupName == currentGroup.name -> IptvList(pendingOrderList)
        else -> currentGroup.iptvList
    }

    var epgListVisible by remember { mutableStateOf(false) }

    val selectedMenuIptv = menuIptv
    Box(modifier = modifier.fillMaxSize()) {
    Row(modifier = Modifier.fillMaxSize()) {
        LeanbackClassicPanelIptvGroupList(
            iptvGroupListProvider = {
                if (iptvFavoriteEnableProvider())
                    IptvGroupList(listOf(LeanbackClassicPanelScreenFavoriteIptvGroup) + iptvGroupList)
                else
                    iptvGroupList
            },
            initialIptvGroupProvider = {
                if (iptvFavoriteListVisibleProvider())
                    LeanbackClassicPanelScreenFavoriteIptvGroup
                else
                    iptvGroupList.find { it.iptvList.contains(currentIptvProvider()) }
                        ?: iptvGroupList.firstOrNull()
                        ?: IptvGroup()
            },
            selectedIptvGroupProvider = { focusedIptvGroup },
            onIptvGroupLongPressed = { group ->
                if (group != LeanbackClassicPanelScreenFavoriteIptvGroup) {
                    hideCategoryCandidate = group
                    onUserAction()
                }
            },
            onIptvGroupFocused = {
                if (focusedIptvGroup != it) {
                    // 上一分组中的频道列表会被销毁，不能继续向它的 FocusRequester 请求焦点。
                    focusedIptvFocusRequester = FocusRequester.Default
                    focusedIptv = it.iptvList.firstOrNull() ?: Iptv()
                    if (focusCategoryIptv != null && !it.iptvList.contains(focusCategoryIptv)) {
                        focusCategoryIptv = null
                    }
                    if (reorderingIptv != null && it.name != reorderingGroupName) {
                        reorderingIptv = null
                        reorderingGroupName = null
                        pendingOrderList = emptyList()
                    }
                }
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
            iptvGroupProvider = { currentGroup },
            iptvListProvider = { currentIptvList },
            epgListProvider = epgListProvider,
            initialIptvProvider = { focusCategoryIptv ?: reorderingIptv ?: currentIptvProvider() },
            onIptvSelected = onIptvSelected,
            onIptvLongPressed = { iptv ->
                val activeReorderTarget = reorderingIptv
                if (activeReorderTarget != null && activeReorderTarget == iptv) {
                    val groupName = reorderingGroupName
                    if (groupName != null) {
                        onIptvOrderSave(groupName, pendingOrderList)
                        LeanbackToastState.I.showToast("${iptv.name} 的频道顺序已保存")
                    }
                    reorderingIptv = null
                    reorderingGroupName = null
                    pendingOrderList = emptyList()
                } else {
                    menuIptv = iptv
                }
                onUserAction()
            },
            isReorderingProvider = { reorderingIptv != null },
            reorderingIptvProvider = { reorderingIptv },
            onMoveIptv = { iptv, direction ->
                if (reorderingIptv == iptv && pendingOrderList.isNotEmpty()) {
                    val from = pendingOrderList.indexOfFirst { it == iptv }
                    if (from >= 0) {
                        val to = (from + direction).coerceIn(0, pendingOrderList.lastIndex)
                        if (from != to) {
                            val mutable = pendingOrderList.toMutableList()
                            val moved = mutable.removeAt(from)
                            mutable.add(to, moved)
                            pendingOrderList = mutable
                            onUserAction()
                        }
                    }
                }
            },
            onIptvFocused = { iptv, focusRequester ->
                focusedIptv = iptv
                focusedIptvFocusRequester = focusRequester
            },
            onIptvFocusRequesterDisposed = { disposedRequester ->
                // LazyColumn 回收频道项时，不能让分组栏或节目单继续引用已卸载的请求器。
                if (focusedIptvFocusRequester === disposedRequester) {
                    focusedIptvFocusRequester = FocusRequester.Default
                }
            },
            showProgrammeProgressProvider = showProgrammeProgressProvider,
            onUserAction = onUserAction,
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

    hideCategoryCandidate?.let { candidate ->
        AlertDialog(
            modifier = Modifier.onPreviewKeyEvent { !hideCategoryDialogInputEnabled },
            onDismissRequest = {
                if (hideCategoryDialogInputEnabled) hideCategoryCandidate = null
            },
            title = { Text("隐藏频道分类") },
            text = {
                Text("确定隐藏“${candidate.name}”分类吗？隐藏后该分类不会在频道列表显示，播放时也会跳过其中的频道。可在设置 > 界面 > 频道分类管理中恢复。")
            },
            confirmButton = {
                Button(
                    onClick = {},
                    enabled = hideCategoryDialogInputEnabled,
                    modifier = Modifier
                        .focusRequester(hideCategoryConfirmFocusRequester)
                        .handleLeanbackKeyEvents(
                            onSelect = {
                                if (hideCategoryDialogInputEnabled) {
                                    val hidden = onIptvCategoryHide(candidate.name)
                                    hideCategoryCandidate = null
                                    LeanbackToastState.I.showToast(
                                        if (hidden) "已隐藏分类：${candidate.name}" else "至少保留一个可播放分类"
                                    )
                                    onUserAction()
                                }
                            }
                        ),
                ) { androidx.tv.material3.Text("确认隐藏") }
            },
            dismissButton = {
                Button(
                    onClick = {},
                    enabled = hideCategoryDialogInputEnabled,
                    modifier = Modifier.handleLeanbackKeyEvents(
                        onSelect = {
                            if (hideCategoryDialogInputEnabled) hideCategoryCandidate = null
                        }
                    ),
                ) { androidx.tv.material3.Text("取消") }
            },
        )
    }

    LeanbackClassicPanelChannelMenuDialog(
        show = selectedMenuIptv != null && !showCategoryDialog,
        channelName = selectedMenuIptv?.name.orEmpty(),
        isFavorite = selectedMenuIptv?.let { iptvFavoriteListProvider().contains(it.channelName) } == true,
        isLocalChannel = selectedMenuIptv?.let { selected ->
            iptvGroupList.firstOrNull { it.name == IptvChannelListCustomization.LOCAL_GROUP_NAME }
                ?.iptvList?.contains(selected) == true
        } == true,
        onDismiss = { menuIptv = null },
        onAddToLocal = {
            val selected = selectedMenuIptv
            if (selected != null) {
                onIptvAddToLocal(selected)
                focusCategoryAfterMove = IptvChannelListCustomization.LOCAL_GROUP_NAME
                focusCategoryIptv = selected
                LeanbackToastState.I.showToast("已添加到本地台：${selected.name}")
            }
            menuIptv = null
            onUserAction()
        },
        onChangeCategory = {
            showCategoryDialog = true
            onUserAction()
        },
        onChangeOrder = {
            val selected = selectedMenuIptv
            if (selected != null) {
                val sourceGroup = iptvGroupList.firstOrNull { group -> group.iptvList.any { it == selected } }
                if (sourceGroup != null) {
                    focusedIptvGroup = sourceGroup
                    reorderingIptv = selected
                    reorderingGroupName = sourceGroup.name
                    pendingOrderList = sourceGroup.iptvList.toList()
                    focusCategoryIptv = selected
                    focusedIptv = selected
                    LeanbackToastState.I.showToast("排序模式：使用上/下键移动，长按当前频道保存")
                }
            }
            menuIptv = null
            onUserAction()
        },
        onToggleFavorite = {
            val selected = selectedMenuIptv
            if (selected != null) {
                val isRemovingFavorite = iptvFavoriteListProvider().contains(selected.channelName)
                onIptvFavoriteToggle(selected)
                if (isRemovingFavorite && focusedIptvGroup == LeanbackClassicPanelScreenFavoriteIptvGroup) {
                    iptvGroupList.firstOrNull { group -> group.iptvList.any { it == selected } }?.let {
                        focusedIptvGroup = it
                    }
                }
            }
            menuIptv = null
            onUserAction()
        },
    )
    }

    LeanbackClassicPanelCategoryDialog(
        show = showCategoryDialog && selectedMenuIptv != null,
        categoryNames = iptvGroupList.map { it.name }.filter { it.isNotBlank() },
        selectedCategory = iptvGroupList.firstOrNull { group ->
            selectedMenuIptv != null && group.iptvList.any { it == selectedMenuIptv }
        }?.name.orEmpty(),
        onDismiss = {
            showCategoryDialog = false
            menuIptv = null
        },
        onSelect = { targetGroupName ->
            val selected = selectedMenuIptv
            val sourceGroup = selected?.let { channel ->
                iptvGroupList.firstOrNull { group -> group.iptvList.any { it == channel } }
            }
            selected?.let { onIptvCategoryChange(it, targetGroupName) }
            showCategoryDialog = false
            menuIptv = null
            if (sourceGroup?.name == targetGroupName && selected != null) {
                // 选择原分类时不等待一次不会发生的列表变更事件。
                focusedIptvGroup = sourceGroup
                focusedIptv = selected
                focusCategoryAfterMove = null
                focusCategoryIptv = selected
            } else {
                focusCategoryAfterMove = targetGroupName
                focusCategoryIptv = selected
            }
            LeanbackToastState.I.showToast("已将频道移动到：$targetGroupName")
            onUserAction()
        },
    )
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