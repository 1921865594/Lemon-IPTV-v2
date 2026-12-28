package top.yogiczy.mytv.utils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/** 带进度回调的文件下载器。下载完成前始终写入临时文件，避免留下损坏的 APK。 */
object Downloader : Loggable() {
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.MINUTES)
            .followRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    suspend fun downloadTo(
        url: String,
        filePath: String,
        onProgressCb: ((Int) -> Unit)? = null,
    ) = withContext(Dispatchers.IO) {
        log.d("下载文件: $url")

        val target = File(filePath)
        val parent = target.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.exists()) {
            throw IllegalStateException("无法创建下载目录：${parent.absolutePath}")
        }

        val tempFile = File(target.parentFile, "${target.name}.part")
        tempFile.delete()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "LemonTV-Android-Updater")
            .header("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("下载服务器返回 HTTP ${response.code}")
                }

                val body = response.body
                    ?: throw IllegalStateException("下载服务器未返回文件内容")
                val contentLength = body.contentLength()
                var downloadedBytes = 0L
                var lastProgress = -1

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (count == 0) continue

                            output.write(buffer, 0, count)
                            downloadedBytes += count

                            // 部分代理会使用 chunked 传输，此时 contentLength 为 -1；
                            // 也有代理会错误地返回 0。未知长度时跳过百分比计算，避免除零。
                            if (contentLength > 0) {
                                val progress =
                                    (downloadedBytes * 100L / contentLength).toInt().coerceIn(0, 99)
                                if (progress != lastProgress) {
                                    lastProgress = progress
                                    onProgressCb?.invoke(progress)
                                }
                            }
                        }
                        output.flush()
                    }
                }

                if (downloadedBytes <= 0L || !tempFile.isFile || tempFile.length() <= 0L) {
                    throw IllegalStateException("下载结果为空文件")
                }
            }

            // GitHub 加速器偶尔会返回 HTML 错误页但 HTTP 状态仍为 200。
            // APK 本身是 ZIP 文件，先验证文件头，防止把错误网页交给系统安装器。
            val isZipApk = FileInputStream(tempFile).use { input ->
                val signature = ByteArray(4)
                val read = input.read(signature)
                read == 4 && signature[0] == 0x50.toByte() &&
                    signature[1] == 0x4B.toByte() &&
                    (signature[2] == 0x03.toByte() || signature[2] == 0x05.toByte() ||
                        signature[2] == 0x07.toByte())
            }
            if (!isZipApk) {
                throw IllegalStateException("下载内容不是有效 APK（可能是加速器错误页面）")
            }

            if (target.exists() && !target.delete()) {
                throw IllegalStateException("无法替换旧下载文件：${target.absolutePath}")
            }
            if (!tempFile.renameTo(target)) {
                tempFile.copyTo(target, overwrite = true)
                tempFile.delete()
            }

            onProgressCb?.invoke(100)
            log.i("下载完成：${target.absolutePath}，${target.length()} 字节")
        } catch (ex: Exception) {
            tempFile.delete()
            log.e("下载文件失败", ex)
            throw IllegalStateException("下载文件失败：${ex.message ?: "网络或文件错误"}", ex)
        }
    }
}
