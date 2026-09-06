package top.yogiczy.lemonlnch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import top.yogiczy.lemonlnch.activities.LeanbackActivity
import top.yogiczy.lemonlnch.ui.utils.SP

/**
 * 开机自启动监听
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Intent.ACTION_BOOT_COMPLETED == intent.action) {
            runCatching {
            // 不再开机清空直播源缓存。首页应优先使用上次缓存，网络更新在后台进行。
            val sp: SharedPreferences = SP.getInstance(context)
            val bootLaunch = sp.getBoolean(SP.KEY.APP_BOOT_LAUNCH.name, false)

            if (bootLaunch) {
                context.startActivity(Intent(context, LeanbackActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
            }.onFailure {
                android.util.Log.e("BootReceiver", "开机启动应用失败，已忽略异常", it)
            }
        }
    }
}
