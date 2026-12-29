package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickTileTest {

    @Test
    fun noTileBeforeAndroid7() {
        // Quick Settings tiles arrived in API 24; below that the
        // service is never bound and must never try to launch.
        assertEquals(
            QuickTile.Route.NONE,
            QuickTile.route(sdkInt = 21, locked = false),
        )
        assertEquals(
            QuickTile.Route.NONE,
            QuickTile.route(sdkInt = 23, locked = true),
        )
    }

    @Test
    fun directStartFromAndroid7To13() {
        // The Schok (SDK 27) lives in this band.
        assertEquals(
            QuickTile.Route.DIRECT,
            QuickTile.route(sdkInt = 24, locked = false),
        )
        assertEquals(
            QuickTile.Route.DIRECT,
            QuickTile.route(sdkInt = 27, locked = false),
        )
        assertEquals(
            QuickTile.Route.DIRECT,
            QuickTile.route(sdkInt = 33, locked = false),
        )
    }

    @Test
    fun pendingIntentFromAndroid14() {
        assertEquals(
            QuickTile.Route.PENDING,
            QuickTile.route(sdkInt = 34, locked = false),
        )
        assertEquals(
            QuickTile.Route.PENDING,
            QuickTile.route(sdkInt = 35, locked = false),
        )
    }

    @Test
    fun lockedPhoneUnlocksFirstOnEveryRoute() {
        // A tap on the lock screen must not open the signed-in
        // chat behind the keyguard.
        assertEquals(
            QuickTile.Route.UNLOCK_THEN_DIRECT,
            QuickTile.route(sdkInt = 27, locked = true),
        )
        assertEquals(
            QuickTile.Route.UNLOCK_THEN_PENDING,
            QuickTile.route(sdkInt = 34, locked = true),
        )
    }
}
