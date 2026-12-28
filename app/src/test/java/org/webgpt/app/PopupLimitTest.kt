package org.webgpt.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the popup cap: the sign-in chain (and a nested popup or two)
 * always fits, a page looping window.open() is refused once the cap
 * is reached, and a nonsense count never opens anything.
 */
class PopupLimitTest {

    @Test
    fun signInChainAndNestedPopupsFit() {
        assertTrue(PopupLimit.canOpen(0))
        assertTrue(PopupLimit.canOpen(1))
        assertTrue(PopupLimit.canOpen(PopupLimit.MAX_POPUPS - 1))
    }

    @Test
    fun atAndPastTheCapIsRefused() {
        assertFalse(PopupLimit.canOpen(PopupLimit.MAX_POPUPS))
        assertFalse(PopupLimit.canOpen(PopupLimit.MAX_POPUPS + 10))
    }

    @Test
    fun negativeCountIsRefused() {
        assertFalse(PopupLimit.canOpen(-1))
    }

    @Test
    fun neverAttachedRoutedPopupIsRemovedWhateverTheAddress() {
        // A web address routed to the browser, and the hostless
        // mailto:/tel:/intent: shapes that used to leak the slot.
        assertTrue(PopupLimit.shouldRemoveRoutedPopup(attached = false, hasHost = true))
        assertTrue(PopupLimit.shouldRemoveRoutedPopup(attached = false, hasHost = false))
    }

    @Test
    fun onScreenPopupEndsForWebAddressButSurvivesHostlessHandoff() {
        assertTrue(PopupLimit.shouldRemoveRoutedPopup(attached = true, hasHost = true))
        assertFalse(PopupLimit.shouldRemoveRoutedPopup(attached = true, hasHost = false))
    }
}
