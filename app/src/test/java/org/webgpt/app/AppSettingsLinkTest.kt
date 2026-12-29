package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppSettingsLinkTest {

    @Test
    fun flipGptPackageBuildsItsSettingsAddress() {
        assertEquals(
            "package:org.flipgpt.app",
            AppSettingsLink.packageUri("org.flipgpt.app"),
        )
    }

    @Test
    fun surroundingSpaceIsTrimmed() {
        assertEquals(
            "package:org.flipgpt.app",
            AppSettingsLink.packageUri("  org.flipgpt.app  "),
        )
    }

    @Test
    fun missingOrBlankPackageHasNoAddress() {
        assertNull(AppSettingsLink.packageUri(null))
        assertNull(AppSettingsLink.packageUri(""))
        assertNull(AppSettingsLink.packageUri("   "))
    }

    @Test
    fun singleSegmentIsNotAPackage() {
        assertNull(AppSettingsLink.packageUri("flipgpt"))
    }

    @Test
    fun schemesPathsAndSpacesAreRefused() {
        assertNull(AppSettingsLink.packageUri("package:org.flipgpt.app"))
        assertNull(AppSettingsLink.packageUri("org.flipgpt.app/Settings"))
        assertNull(AppSettingsLink.packageUri("org flipgpt app"))
        assertNull(AppSettingsLink.packageUri("org..flipgpt"))
        assertNull(AppSettingsLink.packageUri("1org.flipgpt.app"))
    }
}
