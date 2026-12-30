package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * memory-card (SD card) screen, kept
 * pure so it can be JVM-tested.
 *
 * Saved chats and downloads land in the
 * Download folder, so when the phone
 * runs low on room the memory card is
 * where space gets freed or moved to,
 * yet reaching that screen meant digging
 * through the phone Settings app on a
 * keypad. The memory-card screen is the
 * first choice; the wider internal
 * storage settings are next, and the top
 * of the phone settings is the last
 * fallback for phones that offer neither
 * directly.
 */
object MemoryCardSettingsLink {

    /** Settings.ACTION_MEMORY_CARD_SETTINGS. */
    const val ACTION_MEMORY_CARD_SETTINGS =
        "android.settings.MEMORY_CARD_SETTINGS"

    /** Settings.ACTION_INTERNAL_STORAGE_SETTINGS. */
    const val ACTION_INTERNAL_STORAGE_SETTINGS =
        "android.settings.INTERNAL_STORAGE_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_MEMORY_CARD_SETTINGS,
        ACTION_INTERNAL_STORAGE_SETTINGS,
        ACTION_SETTINGS,
    )
}
