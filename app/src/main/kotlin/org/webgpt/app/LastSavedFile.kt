package org.webgpt.app

/**
 * The most recent file FlipGPT saved into Download (a chat text file,
 * an image, a page download), remembered so the keypad menu can open
 * it again. A save otherwise ends with a toast and the file is only
 * reachable by leaving FlipGPT for a file manager — on a keypad phone
 * that hunt is the whole job.
 *
 * Pure pack/unpack for one prefs string: display name, MIME type and
 * location, tab-separated. The location is either a MediaStore
 * content:// address (Android 10+) or the plain file path below that.
 * Anything else — a web address, a relative path, junk from an older
 * or edited prefs value — is refused, so the menu can never be aimed
 * at something FlipGPT did not save.
 */
internal object LastSavedFile {

    data class Entry(val name: String, val mime: String, val location: String) {
        /** True when [location] is a MediaStore address, not a file path. */
        val isContentUri: Boolean get() = location.startsWith("content://")
    }

    private const val MAX_NAME_CHARS = 200
    private const val MAX_LOCATION_CHARS = 1_000
    private val MIME_SHAPE = Regex("[A-Za-z0-9!#&^_.+-]+/[A-Za-z0-9!#&^_.+-]+")

    /** A MIME type safe to hand an ACTION_VIEW intent, or null. */
    fun usableMime(mime: String?): String? {
        val clean = mime?.substringBefore(';')?.trim()?.lowercase()
        return clean?.takeIf { MIME_SHAPE.matches(it) }
    }

    fun pack(name: String, mime: String?, location: String): String? {
        val entry = entry(name, mime, location) ?: return null
        return listOf(entry.name, entry.mime, entry.location).joinToString("\t")
    }

    fun unpack(stored: String?): Entry? {
        if (stored.isNullOrBlank()) return null
        val parts = stored.split("\t")
        if (parts.size != 3) return null
        return entry(parts[0], parts[1], parts[2])
    }

    private fun entry(name: String, mime: String?, location: String): Entry? {
        val cleanName = name.replace(Regex("[\\t\\r\\n]+"), " ").trim()
            .take(MAX_NAME_CHARS)
        if (cleanName.isEmpty()) return null
        val cleanLocation = location.trim()
        if (cleanLocation.length > MAX_LOCATION_CHARS ||
            cleanLocation.any { it == '\t' || it == '\n' || it == '\r' } ||
            !(cleanLocation.startsWith("content://") ||
                (cleanLocation.startsWith("/") && !cleanLocation.contains("/../")))
        ) {
            return null
        }
        // An unknown type still opens: the opener guesses from the
        // file name, and only falls back to "any app" as a last resort.
        return Entry(cleanName, usableMime(mime) ?: "", cleanLocation)
    }
}
