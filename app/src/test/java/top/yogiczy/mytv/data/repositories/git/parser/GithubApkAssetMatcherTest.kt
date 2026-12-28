package top.yogiczy.mytv.data.repositories.git.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubApkAssetMatcherTest {
    @Test
    fun selectsArm64ReleaseAsset() {
        assertTrue(
            GithubApkAssetMatcher.matches(
                "v1.2-arm64-v8a-release.apk",
                "arm64-v8a",
            )
        )
        assertFalse(
            GithubApkAssetMatcher.matches(
                "v1.2-armeabi-v7a-release.apk",
                "arm64-v8a",
            )
        )
    }

    @Test
    fun selectsArmeabiV7aReleaseAsset() {
        assertTrue(
            GithubApkAssetMatcher.matches(
                "v1.2-armeabi-v7a-release.apk",
                "armeabi-v7a",
            )
        )
        assertFalse(
            GithubApkAssetMatcher.matches(
                "v1.2-arm64-v8a-release.apk",
                "armeabi-v7a",
            )
        )
    }

    @Test
    fun doesNotAcceptGenericOrWronglyNamedApks() {
        assertFalse(GithubApkAssetMatcher.matches("v1.2-release.apk", "arm64-v8a"))
        assertFalse(GithubApkAssetMatcher.matches("v1.2-arm64-v8a.apk", "arm64-v8a"))
        assertFalse(GithubApkAssetMatcher.matches("v1.2-universal-release.apk", "arm64-v8a"))
    }
    @Test
    fun extractsVersionFromReleaseTagAndAssetFallback() {
        assertEquals(
            "1.2",
            GithubApkAssetMatcher.extractVersion(
                tagName = "v1.2",
                releaseName = "Lemon IPTV v1.1 previous release",
                assetName = "v1.2-arm64-v8a-release.apk",
            ),
        )
        assertEquals(
            "1.2",
            GithubApkAssetMatcher.extractVersion(
                tagName = "Lemon-IPTV-v2_release",
                releaseName = "",
                assetName = "v1.2-armeabi-v7a-release.apk",
            ),
        )
    }

    @Test
    fun rejectsUnsupportedAbi() {
        val exception = runCatching {
            GithubApkAssetMatcher.expectedSuffix("x86")
        }.exceptionOrNull()
        assertTrue(exception is IllegalArgumentException)
    }

}
