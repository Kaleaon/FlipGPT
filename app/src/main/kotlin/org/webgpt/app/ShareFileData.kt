package org.webgpt.app

import java.util.Locale

/**
 * The rules for a file the page hands over as a data URL to share.
 * Plain Kotlin, so the rule can be checked without Android.
 *
 * Two things used to go wrong here. The decoded file landed in the
 * cache root under the page's own display name, which matches none
 * of [CacheFiles.PREFIXES], so the cache sweep never deleted it —
 * every shared image or file stayed on a storage-tight phone for
 * good, and sharing the same name twice overwrote the copy a
 * receiving app might still be reading. And the payload was decoded
 * whole with no size check, so a huge blob was loaded into memory
 * (twice: the base64 text and the bytes) before anything could say
 * no. A data URL that was not base64 at all was fed to the decoder
 * anyway and either threw or produced garbage.
 */
internal object ShareFileData {

    /**
     * Largest payload worth decoding for a share. Matches the
     * shared-file inject cap in ShareHandler: beyond this the
     * base64 text plus the decoded bytes are a real memory risk
     * on a low-end phone, and no share target wants it either.
     */
    const val MAX_BYTES = 50L * 1024 * 1024

    /** Why a data URL cannot be shared, or null when it can. */
    enum class Reject { NOT_A_DATA_URL, NOT_BASE64, EMPTY, TOO_LARGE }

    /**
     * The base64 payload of [dataUrl], or null when [reject] names
     * a reason. Only the `;base64` form is accepted — that is what
     * FileReader.readAsDataURL produces, and it is the only form
     * the decoder can read.
     */
    fun payload(dataUrl: String?): String? =
        if (reject(dataUrl) == null) dataUrl!!.substring(dataUrl.indexOf(',') + 1) else null

    /**
     * Why [dataUrl] cannot be decoded under a [maxBytes] ceiling,
     * or null when it can. Sharing keeps the [MAX_BYTES] default;
     * saving a blob export to Download passes the free-space limit
     * instead, because those exports legitimately run larger than
     * anything worth sharing — but they still may not take the
     * phone's last free bytes, and a payload that is not base64 or
     * holds nothing is refused either way. Pass [Long.MAX_VALUE]
     * to check the shape alone, before the free space is known.
     */
    fun reject(dataUrl: String?, maxBytes: Long = MAX_BYTES): Reject? {
        if (dataUrl == null || !dataUrl.startsWith("data:", ignoreCase = true)) {
            return Reject.NOT_A_DATA_URL
        }
        val comma = dataUrl.indexOf(',')
        if (comma < 0) return Reject.NOT_A_DATA_URL
        val header = dataUrl.substring("data:".length, comma)
        val isBase64 = header.split(';').any { it.trim().equals("base64", ignoreCase = true) }
        if (!isBase64) return Reject.NOT_BASE64
        val body = dataUrl.substring(comma + 1)
        if (body.isBlank() || decodedSize(body) == 0L) return Reject.EMPTY
        if (decodedSize(body) > maxBytes) return Reject.TOO_LARGE
        return null
    }

    /**
     * Bytes [base64] will decode to, estimated from its length
     * before anything is allocated: four characters carry three
     * bytes, minus trailing padding. Whitespace the decoder would
     * skip does not count.
     */
    fun decodedSize(base64: String): Long {
        var chars = 0L
        var padding = 0L
        for (c in base64) {
            if (c.isWhitespace()) continue
            chars++
            if (c == '=') padding++ else padding = 0
        }
        if (chars == 0L) return 0
        return maxOf(0L, chars * 3 / 4 - padding)
    }

    /**
     * Cache-root name for a shared file: the sweep prefix plus a
     * stamp, so the sweep deletes it once it is old enough and a
     * repeat share never overwrites the previous copy. The display
     * name stays readable after the stamp; the whole name is
     * capped so a long display name cannot push it past what the
     * filesystem accepts, keeping a plausible extension.
     */
    fun cacheName(displayName: String, stamp: Long): String {
        val prefix = "shared_file_${stamp}_"
        val room = MAX_NAME_LENGTH - prefix.length
        if (displayName.length <= room) return prefix + displayName
        val dot = displayName.lastIndexOf('.')
        val ext = if (dot > 0) displayName.substring(dot) else ""
        return if (ext.length in 2..MAX_EXTENSION_LENGTH) {
            prefix + displayName.substring(0, room - ext.length)
                .trimEnd('.', ' ')
                .dropTrailingHighSurrogate() + ext
        } else {
            prefix + displayName.substring(0, room)
                .trimEnd('.', ' ')
                .dropTrailingHighSurrogate()
        }
    }

    /** A cut between surrogate halves would leave a broken character. */
    private fun String.dropTrailingHighSurrogate(): String =
        if (isNotEmpty() && last().isHighSurrogate()) dropLast(1) else this

    private const val MAX_NAME_LENGTH = 180
    private const val MAX_EXTENSION_LENGTH = 16

    /**
     * A MIME type safe to put on a share intent: parameters
     * stripped, lowercased, and shaped like type/subtype with
     * token characters only. Anything else — a header fragment,
     * whitespace, a bare word — falls back to [fallback], which
     * the caller derives from the data URL itself.
     */
    fun normalizeMime(candidate: String?, fallback: String): String {
        val type = candidate?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        return if (type != null && MIME_SHAPE.matches(type)) type else fallback
    }

    private val MIME_SHAPE = Regex("[a-z0-9!#\$&^_.+\\-']+/[a-z0-9!#\$&^_.+\\-']+")
}
