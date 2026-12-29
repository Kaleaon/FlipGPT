package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone storage settings,
 * kept pure so it can be JVM-tested.
 *
 * Saved chats, downloads and the page cache all land on a
 * small phone, and a full disk can stop a download or an
 * update cold. Checking what is taking the space, and
 * freeing some, meant leaving FlipGPT and digging through
 * the phone Settings app on a keypad. The internal storage
 * screen is the first choice; phones that do not offer it
 * fall back to the memory card screen, then the top of the
 * phone settings, where storage can still be reached.
 */
object StorageSettingsLink {

    /** Settings.ACTION_INTERNAL_STORAGE_SETTINGS. */
    const val ACTION_INTERNAL_STORAGE_SETTINGS =
        "android.settings.INTERNAL_STORAGE_SETTINGS"

    /** Settings.ACTION_MEMORY_CARD_SETTINGS. */
    const val ACTION_MEMORY_CARD_SETTINGS =
        "android.settings.MEMORY_CARD_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_INTERNAL_STORAGE_SETTINGS,
        ACTION_MEMORY_CARD_SETTINGS,
        ACTION_SETTINGS,
    )
}
