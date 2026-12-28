package top.yogiczy.mytv.ui.screens.leanback.classicpanel.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text as TvText
import top.yogiczy.mytv.ui.utils.handleLeanbackKeyEvents

/**
 * 频道菜单直接绘制在经典频道面板图层内，不创建独立 Android Dialog 窗口。
 * 采用小尺寸浮层，按钮顺序与频道管理操作保持一致。
 */
@Composable
fun LeanbackClassicPanelChannelMenuDialog(
    show: Boolean,
    channelName: String,
    isFavorite: Boolean,
    isLocalChannel: Boolean,
    onDismiss: () -> Unit,
    onAddToLocal: () -> Unit,
    onChangeCategory: () -> Unit,
    onChangeOrder: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    if (!show) return

    val firstButtonFocus = remember { FocusRequester() }
    LaunchedEffect(show) {
        // 等按钮进入当前经典面板的组合树后再请求焦点。
        runCatching { firstButtonFocus.requestFocus() }
    }
    BackHandler(enabled = show, onBack = onDismiss)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.30f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .width(276.dp)
                // 消费面板内部点击，避免点击按钮区域时触发外层遮罩的关闭事件。
                .clickable(onClick = {}),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            shadowElevation = 12.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = "频道管理",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = channelName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )

                Button(
                    onClick = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 38.dp)
                        .focusRequester(firstButtonFocus)
                        .handleLeanbackKeyEvents(onSelect = onToggleFavorite),
                ) { TvText(if (isFavorite) "取消收藏" else "收藏") }

                Button(
                    onClick = {},
                    enabled = !isLocalChannel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 38.dp)
                        .handleLeanbackKeyEvents(onSelect = { if (!isLocalChannel) onAddToLocal() }),
                ) { TvText("添加到本地台") }

                Button(
                    onClick = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 38.dp)
                        .handleLeanbackKeyEvents(onSelect = onChangeCategory),
                ) { TvText("更换分类") }

                Button(
                    onClick = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 38.dp)
                        .handleLeanbackKeyEvents(onSelect = onChangeOrder),
                ) { TvText("更换顺序") }
            }
        }
    }
}

@Composable
fun LeanbackClassicPanelCategoryDialog(
    show: Boolean,
    categoryNames: List<String>,
    selectedCategory: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    if (!show) return

    val firstButtonFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstButtonFocus.requestFocus() }
    }

    AlertDialog(
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.56f),
        onDismissRequest = onDismiss,
        title = { Text(text = "选择频道分类") },
        text = {
            Text(text = "选择后，频道将从原分类移动到目标分类。")
        },
        confirmButton = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                categoryNames.forEachIndexed { index, name ->
                    Button(
                        onClick = {},
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (index == 0) Modifier.focusRequester(firstButtonFocus) else Modifier)
                            .handleLeanbackKeyEvents(onSelect = { onSelect(name) }),
                        colors = ButtonDefaults.colors(
                            containerColor = if (name == selectedCategory) Color(0xFFFDDD0E) else Color.Transparent,
                            focusedContainerColor = Color(0xFFFDDD0E),
                            contentColor = if (name == selectedCategory) Color.Black else MaterialTheme.colorScheme.onSurface,
                            focusedContentColor = Color.Black,
                        ),
                    ) {
                        TvText(name)
                    }
                }
            }
        },
        dismissButton = {
            Button(
                onClick = {},
                modifier = Modifier.handleLeanbackKeyEvents(onSelect = onDismiss),
            ) { TvText("返回") }
        },
    )
}
