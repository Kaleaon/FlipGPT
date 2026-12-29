package org.webgpt.app

/**
 * The version-info text Settings can copy for a bug report,
 * kept pure so it can be JVM-tested.
 *
 * Typing a version number, Android release and phone model
 * off a small screen into a report is slow keypad work, and
 * a screenshot may not be possible (or wanted). This is the
 * whole of what gets copied: app version, package, Android
 * release and phone model. No chat, account or address is
 * ever part of it.
 */
object AppInfoText {

    // One field never needs more room than this; a longer
    // value is a broken report from the phone, not detail
    // worth pasting into a bug report.
    private const val MAX_FIELD = 80

    fun format(
        versionName: String?,
        versionCode: Long,
        packageName: String?,
        androidRelease: String?,
        sdkInt: Int,
        manufacturer: String?,
        model: String?,
    ): String {
        val lines = mutableListOf<String>()
        val version = clean(versionName)
        lines += when {
            version != null && versionCode > 0 ->
                "FlipGPT $version (code $versionCode)"
            version != null -> "FlipGPT $version"
            versionCode > 0 -> "FlipGPT (code $versionCode)"
            else -> "FlipGPT"
        }
        clean(packageName)?.let { lines += "Package: $it" }
        val release = clean(androidRelease)
        when {
            release != null && sdkInt > 0 ->
                lines += "Android: $release (SDK $sdkInt)"
            release != null -> lines += "Android: $release"
            sdkInt > 0 -> lines += "Android: SDK $sdkInt"
        }
        device(manufacturer, model)?.let { lines += "Device: $it" }
        return lines.joinToString("\n")
    }

    private fun device(manufacturer: String?, model: String?): String? {
        val maker = clean(manufacturer)
        val name = clean(model)
        return when {
            maker == null -> name
            name == null -> maker
            // Some phones already lead the model with the
            // maker; saying it twice helps nobody.
            name.startsWith(maker, ignoreCase = true) -> name
            else -> "$maker $name"
        }
    }

    /**
     * One tidy line, or null when there is nothing worth
     * reporting. Newlines and runs of space collapse, so a
     * stray value can never fake extra report lines.
     */
    private fun clean(value: String?): String? {
        val tidy = value
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(MAX_FIELD)
            ?.trim()
        if (tidy.isNullOrEmpty()) return null
        // Build.UNKNOWN, which several phones report for
        // fields they do not fill in.
        if (tidy.equals("unknown", ignoreCase = true)) return null
        return tidy
    }
}
