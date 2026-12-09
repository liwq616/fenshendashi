package top.niunaijun.blackboxa.view.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionComparatorTest {

    @Test
    fun testSemanticComparison() {
        assertTrue(VersionComparator.isNewer("v4.0.1", "4.0.0"))
        assertTrue(VersionComparator.isNewer("4.1.0", "v4.0.9"))
        assertTrue(VersionComparator.isNewer("v0.4.19", "v0.4.10"))
        assertFalse(VersionComparator.isNewer("v4.0.0", "4.0.0"))
        assertFalse(VersionComparator.isNewer("v3.9.9", "4.0.0"))
        assertTrue(VersionComparator.isNewer("v4.0.1", "v4.0.1-beta.1"))
    }

    @Test
    fun testSelectBestApkForArm64() {
        val assets = listOf(
            GitHubUpdateManager.ReleaseAsset("BlackBox_4.0.1_armeabi-v7a-debug.apk", "https://example.com/v7a.apk", 100),
            GitHubUpdateManager.ReleaseAsset("BlackBox_4.0.1_universal-debug.apk", "https://example.com/uni.apk", 120),
            GitHubUpdateManager.ReleaseAsset("BlackBox_4.0.1_arm64-v8a-debug.apk", "https://example.com/arm64.apk", 110)
        )
        val picked = GitHubUpdateManager.selectBestApkAsset(assets, arrayOf("arm64-v8a", "armeabi-v7a"))
        assertEquals("BlackBox_4.0.1_arm64-v8a-debug.apk", picked?.name)
    }

    @Test
    fun testSelectFallbackUniversalApk() {
        val assets = listOf(
            GitHubUpdateManager.ReleaseAsset("BlackBox_4.0.1_universal-release.apk", "https://example.com/uni.apk", 120)
        )
        val picked = GitHubUpdateManager.selectBestApkAsset(assets, arrayOf("arm64-v8a"))
        assertEquals("BlackBox_4.0.1_universal-release.apk", picked?.name)
    }
}
