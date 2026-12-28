package top.yogiczy.mytv.data.repositories.git.parser

/** GitHub Release 中按当前应用 ABI 精确匹配安装包名称。 */
internal object GithubApkAssetMatcher {
    private val leadingVersionPattern = Regex("""(?i)^v?(\d+(?:\.\d+)+)(?:-|$)""")
    private val releaseVersionPattern = Regex(
        """(?i)(?:^|[^a-z0-9])v?(\d+(?:\.\d+)+(?:-[0-9a-z][0-9a-z.-]*)?)(?=$|[^a-z0-9.-])"""
    )

    fun expectedSuffix(abi: String): String {
        require(abi == "arm64-v8a" || abi == "armeabi-v7a") {
            "不支持的 Android APK ABI：$abi"
        }
        return "-$abi-release.apk"
    }

    fun matches(assetName: String, abi: String): Boolean =
        assetName.endsWith(expectedSuffix(abi), ignoreCase = true)

    /** 从 tag/title 中提取语义版本；文件名仅作为最后回退来源。 */
    fun extractVersion(tagName: String, releaseName: String, assetName: String): String? {
        sequenceOf(tagName, releaseName).forEach { text ->
            releaseVersionPattern.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return leadingVersionPattern.find(assetName)?.groupValues?.getOrNull(1)
    }
}
