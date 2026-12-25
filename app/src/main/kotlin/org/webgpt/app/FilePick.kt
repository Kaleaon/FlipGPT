package org.webgpt.app

/**
 * What the system file picker should offer for one page file input.
 *
 * The page says what it takes (accept types, single or multiple, camera
 * capture); ignoring that meant every attach opened an unfiltered
 * multi-select picker and asked for the camera permission first, even
 * for a document. On a keypad that is extra dialogs to step through
 * and a list full of files the page will refuse.
 */
internal object FilePick {

    data class Plan(
        val mimeTypes: List<String>,
        val allowMultiple: Boolean,
        val offerCamera: Boolean,
    ) {
        /** True when every accepted type is an image. */
        val imagesOnly: Boolean =
            mimeTypes.isNotEmpty() && mimeTypes.all { it.startsWith("image/") }
    }

    // FileChooserParams.MODE_OPEN / MODE_OPEN_MULTIPLE, kept as plain
    // ints so this stays JVM-testable without the WebView classes.
    const val MODE_OPEN = 0
    const val MODE_OPEN_MULTIPLE = 1

    private val EXTENSION_TYPES = mapOf(
        "pdf" to "application/pdf",
        "txt" to "text/plain",
        "md" to "text/markdown",
        "csv" to "text/csv",
        "json" to "application/json",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "heic" to "image/heic",
        "mp3" to "audio/mpeg",
        "wav" to "audio/wav",
        "m4a" to "audio/mp4",
        "ogg" to "audio/ogg",
        "mp4" to "video/mp4",
        "mov" to "video/quicktime",
        "webm" to "video/webm",
        "zip" to "application/zip",
    )

    private val MIME = Regex("""[a-z0-9][a-z0-9!#$&^_.+-]*/(?:\*|[a-z0-9][a-z0-9!#$&^_.+-]*)""")

    fun plan(acceptTypes: Array<String>?, mode: Int, capture: Boolean): Plan {
        val types = mutableListOf<String>()
        for (raw in acceptTypes.orEmpty()) {
            // An accept entry can itself be a comma list, and may carry
            // parameters after a semicolon.
            for (part in raw.split(',')) {
                val entry = part.substringBefore(';').trim().lowercase()
                val mime = when {
                    entry.isEmpty() -> null
                    entry == "*" -> "*/*"
                    entry.startsWith(".") -> EXTENSION_TYPES[entry.drop(1)]
                    MIME.matches(entry) -> entry
                    else -> null
                }
                if (mime != null && mime !in types) types.add(mime)
            }
        }
        // Nothing usable (or an explicit anything) means no filter: an
        // empty filter would leave the picker with nothing to choose.
        val filtered = when {
            types.isEmpty() || "*/*" in types -> listOf("*/*")
            else -> types.filter { type ->
                // image/* already covers image/png; listing both only
                // confuses some pickers.
                val top = type.substringBefore('/')
                type.endsWith("/*") || "$top/*" !in types
            }
        }
        // The camera writes a JPEG, so only offer it when the page
        // would accept that photo. A document attach never sees the
        // camera entry or its permission prompt.
        val offerCamera = filtered.any {
            it == "*/*" || it == "image/*" || it == "image/jpeg"
        }
        return Plan(
            mimeTypes = filtered,
            allowMultiple = mode == MODE_OPEN_MULTIPLE,
            offerCamera = offerCamera,
        )
    }
}
