package top.yogiczy.mytv.data.repositories.git

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import top.yogiczy.mytv.data.repositories.git.parser.GitReleaseParser
import top.yogiczy.mytv.utils.Loggable

class GitRepository : Loggable() {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    suspend fun latestRelease(url: String) = withContext(Dispatchers.IO) {
        log.d("获取最新发行版: $url")

        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "LemonTV-Android-Updater")
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val responseText = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = responseText.take(240).replace('\n', ' ')
                    throw IllegalStateException(
                        "GitHub 返回 HTTP ${response.code}" +
                            if (detail.isNotBlank()) ": $detail" else ""
                    )
                }

                if (responseText.isBlank() || !responseText.trimStart().startsWith("{")) {
                    throw IllegalStateException("GitHub 更新接口返回的不是 Release JSON 数据")
                }

                val parser = GitReleaseParser.instances.firstOrNull { it.isSupport(url) }
                    ?: throw IllegalArgumentException("不支持的发行版地址：$url")
                parser.parse(responseText)
            }
        } catch (ex: Exception) {
            log.e("获取最新发行版失败: ${ex.message}", ex)
            throw IllegalStateException("获取最新发行版失败：${ex.message ?: "网络请求异常"}", ex)
        }
    }
}
