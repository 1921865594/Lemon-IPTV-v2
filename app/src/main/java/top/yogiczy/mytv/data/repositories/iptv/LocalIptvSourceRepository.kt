package top.yogiczy.mytv.data.repositories.iptv

import android.content.Context
import top.yogiczy.mytv.utils.Logger
import java.io.File
import java.nio.charset.Charset
import java.util.UUID

/**
 * 从设置网页上传的本地 IPTV 源。
 * 使用 local:// 标识，文件保存在 filesDir，避免 cache 被系统清理。
 */
object LocalIptvSourceRepository {
    private const val SCHEME_PREFIX = "local://"
    private const val DIRECTORY = "iptv_sources"
    const val MAX_SOURCE_BYTES = 20L * 1024L * 1024L
    private val log = Logger.create("LocalIptvSource")

    fun isLocalSource(source: String): Boolean =
        source.startsWith(SCHEME_PREFIX, ignoreCase = true)

    fun sourceUrl(fileName: String): String = SCHEME_PREFIX + fileName

    fun directory(context: Context): File = File(context.filesDir, DIRECTORY).apply { mkdirs() }

    fun fileFor(context: Context, sourceUrl: String): File? {
        if (!isLocalSource(sourceUrl)) return null
        val rawName = sourceUrl.substring(SCHEME_PREFIX.length).trim()
        if (rawName.isBlank() || rawName.contains('/') || rawName.contains('\\')) return null
        return File(directory(context), rawName).takeIf { it.isFile }
    }

    /** 保存上传流，返回应用内部 local:// URL。 */
    fun save(context: Context, originalName: String?, input: java.io.InputStream): String {
        val dir = directory(context)
        val extension = originalName?.substringAfterLast('.', "txt")
            ?.lowercase()
            ?.takeIf { it in setOf("m3u", "m3u8", "txt") }
            ?: throw IllegalArgumentException("仅支持 .m3u、.m3u8、.txt 文件")
        val safeStem = originalName
            ?.substringBeforeLast('.', "source")
            ?.replace(Regex("[^a-zA-Z0-9_-]+"), "_")
            ?.trim('_')
            ?.take(40)
            ?.ifBlank { "source" }
            ?: "source"
        val file = File(dir, "${safeStem}_${UUID.randomUUID().toString().take(8)}.$extension")
        val temp = File(dir, ".${file.name}.part")

        try {
            var total = 0L
            temp.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_SOURCE_BYTES) {
                        throw IllegalArgumentException("直播源文件不能超过 20 MB")
                    }
                    output.write(buffer, 0, read)
                }
                output.flush()
            }
            if (total <= 0L) throw IllegalArgumentException("直播源文件为空")
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
            log.i("已保存本地直播源: ${file.name}, ${file.length()} bytes")
            return sourceUrl(file.name)
        } catch (e: Exception) {
            temp.delete()
            file.delete()
            throw e
        } finally {
            runCatching { input.close() }
        }
    }

    fun read(context: Context, sourceUrl: String): String {
        val file = fileFor(context, sourceUrl)
            ?: throw IllegalArgumentException("本地直播源不存在或已被删除")
        val bytes = file.readBytes()
        val utf8 = bytes.toString(Charsets.UTF_8)
        val decoded = if (utf8.count { it == '\uFFFD' } > 3) {
            bytes.toString(Charset.forName("GB18030"))
        } else {
            utf8
        }
        return decoded.removePrefix("\uFEFF")
    }

    fun displayName(context: Context, sourceUrl: String): String? =
        fileFor(context, sourceUrl)?.name

    fun delete(context: Context, sourceUrl: String): Boolean =
        fileFor(context, sourceUrl)?.delete() ?: false
}
