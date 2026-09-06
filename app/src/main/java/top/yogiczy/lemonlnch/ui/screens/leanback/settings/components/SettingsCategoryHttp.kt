package top.yogiczy.lemonlnch.ui.screens.leanback.settings.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.foundation.lazy.list.TvLazyColumn
import top.yogiczy.lemonlnch.data.utils.Constants
import top.yogiczy.lemonlnch.ui.theme.LeanbackTheme
import top.yogiczy.lemonlnch.ui.utils.SP
import top.yogiczy.lemonlnch.utils.humanizeMs

@Composable
fun LeanbackSettingsCategoryHttp(
    modifier: Modifier = Modifier,
) {
    var retryCount by remember { mutableLongStateOf(SP.httpRetryCount) }
    var retryInterval by remember { mutableLongStateOf(SP.httpRetryInterval) }

    TvLazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 10.dp),
    ) {
        item {
            LeanbackSettingsCategoryListItem(
                headlineContent = "HTTP请求重试次数",
                supportingContent = "短按增加1次，长按恢复默认值；范围0~20次",
                trailingContent = retryCount.toString(),
                onSelected = {
                    retryCount = (retryCount + 1L).coerceAtMost(20L)
                    SP.httpRetryCount = retryCount
                },
                onLongSelected = {
                    retryCount = Constants.HTTP_RETRY_COUNT
                    SP.httpRetryCount = retryCount
                },
            )
        }

        item {
            LeanbackSettingsCategoryListItem(
                headlineContent = "HTTP请求重试间隔时间",
                supportingContent = "短按增加1秒，长按恢复默认值；范围0~60秒",
                trailingContent = retryInterval.humanizeMs(),
                onSelected = {
                    retryInterval = (retryInterval + 1000L).coerceAtMost(60_000L)
                    SP.httpRetryInterval = retryInterval
                },
                onLongSelected = {
                    retryInterval = Constants.HTTP_RETRY_INTERVAL
                    SP.httpRetryInterval = retryInterval
                },
            )
        }
    }
}

@Preview
@Composable
private fun LeanbackSettingsCategoryHttpPreview() {
    SP.init(LocalContext.current)
    LeanbackTheme {
        LeanbackSettingsCategoryHttp(
            modifier = Modifier.padding(20.dp),
        )
    }
}
