package top.yogiczy.mytv.ui.screens.leanback.update.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import top.yogiczy.mytv.data.entities.GitRelease
import top.yogiczy.mytv.ui.utils.handleLeanbackKeyEvents
import top.yogiczy.mytv.ui.theme.LeanbackTheme

@Composable
fun LeanbackUpdateDialog(
    modifier: Modifier = Modifier,
    showDialogProvider: () -> Boolean = { false },
    onDismissRequest: () -> Unit = {},
    releaseProvider: () -> GitRelease = { GitRelease() },
    onUpdateAndInstall: () -> Unit = {},
) {
    if (showDialogProvider()) {
        val release = releaseProvider()
        val focusRequester = remember { FocusRequester() }

        LaunchedEffect(Unit) {
            // 等 AlertDialog 和 TV 按钮完成首帧布局后再设置焦点，避免焦点请求过早丢失。
            withFrameNanos { }
            runCatching { focusRequester.requestFocus() }
        }

        AlertDialog(
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = modifier,
            onDismissRequest = onDismissRequest,
            confirmButton = {
                Button(
                    // TV 遥控器选择键由 handleLeanbackKeyEvents 统一处理；onClick 保留为空，
                    // 避免同一次 DPAD_CENTER 同时触发组件点击和自定义按键回调。
                    onClick = {},
                    modifier = Modifier
                        .focusRequester(focusRequester)
                        .handleLeanbackKeyEvents(onSelect = onUpdateAndInstall),
                    colors = ButtonDefaults.colors(
                        containerColor = Color(0xFFFDDD0E),
                        contentColor = Color.Black,
                        focusedContainerColor = Color(0xFFFDDD0E),
                        focusedContentColor = Color.Black,
                    ),
                ) {
                    androidx.tv.material3.Text(text = "立即更新")
                }
            },
            dismissButton = {
                Button(
                    onClick = {},
                    modifier = Modifier.handleLeanbackKeyEvents(onSelect = onDismissRequest),
                ) {
                    androidx.tv.material3.Text(text = "忽略")
                }
            },
            title = {
                Text(text = "新版本：v${release.version}")
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(text = release.description)
                }
            }
        )
    }
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun LeanbackUpdateDialogPreview() {
    LeanbackTheme {
        LeanbackUpdateDialog(
            showDialogProvider = { true },
            releaseProvider = {
                GitRelease(
                    version = "1.0.0",
                    description = "版本更新日志".repeat(100),
                )
            }
        )
    }
}