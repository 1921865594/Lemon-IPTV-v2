package top.yogiczy.lemonlnch.ui.screens.leanback.toast

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import kotlinx.coroutines.delay
import top.yogiczy.lemonlnch.ui.theme.LeanbackTheme

@Composable
fun LeanbackToastScreen(
    modifier: Modifier = Modifier,
    state: LeanbackToastState = rememberLeanbackToastState(),
) {
    Popup(
        alignment = Alignment.BottomCenter,
        offset = IntOffset(0, with(LocalDensity.current) { -28.dp.toPx().toInt() }),
    ) {
        AnimatedVisibility(
            visible = state.visible,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it / 4 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 4 }),
            modifier = modifier,
        ) {
            LeanbackToastItem(property = state.current)
        }
    }
}

@Composable
fun LeanbackToastItem(
    modifier: Modifier = Modifier,
    property: LeanbackToastProperty = LeanbackToastProperty(),
) {
    Box(
        modifier = modifier
            .sizeIn(maxWidth = 556.dp)
            .background(
                color = Color(0xFFFDDD0E).copy(alpha = 0.92f), // 主题黄色，92% 不透明度
                shape = MaterialTheme.shapes.medium
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LeanbackToastContentIcon(
                imageVector = Icons.Outlined.Info,
                showIcon = true,
                iconColor = Color.Black,
                iconContainerColors = Color.White.copy(alpha = 0.9f),
            )

            androidx.tv.material3.Text(
                property.message,
                color = Color.Black // 黑色文字
            )
        }
    }
}

@Composable
private fun LeanbackToastContentIcon(
    modifier: Modifier = Modifier,
    imageVector: ImageVector,
    showIcon: Boolean,
    iconColor: Color,
    iconContainerColors: Color,
) {
    if (showIcon) {
        Box(
            modifier = modifier
                .background(iconContainerColors, CircleShape)
                .padding(8.dp),
        ) {
            Icon(
                imageVector = imageVector,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Preview(device = "id:Android TV (720p)", showBackground = true)
@Composable
private fun LeanbackToastScreenAnimationPreview() {
    LeanbackTheme {
        val state = rememberLeanbackToastState()

        LaunchedEffect(Unit) {
            while (true) {
                state.showToast("新版本: v1.2.2")
                delay(1000)
                state.showToast("新版本: v9.9.9")
                delay(5000)
            }
        }

        LeanbackToastScreen(state = state)
    }
}

@Preview(showBackground = true)
@Composable
private fun LeanbackToastScreenPreview() {
    LeanbackTheme {
        LeanbackToastItem(
            modifier = Modifier.padding(16.dp),
            property = LeanbackToastProperty(message = "新版本: v1.2.2"),
        )
    }
}
