package top.yogiczy.mytv

import android.content.Context
import java.io.File

/**
 * 应用全局变量
 */
object AppGlobal {
    /** 应用上下文：供本地直播源、缓存等后台仓库读取私有文件。 */
    lateinit var applicationContext: Context

    val isApplicationContextInitialized: Boolean
        get() = this::applicationContext.isInitialized

    /**
     * 缓存目录
     */
    lateinit var cacheDir: File

    /** 是否已由 Application/Activity 完成缓存目录初始化。 */
    val isCacheDirInitialized: Boolean
        get() = this::cacheDir.isInitialized
    
    /**
     * 从直播源中提取的 User-Agent（用于播放器智能降级）
     */
    var extractedUserAgent: String? = null
    
    /**
     * 从直播源 #EXT-X-APP 提取的 APP 名称（用于 EPG 请求时的 User-Agent）
     */
    var extractedAppName: String? = null
}