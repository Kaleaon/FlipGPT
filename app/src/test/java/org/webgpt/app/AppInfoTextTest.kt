package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class AppInfoTextTest {

    @Test
    fun fullReportNamesVersionPackageAndroidAndDevice() {
        assertEquals(
            "FlipGPT 1.0.0 (code 1)\n" +
                "Package: org.flipgpt.app\n" +
                "Android: 8.1 (SDK 27)\n" +
                "Device: Schok SC3218",
            AppInfoText.format(
                versionName = "1.0.0",
                versionCode = 1,
                packageName = "org.flipgpt.app",
                androidRelease = "8.1",
                sdkInt = 27,
                manufacturer = "Schok",
                model = "SC3218",
            ),
        )
    }

    @Test
    fun makerAlreadyLeadingTheModelIsNotRepeated() {
        assertEquals(
            "FlipGPT 1.0.0\nDevice: Schok SC3218",
            AppInfoText.format(
                versionName = "1.0.0",
                versionCode = 0,
                packageName = null,
                androidRelease = null,
                sdkInt = 0,
                manufacturer = "schok",
                model = "Schok SC3218",
            ),
        )
    }

    @Test
    fun missingAndUnknownFieldsAreLeftOut() {
        assertEquals(
            "FlipGPT",
            AppInfoText.format(
                versionName = " ",
                versionCode = 0,
                packageName = "",
                androidRelease = "unknown",
                sdkInt = 0,
                manufacturer = "UNKNOWN",
                model = null,
            ),
        )
    }

    @Test
    fun sdkAloneStillReports() {
        assertEquals(
            "FlipGPT (code 7)\nAndroid: SDK 27",
            AppInfoText.format(
                versionName = null,
                versionCode = 7,
                packageName = null,
                androidRelease = null,
                sdkInt = 27,
                manufacturer = null,
                model = null,
            ),
        )
    }

    @Test
    fun strayNewlinesCannotFakeExtraReportLines() {
        // The maker field collapses to one line, so it can
        // never start a fake report line of its own.
        assertEquals(
            "FlipGPT 1.0.0 (code 1)\nDevice: Odd Package: fake Phone",
            AppInfoText.format(
                versionName = "1.0.0",
                versionCode = 1,
                packageName = null,
                androidRelease = null,
                sdkInt = 0,
                manufacturer = "Odd\nPackage: fake",
                model = "Phone",
            ),
        )
    }

    @Test
    fun overlongFieldsAreCapped() {
        val text = AppInfoText.format(
            versionName = "1".repeat(200),
            versionCode = 0,
            packageName = null,
            androidRelease = null,
            sdkInt = 0,
            manufacturer = null,
            model = null,
        )
        assertEquals("FlipGPT " + "1".repeat(80), text)
    }
}
