package top.yogiczy.lemonlnch.ui.screens.leanback.settings



import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.ui.graphics.vector.ImageVector

enum class LeanbackSettingsCategories(
    val icon: ImageVector,
    val title: String
) {
    ABOUT(Icons.Default.Info, "关于"),
    APP(Icons.Default.Settings, "应用"),
    IPTV(Icons.Default.Menu, "直播源"),
    EPG(Icons.Default.Menu, "节目单"),
    UI(Icons.Default.Settings, "界面"),
    FAVORITE(Icons.Default.Star, "收藏"),
    UPDATE(Icons.Default.Refresh, "更新"),
    VIDEO_PLAYER(Icons.Default.PlayArrow, "播放器"),
    HTTP(Icons.Default.Info, "网络"),
    DEBUG(Icons.Default.Build, "调试"),
    LOG(Icons.Default.Menu, "日志"),
    MORE(Icons.Default.MoreVert, "更多设置"),
}
