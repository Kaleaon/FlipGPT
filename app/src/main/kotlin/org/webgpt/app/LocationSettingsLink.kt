package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone location
 * settings, kept pure so it can be JVM-tested.
 *
 * A page can ask where the phone is, yet whether location
 * is on at all is a phone-wide switch, and changing it
 * meant digging through the phone Settings app on a
 * keypad. The location screen is the first choice; the
 * top of the phone settings is the fallback, where it
 * can still be reached.
 */
object LocationSettingsLink {

    /** Settings.ACTION_LOCATION_SOURCE_SETTINGS. */
    const val ACTION_LOCATION_SOURCE_SETTINGS =
        "android.settings.LOCATION_SOURCE_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_LOCATION_SOURCE_SETTINGS,
        ACTION_SETTINGS,
    )
}
