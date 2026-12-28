package top.yogiczy.mytv.data.repositories.git.parser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubApkAssetMatcherTest {
    @Test
    fun selectsArm64ReleaseAsset() {
        assertTrue(
            GithubApkAssetMatcher.matches(
                "v1.2_arm64-v8a_release.apk",
                "arm64-v8a",
            )
        )
        assertFalse(
            GithubApkAssetMatcher.matches(
                "v1.2_armeabi-v7a_release.apk",
                "arm64-v8a",
            )
        )
    }

    @Test
    fun selectsArmeabiV7aReleaseAsset() {
        assertTrue(
            GithubApkAssetMatcher.matches(
                "v1.2_armeabi-v7a_release.apk",
                "armeabi-v7a",
            )
        )
        assertFalse(
            GithubApkAssetMatcher.matches(
                "v1.2_arm64-v8a_release.apk",
                "armeabi-v7a",
            )
        )
    }

    @Test
    fun doesNotAcceptGenericOrWronglyNamedApks() {
        assertFalse(GithubApkAssetMatcher.matches("v1.2_release.apk", "arm64-v8a"))
        assertFalse(GithubApkAssetMatcher.matches("v1.2_arm64-v8a.apk", "arm64-v8a"))
        assertFalse(GithubApkAssetMatcher.matches("v1.2_universal_release.apk", "arm64-v8a"))
    }
}
