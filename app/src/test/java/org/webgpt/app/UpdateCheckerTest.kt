package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.webgpt.app.webview.UpdateChecker
import java.io.ByteArrayInputStream
import java.io.IOException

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
    fun cappedReadAcceptsUpToTheCap() {
        assertEquals(
            "",
            UpdateChecker.readCapped(ByteArrayInputStream(ByteArray(0)), 0),
        )
        assertEquals(
            "[]",
            UpdateChecker.readCapped(
                ByteArrayInputStream("[]".toByteArray(Charsets.UTF_8)), 2
            ),
        )
        // The cap counts bytes: one two-byte character needs two.
        assertEquals(
            "é",
            UpdateChecker.readCapped(
                ByteArrayInputStream("é".toByteArray(Charsets.UTF_8)), 2
            ),
        )
    }

    @Test
    fun cappedReadRefusesPastTheCap() {
        for ((body, cap) in listOf("[]" to 1, "é" to 1, "x" to 0)) {
            try {
                UpdateChecker.readCapped(
                    ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)), cap
                )
                fail("readCapped accepted ${body.length} chars at cap $cap")
            } catch (expected: IOException) {
                // Refused, as it must be.
            }
        }
    }

    @Test
    fun newerVersionComparesGreater() {
        assertTrue(UpdateChecker.compareVersions("v1.1.0", "1.0.0") > 0)
        assertTrue(UpdateChecker.compareVersions("1.0.0", "1.0.0") == 0)
        assertTrue(UpdateChecker.compareVersions("1.0.0", "v1.0.1") < 0)
    }
}
