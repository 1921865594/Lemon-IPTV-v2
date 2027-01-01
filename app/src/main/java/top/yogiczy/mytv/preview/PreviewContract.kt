package top.yogiczy.mytv.preview

/**
 * Public cross-application preview contract used by TV-LemonLnch / com.lemonlnch.
 * Keep these action names and extras stable for existing clients.
 */
object PreviewContract {
    const val ACTION_PREVIEW_SERVICE = "com.tv.player.action.PREVIEW_SERVICE"
    const val ACTION_PREVIEW_PLAYER = "com.tv.player.action.PREVIEW_PLAYER"
    const val EXTRA_URL = "url"
    const val EXTRA_BOOTSTRAP_RETURN = "com.tv.player.extra.BOOTSTRAP_RETURN"

    const val SERVICE_PACKAGE = "com.lemoniptv.lite"
    const val SERVICE_CLASS = "top.yogiczy.mytv.preview.PreviewService"
    const val PLAYER_CLASS = "top.yogiczy.mytv.preview.PreviewPlayerActivity"

    const val STATE_IDLE = 0
    const val STATE_PLAYING = 1
    const val STATE_PAUSED = 2
    const val STATE_ERROR = 3
    const val STATE_LOADING = 4
}
