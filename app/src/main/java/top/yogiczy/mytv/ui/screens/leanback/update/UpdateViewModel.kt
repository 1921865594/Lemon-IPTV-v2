package top.yogiczy.mytv.ui.screens.leanback.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import top.yogiczy.mytv.data.entities.GitRelease
import top.yogiczy.mytv.data.repositories.git.GitRepository
import top.yogiczy.mytv.data.utils.Constants
import top.yogiczy.mytv.ui.screens.leanback.toast.LeanbackToastProperty
import top.yogiczy.mytv.ui.screens.leanback.toast.LeanbackToastState
import top.yogiczy.mytv.ui.utils.GithubProxyAutoSelector
import top.yogiczy.mytv.ui.utils.HttpServer
import top.yogiczy.mytv.ui.utils.SP
import top.yogiczy.mytv.utils.Downloader
import top.yogiczy.mytv.utils.Logger
import top.yogiczy.mytv.utils.compareVersion
import java.io.File

class LeanBackUpdateViewModel : ViewModel() {
    private val log = Logger.create(javaClass.simpleName)

    private var _isChecking by mutableStateOf(false)
    val isChecking get() = _isChecking

    private var _checkCompleted by mutableStateOf(false)
    val checkCompleted get() = _checkCompleted

    private var _checkError by mutableStateOf<String?>(null)
    val checkError get() = _checkError

    private var _isUpdating by mutableStateOf(false)
    val isUpdating get() = _isUpdating

    private var _isUpdateAvailable by mutableStateOf(false)
    val isUpdateAvailable get() = _isUpdateAvailable

    private var _updateDownloaded by mutableStateOf(false)
    val updateDownloaded get() = _updateDownloaded

    private var _latestRelease by mutableStateOf(GitRelease())
    val latestRelease get() = _latestRelease

    var showDialog by mutableStateOf(false)

    /**
     * 检查 GitHub 最新正式发行版。
     * force=true 用于用户在设置页主动重试，避免一次失败后永久停留在初始状态。
     */
    suspend fun checkUpdate(currentVersion: String, force: Boolean = false) {
        if (_isChecking) return
        if (_checkCompleted && !force) return

        _isChecking = true
        _checkError = null
        try {
            val release = fetchLatestRelease()
            if (release.version.isBlank() || release.downloadUrl.isBlank()) {
                throw IllegalStateException("GitHub Release 信息不完整，缺少版本号或 APK 下载地址")
            }

            _latestRelease = release
            _isUpdateAvailable = release.version.compareVersion(currentVersion) > 0
            log.i(
                "更新检查完成：当前版本=$currentVersion，最新版本=${release.version}，" +
                    "是否有更新=$_isUpdateAvailable，下载地址=${release.downloadUrl}"
            )
        } catch (e: Exception) {
            _checkError = e.message ?: "未知错误"
            log.e("检查更新失败：$_checkError", e)
        } finally {
            _isChecking = false
            _checkCompleted = true
        }
    }

    private suspend fun fetchLatestRelease(): GitRelease {
        val apiUrl = Constants.GIT_RELEASE_LATEST_URL
        val attemptedUrls = linkedSetOf<String>()
        var lastError: Exception? = null

        // 先尝试用户当前使用的 GitHub 加速器，再尝试官方 API 直连。
        // 旧逻辑只请求加速器 URL：加速器不可用时即使 GitHub 直连可用也会检查失败。
        val initialUrls = buildList {
            if (SP.githubProxyEnabled) add(SP.wrapGithubUrl(apiUrl))
            add(apiUrl)
        }

        for (url in initialUrls.distinct()) {
            attemptedUrls += url
            try {
                return GitRepository().latestRelease(url)
            } catch (e: Exception) {
                lastError = e
                log.w("更新检查请求失败（${if (Constants.usesGithubProxy(url, SP.githubProxy)) "加速器" else "直连"}）：${e.message}")
            }
        }

        // 两种基础路径都失败时，自动测速并重选节点，再用新节点重试一次。
        if (SP.githubProxyEnabled) {
            runCatching {
                GithubProxyAutoSelector.ensureBestProxy(force = true, apply = true)
            }.onFailure { log.w("自动重选 GitHub 加速器失败：${it.message}") }
                .getOrNull()
                ?.best
                ?.let {
                    val retryUrl = SP.wrapGithubUrl(apiUrl)
                    if (attemptedUrls.add(retryUrl)) {
                        try {
                            return GitRepository().latestRelease(retryUrl)
                        } catch (e: Exception) {
                            lastError = e
                            log.w("重选加速器后检查更新仍失败：${e.message}")
                        }
                    }
                }
        }

        val detail = lastError?.message?.let { "（$it）" }.orEmpty()
        throw IllegalStateException("无法获取 GitHub 最新版本。请检查网络或更换加速器。$detail", lastError)
    }

    suspend fun downloadAndUpdate(latestFile: File) {
        if (!_isUpdateAvailable || _isUpdating) return

        _isUpdating = true
        _updateDownloaded = false
        LeanbackToastState.I.showToast(
            "开始下载更新",
            LeanbackToastProperty.Duration.Custom(10_000),
        )

        try {
            downloadApkWithProxyFallback(latestFile)

            log.i("APK 下载完成，文件路径: ${latestFile.absolutePath}，大小=${latestFile.length()} 字节")
            LeanbackToastState.I.showToast("下载完成，准备安装...")
            _updateDownloaded = true
        } catch (ex: Exception) {
            log.e("下载更新失败", ex)
            val message = ex.message ?: "未知错误"
            val msg = if (Constants.usesGithubProxy(_latestRelease.downloadUrl, SP.githubProxy)) {
                "下载更新失败：$message。可在设置中更换 GitHub 加速器：${HttpServer.serverUrl}"
            } else {
                "下载更新失败：$message"
            }
            LeanbackToastState.I.showToast(msg)
        } finally {
            _isUpdating = false
        }
    }

    private suspend fun downloadApkWithProxyFallback(latestFile: File) {
        val originalUrl = _latestRelease.downloadUrl.trim()
        if (originalUrl.isBlank()) throw IllegalStateException("APK 下载地址为空，请重新检查更新")

        val attemptedUrls = linkedSetOf<String>()
        val firstUrls = buildList {
            if (SP.githubProxyEnabled) add(SP.wrapGithubUrl(originalUrl))
            add(originalUrl)
        }.distinct()

        var lastError: Exception? = null
        for (url in firstUrls) {
            attemptedUrls += url
            try {
                _latestRelease = _latestRelease.copy(downloadUrl = url)
                Downloader.downloadTo(url, latestFile.path) { progress ->
                    LeanbackToastState.I.showToast(
                        "正在下载更新：$progress%",
                        LeanbackToastProperty.Duration.Custom(10_000),
                        "downloadProcess",
                    )
                }
                return
            } catch (e: Exception) {
                lastError = e
                log.w("更新下载地址请求失败（${if (Constants.usesGithubProxy(url, SP.githubProxy)) "加速器" else "直连"}）：${e.message}")
            }
        }

        if (SP.githubProxyEnabled) {
            val selected = runCatching {
                GithubProxyAutoSelector.ensureBestProxy(force = true, apply = true)
            }.onFailure { log.w("下载失败后自动测速加速器异常：${it.message}") }
                .getOrNull()

            if (selected?.best != null) {
                val retryUrl = SP.wrapGithubUrl(originalUrl)
                if (attemptedUrls.add(retryUrl)) {
                    LeanbackToastState.I.showToast("已切换 GitHub 加速器，正在重试下载…")
                    try {
                        _latestRelease = _latestRelease.copy(downloadUrl = retryUrl)
                        Downloader.downloadTo(retryUrl, latestFile.path) { progress ->
                            LeanbackToastState.I.showToast(
                                "正在下载更新：$progress%",
                                LeanbackToastProperty.Duration.Custom(10_000),
                                "downloadProcess",
                            )
                        }
                        return
                    } catch (e: Exception) {
                        lastError = e
                        log.e("重选加速器后 APK 下载仍失败", e)
                    }
                }
            }
        }

        throw IllegalStateException(
            "所有 APK 下载地址均失败。" + (lastError?.message?.let { "（$it）" } ?: ""),
            lastError,
        )
    }
}
