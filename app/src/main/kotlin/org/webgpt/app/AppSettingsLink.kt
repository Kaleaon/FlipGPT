package org.webgpt.app

/**
 * The address of FlipGPT's page in the phone's own app
 * settings, kept pure so it can be JVM-tested.
 *
 * That page is where a refused camera, microphone or
 * storage permission can be granted after all: once the
 * user says no for good, Android stops asking, and nothing
 * inside FlipGPT can ask again. Finding the page by hand
 * means digging through the phone Settings app list on a
 * keypad, so FlipGPT Settings links straight to it.
 */
object AppSettingsLink {

    // An Android package name: dot-separated segments, each
    // starting with a letter. Anything else (blank, spaces,
    // a stray scheme or path) is not a package we may point
    // the phone settings at.
    private val PACKAGE_PATTERN =
        Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    /** "package:<name>" for a plausible package, else null. */
    fun packageUri(packageName: String?): String? {
        val name = packageName?.trim() ?: return null
        if (!PACKAGE_PATTERN.matches(name)) return null
        return "package:$name"
    }
}
