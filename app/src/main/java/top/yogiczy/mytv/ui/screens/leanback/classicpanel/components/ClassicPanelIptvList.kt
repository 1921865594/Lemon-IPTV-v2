package top.yogiczy.mytv.ui.screens.leanback.classicpanel.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.foundation.lazy.list.TvLazyColumn
import androidx.tv.foundation.lazy.list.TvLazyListState
import androidx.tv.foundation.lazy.list.itemsIndexed
import androidx.tv.material3.ListItemDefaults
import kotlinx.coroutines.flow.distinctUntilChanged
import top.yogiczy.mytv.data.entities.EpgList
import top.yogiczy.mytv.data.entities.EpgList.Companion.currentProgrammes
import top.yogiczy.mytv.data.entities.EpgProgramme.Companion.progress
import top.yogiczy.mytv.data.entities.EpgProgrammeCurrent
import top.yogiczy.mytv.data.entities.Iptv
import top.yogiczy.mytv.data.entities.IptvGroup
import top.yogiczy.mytv.data.entities.IptvList
import top.yogiczy.mytv.data.repositories.iptv.IptvChannelListCustomization
import top.yogiczy.mytv.ui.screens.leanback.components.LeanbackChannelLogo
import top.yogiczy.mytv.ui.theme.LeanbackTheme
import top.yogiczy.mytv.ui.utils.handleLeanbackKeyEvents
import kotlin.math.max

@Composable
fun LeanbackClassicPanelIptvList(
    modifier: Modifier = Modifier,
    iptvGroupProvider: () -> IptvGroup = { IptvGroup() },
    iptvListProvider: () -> IptvList = { IptvList() },
    epgListProvider: () -> EpgList = { EpgList() },
    initialIptvProvider: () -> Iptv = { Iptv() },
    onIptvSelected: (Iptv) -> Unit = {},
    onIptvLongPressed: (Iptv) -> Unit = {},
    isReorderingProvider: () -> Boolean = { false },
    reorderingIptvProvider: () -> Iptv? = { null },
    onMoveIptv: (Iptv, Int) -> Unit = { _, _ -> },
    onIptvFocused: (Iptv, FocusRequester) -> Unit = { _, _ -> },
    onIptvFocusRequesterDisposed: (FocusRequester) -> Unit = {},
    showProgrammeProgressProvider: () -> Boolean = { false },
    onUserAction: () -> Unit = {},
) {
    val iptvGroup = iptvGroupProvider()
    val iptvList = iptvListProvider()
    val initialIptv = initialIptvProvider()

    // 按分组和目标频道重置焦点；同一目标在分类内重排时保留行焦点身份。
    var hasFocused by remember(iptvGroup.name, initialIptv) {
        mutableStateOf(!iptvList.contains(initialIptv))
    }
    var focusedIptv by remember(iptvGroup.name, initialIptv) { mutableStateOf(initialIptv) }

    // LazyColumn key 在重排时保持稳定。重复频道使用出现序号补足唯一性。
    val itemKeys = remember(iptvList) {
        val seen = mutableMapOf<String, Int>()
        iptvList.map { iptv ->
            val base = buildString {
                append(IptvChannelListCustomization.channelKey(iptv))
                append('|')
                append(iptv.urlList.firstOrNull().orEmpty())
                append('|')
                append(iptv.name)
            }
            val occurrence = seen.getOrDefault(base, 0)
            seen[base] = occurrence + 1
            "$base#$occurrence"
        }
    }

    val listState = remember(iptvGroup.name) {
        TvLazyListState(
            if (hasFocused) 0 else max(0, iptvList.indexOf(initialIptv) - 2)
        )
    }

    // 进入目标分类或排序模式时，先把目标频道滚动到可组合区域，再请求焦点。
    LaunchedEffect(iptvGroup.name, initialIptv, iptvList) {
        val targetIndex = iptvList.indexOf(initialIptv)
        if (targetIndex >= 0) {
            listState.scrollToItem(max(0, targetIndex - 2))
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { _ -> onUserAction() }
    }

    TvLazyColumn(
        state = listState,
        contentPadding = PaddingValues(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxHeight()
            .width(248.dp)
            .background(MaterialTheme.colorScheme.background.copy(0.8f)),
    ) {
        itemsIndexed(iptvList, key = { index, _ -> itemKeys.getOrElse(index) { "channel-$index" } }) { index, iptv ->
            val isSelected by remember(iptv, focusedIptv) {
                derivedStateOf { iptv == focusedIptv }
            }
            val initialFocused by remember(iptv, hasFocused, initialIptv) {
                derivedStateOf { !hasFocused && iptv == initialIptv }
            }
            val itemFocusRequester = remember(itemKeys.getOrElse(index) { "channel-$index" }) {
                FocusRequester()
            }

            LeanbackClassicPanelIptvItem(
                iptv = iptv,
                epgProgrammeCurrent = epgListProvider().currentProgrammes(iptv),
                focusRequester = itemFocusRequester,
                isSelected = isSelected,
                initialFocused = initialFocused,
                isReordering = isReorderingProvider() && reorderingIptvProvider() == iptv,
                onInitialFocused = { hasFocused = true },
                onFocused = {
                    focusedIptv = iptv
                    onIptvFocused(iptv, itemFocusRequester)
                },
                onFocusRequesterDisposed = onIptvFocusRequesterDisposed,
                onSelected = {
                    if (!isReorderingProvider()) onIptvSelected(iptv)
                },
                onLongPressed = { onIptvLongPressed(iptv) },
                onMove = { direction -> onMoveIptv(iptv, direction) },
                showProgrammeProgress = showProgrammeProgressProvider(),
            )
        }
    }
}

@Composable
private fun LeanbackClassicPanelIptvItem(
    iptv: Iptv,
    epgProgrammeCurrent: EpgProgrammeCurrent?,
    focusRequester: FocusRequester,
    isSelected: Boolean,
    initialFocused: Boolean,
    isReordering: Boolean,
    onInitialFocused: () -> Unit,
    onFocused: () -> Unit,
    onFocusRequesterDisposed: (FocusRequester) -> Unit,
    onSelected: () -> Unit,
    onLongPressed: () -> Unit,
    onMove: (Int) -> Unit,
    showProgrammeProgress: Boolean,
) {
    val currentProgramme = epgProgrammeCurrent?.now
    var isFocused by remember { mutableStateOf(false) }

    DisposableEffect(focusRequester) {
        onDispose { onFocusRequesterDisposed(focusRequester) }
    }

    LaunchedEffect(initialFocused, focusRequester) {
        if (initialFocused) {
            onInitialFocused()
            focusRequester.requestFocusSafely()
        }
    }

    CompositionLocalProvider(
        LocalContentColor provides if (isFocused) androidx.compose.ui.graphics.Color.Black
        else MaterialTheme.colorScheme.onBackground
    ) {
        Box(
            modifier = Modifier.clip(ListItemDefaults.shape().shape),
        ) {
            androidx.tv.material3.ListItem(
                modifier = Modifier
                    .focusRequester(focusRequester)
                    .onFocusChanged {
                        isFocused = it.isFocused || it.hasFocus
                        if (isFocused) onFocused()
                    }
                    .handleLeanbackKeyEvents(
                        key = focusRequester,
                        onSelect = onSelected,
                        onLongSelect = onLongPressed,
                        onUp = { if (isReordering) onMove(-1) },
                        onDown = { if (isReordering) onMove(1) },
                        consumeUp = isReordering,
                        consumeDown = isReordering,
                    ),
                colors = ListItemDefaults.colors(
                    focusedContainerColor = androidx.compose.ui.graphics.Color(0xFFfddd0e),
                    selectedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                ),
                selected = isSelected,
                onClick = { },
                leadingContent = {
                    LeanbackChannelLogo(
                        name = iptv.name,
                        channelName = iptv.channelName,
                        size = 36.dp,
                        showPlaceholder = true,
                    )
                },
                headlineContent = {
                    Text(
                        text = "${iptv.name} · ${iptv.urlList.map(String::trim).filter(String::isNotBlank).distinct().size}路",
                        maxLines = 2,
                    )
                },
                supportingContent = {
                    Text(
                        text = if (isReordering) "排序中：上下移动，长按保存" else currentProgramme?.title ?: "无节目",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        modifier = Modifier.alpha(0.8f),
                    )
                },
            )

            if (showProgrammeProgress && currentProgramme != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(currentProgramme.progress())
                        .height(3.dp)
                        .background(
                            if (isFocused) androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.3f)
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                        ),
                )
            }
        }
    }
}

private fun FocusRequester.requestFocusSafely() {
    try {
        requestFocus()
    } catch (_: IllegalStateException) {
        // 频道项可能刚好在分组切换或列表刷新时脱离界面。
    }
}

@Preview
@Composable
private fun LeanbackClassicPanelIptvListPreview() {
    LeanbackTheme {
        LeanbackClassicPanelIptvList(
            modifier = Modifier.padding(20.dp),
            iptvListProvider = { IptvList.EXAMPLE },
        )
    }
}
