package top.yogiczy.mytv.data.repositories.git.parser

/** GitHub Release 中按当前应用 ABI 精确匹配安装包名称。 */
internal object GithubApkAssetMatcher {
    fun expectedSuffix(abi: String): String {
        require(abi == "arm64-v8a" || abi == "armeabi-v7a") {
            "不支持的 Android APK ABI：$abi"
        }
        return "_${abi}_release.apk"
    }

    fun matches(assetName: String, abi: String): Boolean =
        assetName.endsWith(expectedSuffix(abi), ignoreCase = true)
}
