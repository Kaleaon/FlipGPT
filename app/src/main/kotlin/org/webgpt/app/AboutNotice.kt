package org.webgpt.app

/**
 * The About notice Settings can show, kept pure so it can
 * be JVM-tested.
 *
 * FlipGPT is a fork, and the credit, the licence and the
 * unofficial-client notice should be readable in the app
 * itself, not only in the README a phone user may never
 * see. The source links are copyable for the same reason
 * the version info is: typing a GitHub address on a
 * keypad, or reading one off a small screen, is exactly
 * the work this app exists to avoid.
 */
object AboutNotice {

    const val FLIPGPT_SOURCE = "https://github.com/Kaleaon/FlipGPT"
    const val UPSTREAM_SOURCE = "https://github.com/MrHuaweiFan/WebGPT"

    /** Shown in the About dialog in Settings. */
    fun dialogText(): String = listOf(
        "FlipGPT is a D-pad and feature-phone fork of " +
            "WebGPT by MrHuaweiFan, used under the MIT licence.",
        "It is an unofficial client: not made by, or " +
            "affiliated with, OpenAI. It loads ChatGPT in a WebView.",
        "FlipGPT source:\n$FLIPGPT_SOURCE",
        "WebGPT source:\n$UPSTREAM_SOURCE",
    ).joinToString("\n\n")

    /** Put on the clipboard by the dialog's copy button. */
    fun copyText(): String = listOf(
        "FlipGPT source: $FLIPGPT_SOURCE",
        "WebGPT source: $UPSTREAM_SOURCE",
    ).joinToString("\n")
}
