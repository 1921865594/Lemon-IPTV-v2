package top.yogiczy.mytv.data.repositories.git.parser

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yogiczy.mytv.data.entities.GitRelease
import top.yogiczy.mytv.ui.utils.SP
import top.yogiczy.mytv.utils.AppArchitecture

class GithubGitReleaseParser : GitReleaseParser {
    override fun isSupport(url: String): Boolean =
        url.contains("github.com", ignoreCase = true)

    override suspend fun parse(data: String): GitRelease {
        val json = Json.parseToJsonElement(data).jsonObject
        val assets = json["assets"]?.jsonArray
            ?: throw IllegalArgumentException("GitHub Release 未提供下载附件")

        // 必须使用当前 APK 进程的 ABI，不能仅使用设备首选 ABI，
        // 否则 64 位系统上运行的 32 位进程可能下载到不兼容的 APK。
        val currentAbi = AppArchitecture.currentArmAbi()
        val expectedSuffix = GithubApkAssetMatcher.expectedSuffix(currentAbi)
        val apkAsset = assets.firstOrNull { asset ->
            val name = runCatching {
                asset.jsonObject["name"]?.jsonPrimitive?.content
            }.getOrNull().orEmpty()
            GithubApkAssetMatcher.matches(name, currentAbi)
        } ?: run {
            val availableApks = assets.mapNotNull { asset ->
                runCatching { asset.jsonObject["name"]?.jsonPrimitive?.content }.getOrNull()
            }.filter { it.endsWith(".apk", ignoreCase = true) }
            throw IllegalArgumentException(
                "最新 Release 没有当前设备所需的 $currentAbi APK（文件名应以 $expectedSuffix 结尾）。" +
                    "当前 Release 中的 APK：${availableApks.joinToString().ifBlank { "无" }}"
            )
        }

        val asset = apkAsset.jsonObject
        val assetName = asset["name"]?.jsonPrimitive?.content
            ?: throw IllegalArgumentException("GitHub $currentAbi APK 附件缺少文件名")
        val assetUrl = asset["browser_download_url"]?.jsonPrimitive?.content
            ?: throw IllegalArgumentException("GitHub $currentAbi APK 附件缺少下载地址")

        val tagName = json["tag_name"]?.jsonPrimitive?.content.orEmpty()
        val releaseName = runCatching { json["name"]?.jsonPrimitive?.content }
            .getOrNull().orEmpty()
        // v1.2 是合法的版本标签；不要从仓库名或提交信息中误提取版本号。
        val version = GithubApkAssetMatcher.extractVersion(
            tagName = tagName,
            releaseName = releaseName,
            assetName = assetName,
        ) ?: throw IllegalArgumentException(
            "无法从 GitHub Release 标签、标题或 APK 文件名中识别版本号：" +
                listOf(tagName, releaseName, assetName).filter { it.isNotBlank() }.joinToString(" / ")
        )

        val description = runCatching { json["body"]?.jsonPrimitive?.content }
            .getOrNull().orEmpty()

        android.util.Log.i(
            "GithubGitReleaseParser",
            "Release=$tagName，版本=$version，当前应用 ABI=$currentAbi，选中更新文件=$assetName"
        )

        return GitRelease(
            version = version,
            downloadUrl = assetUrl,
            description = description,
        )
    }
}
