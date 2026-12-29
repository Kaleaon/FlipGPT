package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone downloads folder,
 * kept pure so it can be JVM-tested.
 *
 * Saved chats, images and files land in Download, but
 * nothing in the app led there: finding a saved chat meant
 * leaving FlipGPT and digging through a file manager on a
 * keypad. The downloads app is the first choice; phones
 * without one fall back to the system folder picker, where
 * Download can be chosen by hand.
 */
object DownloadsLink {

    /** DownloadManager.ACTION_VIEW_DOWNLOADS. */
    const val ACTION_VIEW_DOWNLOADS =
        "android.intent.action.VIEW_DOWNLOADS"

    /** Intent.ACTION_OPEN_DOCUMENT_TREE (API 21+). */
    const val ACTION_OPEN_DOCUMENT_TREE =
        "android.intent.action.OPEN_DOCUMENT_TREE"

    /**
     * Actions to try, in order. The folder picker needs
     * API 21; below that only the downloads app is tried.
     * FlipGPT itself needs API 21+, so both normally apply.
     */
    fun actions(sdkInt: Int): List<String> =
        if (sdkInt >= 21) {
            listOf(ACTION_VIEW_DOWNLOADS, ACTION_OPEN_DOCUMENT_TREE)
        } else {
            listOf(ACTION_VIEW_DOWNLOADS)
        }
}
