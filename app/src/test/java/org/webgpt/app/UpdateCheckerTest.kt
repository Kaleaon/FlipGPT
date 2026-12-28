package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.webgpt.app.webview.UpdateChecker

/**
 * Self-update selection logic (Joe, Dec 24, 2026). The download,
 * signature verification and installer hand-off need a real device;
 * which asset counts as the update and which version is newer are
 * pure and covered here.
 */
class UpdateCheckerTest {

    @Test
    fun releaseApkWinsOverOtherAssets() {
        assertEquals(
            "app-release.apk",
            UpdateChecker.chooseApkAssetName(
                listOf("notes.txt", "flipgpt.apk", "app-release.apk")
            ),
        )
    }

    @Test
    fun flipGptNamedApkBeatsGenericApk() {
        assertEquals(
            "FlipGPT-1.1.0.apk",
            UpdateChecker.chooseApkAssetName(listOf("other.apk", "FlipGPT-1.1.0.apk")),
        )
    }

    @Test
    fun anyApkIsAcceptedAndNonApkIsNot() {
        assertEquals("build.apk", UpdateChecker.chooseApkAssetName(listOf("build.apk")))
        assertNull(UpdateChecker.chooseApkAssetName(listOf("notes.txt", "source.zip")))
        assertNull(UpdateChecker.chooseApkAssetName(emptyList()))
    }

    @Test
    fun ciStampedVersionComparesAsItsBaseVersion() {
        // Actions builds stamp run + short commit into the version
        // name (see app/build.gradle); that identity suffix must not
        // make the installed build look newer or older than the
        // release it came from.
        assertTrue(
            UpdateChecker.compareVersions("v1.1.0", "1.1.0-ci123.abcdef0") == 0
        )
        assertTrue(
            UpdateChecker.compareVersions("v1.2.0", "1.1.0-ci123.abcdef0") > 0
        )
    }

    @Test
    fun newerVersionComparesGreater() {
        assertTrue(UpdateChecker.compareVersions("v1.1.0", "1.0.0") > 0)
        assertTrue(UpdateChecker.compareVersions("1.0.0", "1.0.0") == 0)
        assertTrue(UpdateChecker.compareVersions("1.0.0", "v1.0.1") < 0)
    }
}
