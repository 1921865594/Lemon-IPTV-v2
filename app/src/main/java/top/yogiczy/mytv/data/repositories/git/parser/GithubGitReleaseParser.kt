package top.yogiczy.mytv.data.repositories.git.parser

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yogiczy.mytv.data.entities.GitRelease
import top.yogiczy.mytv.ui.utils.SP
import top.yogiczy.mytv.utils.AppArchitecture

class GithubGitReleaseParser : GitReleaseParser {
    override fun isSupport(url: String): Boolean {
        return url.contains("github.com")
    }

    override suspend fun parse(data: String): GitRelease {
        val json = Json.parseToJsonElement(data).jsonObject
        val assets = json["assets"]?.jsonArray
            ?: throw IllegalArgumentException("GitHub Release 未提供下载附件")

        // 必须下载与当前运行进程相同 ABI 的 APK，禁止退回到其他架构或通用 APK。
        val currentAbi = AppArchitecture.currentArmAbi()
        val expectedSuffix = GithubApkAssetMatcher.expectedSuffix(currentAbi)
        val apkAsset = assets.firstOrNull { asset ->
            val item = asset.jsonObject
            val name = runCatching { item["name"]?.jsonPrimitive?.content }
                .getOrNull().orEmpty()
            GithubApkAssetMatcher.matches(name, currentAbi)
        } ?: run {
            val availableApks = assets.mapNotNull { asset ->
                runCatching { asset.jsonObject["name"]?.jsonPrimitive?.content }.getOrNull()
            }.filter { it.endsWith(".apk", ignoreCase = true) }
            throw IllegalArgumentException(
                "GitHub 最新发行版没有当前设备所需的 $currentAbi APK（期望文件名以 $expectedSuffix 结尾）。" +
                    "当前 Release 中的 APK：${availableApks.joinToString().ifBlank { "无" }}"
            )
        }

        val assetName = apkAsset.jsonObject["name"]?.jsonPrimitive?.content
            ?: throw IllegalArgumentException("GitHub $currentAbi APK 附件缺少文件名")
        val assetUrl = apkAsset.jsonObject["browser_download_url"]
            ?.jsonPrimitive?.content
            ?: throw IllegalArgumentException("GitHub $currentAbi APK 附件缺少下载地址")

        val tagName = json["tag_name"]?.jsonPrimitive?.content.orEmpty()
        val releaseName = runCatching { json["name"]?.jsonPrimitive?.content }
            .getOrNull().orEmpty()
        // 自定义仓库可能使用非 SemVer 的 tag（例如 Lemon-IPTV-v2），优先从 tag / Release 标题
        // 中提取 v1.2.3 这样的版本号，避免 substring(1) 把普通名称误当版本并导致解析崩溃。
        val versionPattern = Regex("""(?i)(?:^|[^a-z0-9])v?(\d+(?:\.\d+)+(?:-[0-9a-z][0-9a-z.-]*)?)""")
        val version = sequenceOf(tagName, releaseName)
            .mapNotNull { versionPattern.find(it)?.groupValues?.get(1) }
            .firstOrNull()
            ?: throw IllegalArgumentException(
                "无法从 GitHub Release 标签或标题中识别版本号：${tagName.ifBlank { releaseName }}"
            )

        val description = runCatching { json["body"]?.jsonPrimitive?.content }
            .getOrNull().orEmpty()

        return GitRelease(
            version = version,
            downloadUrl = SP.wrapGithubUrl(assetUrl),
            description = description,
        ).also {
            // 保留所选文件名到日志描述，方便排查 ABI 选择是否正确。
            android.util.Log.i("GithubGitReleaseParser", "当前应用 ABI=$currentAbi，选中更新文件=$assetName")
        }
    }
}
