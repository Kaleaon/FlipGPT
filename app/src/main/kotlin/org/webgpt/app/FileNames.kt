package org.webgpt.app

import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import java.net.URLDecoder
import java.util.Locale

/**
 * File-name helpers shared by downloads and shared files.
 *
 * Names here are server- or sender-controlled (Content-Disposition, page
 * download names, shared-file display names) and land in the public
 * Download folder — on Android 9 and below, which includes the Schok,
 * as a plain [java.io.File] under that folder. So cleaning must never
 * throw, never yield "." / ".." / a hidden dotfile, and never keep
 * characters the storage layer rejects. The pure parts avoid Android
 * calls (or guard them) so JVM tests can pin them.
 */
object FileNames {

    /** Generic type used when nothing better is known. */
    const val DEFAULT_MIME = "application/octet-stream"

    private const val MAX_NAME_LENGTH = 200

    /** Longest extension (dot included) worth preserving across the cap. */
    private const val MAX_EXTENSION_LENGTH = 16

    /** Path separators plus the characters FAT-style storage rejects. */
    private val UNSAFE_CHARS = Regex("[/\\\\:*?\"<>|]")

    /**
     * RFC 5987 form: filename*=UTF-8''informe%202026.pdf — the charset
     * and the optional language tag between the quotes are both part of
     * the form, and the value may itself be quoted.
     */
    private val DISPOSITION_EXTENDED = Regex(
        "(?:^|;)\\s*filename\\*\\s*=\\s*(?:([A-Za-z0-9!#&+\\-^_`|~.]+)'[^']*'|'')?" +
            "(?:\"([^\"]*)\"|([^;]*))",
        RegexOption.IGNORE_CASE,
    )

    /** Plain quoted form; a semicolon inside the quotes is part of the name. */
    private val DISPOSITION_QUOTED = Regex(
        "(?:^|;)\\s*filename\\s*=\\s*\"([^\"]*)\"",
        RegexOption.IGNORE_CASE,
    )

    /** Plain unquoted form: filename=x.pdf (trailing parameters allowed). */
    private val DISPOSITION_PLAIN = Regex(
        "(?:^|;)\\s*filename\\s*=\\s*(?:UTF-8'')?([^;]+)",
        RegexOption.IGNORE_CASE,
    )

    /** MimeTypeMap misses some of these (docx, md) on a number of devices. */
    private val MIME_EXTENSIONS = mapOf(
        "application/pdf" to "pdf",
        "application/msword" to "doc",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
        "text/markdown" to "md",
        "text/x-markdown" to "md",
        "text/plain" to "txt",
        "text/html" to "html",
        "text/csv" to "csv",
        "application/json" to "json",
        "image/png" to "png",
        "image/jpeg" to "jpg",
        "image/webp" to "webp",
        "image/gif" to "gif",
        "image/svg+xml" to "svg",
    )

    /**
     * Cleans [name] for the Download folder, or null when nothing usable
     * is left. Separators and storage-illegal characters become "_",
     * control characters (a NUL from a percent-decoded header included)
     * are dropped, leading dots go so the file is not hidden — "." and
     * ".." clean to nothing rather than naming a directory — and the
     * length is capped at 200, keeping a plausible extension. A name
     * whose "extension" is most of its length is truncated plainly
     * instead of computing a negative cut.
     */
    private fun clean(name: String): String? {
        var n = name.replace(UNSAFE_CHARS, "_")
            .filter { it.code >= 0x20 && it.code != 0x7f }
            .trim()
            .trimStart('.')
            .trimEnd('.', ' ')
        if (n.isEmpty()) return null
        if (n.length > MAX_NAME_LENGTH) {
            val dot = n.lastIndexOf('.')
            val ext = if (dot > 0) n.substring(dot) else ""
            n = if (ext.length in 2..MAX_EXTENSION_LENGTH) {
                val base = n.substring(0, MAX_NAME_LENGTH - ext.length)
                    .trimEnd('.', ' ')
                    .dropTrailingHighSurrogate()
                if (base.isEmpty()) return null
                base + ext
            } else {
                n.substring(0, MAX_NAME_LENGTH)
                    .trimEnd('.', ' ')
                    .dropTrailingHighSurrogate()
            }
        }
        return n.ifEmpty { null }
    }

    /** A cut between surrogate halves would leave a broken character. */
    private fun String.dropTrailingHighSurrogate(): String =
        if (isNotEmpty() && last().isHighSurrogate()) dropLast(1) else this

    /** [name] cleaned for the Download folder; "download" if nothing is left. */
    fun sanitize(name: String): String = clean(name) ?: "download"

    /** Sanitizes a provider-supplied display name for use inside the cache directory. */
    fun sanitizeShared(name: String): String = clean(name) ?: "shared_file"

    /**
     * The file name from a Content-Disposition header, or null if it has none.
     * RFC 5987 filename* wins over the plain token and is decoded in the
     * charset it names; a malformed extended form falls back to the plain
     * one instead of giving up. '+' is kept literal (URLDecoder would turn
     * it into a space).
     */
    fun fromDisposition(contentDisposition: String?): String? {
        if (contentDisposition.isNullOrEmpty()) return null

        DISPOSITION_EXTENDED.find(contentDisposition)?.let { match ->
            val charset = match.groupValues[1]
            val raw = match.groupValues[2].ifEmpty { match.groupValues[3] }.trim()
            decodePercent(raw, charsetFor(charset))?.let { return it }
        }
        DISPOSITION_QUOTED.find(contentDisposition)?.let { match ->
            val name = match.groupValues[1]
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
                .trim()
            decodePlain(name)?.let { return it }
        }
        DISPOSITION_PLAIN.find(contentDisposition)?.let { match ->
            val name = match.groupValues[1].trim().trim('"').trim()
            decodePlain(name)?.let { return it }
        }
        return null
    }

    /** Only the charsets servers actually label; anything else reads as UTF-8. */
    private fun charsetFor(label: String): String = when (label.lowercase(Locale.ROOT)) {
        "iso-8859-1", "latin1", "iso8859-1", "iso88591" -> "ISO-8859-1"
        else -> "UTF-8"
    }

    /** Percent-decodes [raw] in [charset]; null when the escapes are malformed. */
    private fun decodePercent(raw: String, charset: String): String? {
        if (raw.isEmpty()) return null
        return runCatching {
            URLDecoder.decode(raw.replace("+", "%2B"), charset)
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /** A plain token: percent-decoded only when it carries escapes. */
    private fun decodePlain(name: String): String? {
        if (name.isEmpty()) return null
        if (!name.contains('%')) return name
        return decodePercent(name, "UTF-8") ?: name
    }

    /** Best file name for a download: Content-Disposition first, then the URL and MIME type. */
    fun fromDownload(url: String?, contentDisposition: String?, mimeType: String?): String {
        val fromHeader = fromDisposition(contentDisposition)?.let(::sanitize)
        if (!fromHeader.isNullOrEmpty()) return fromHeader
        val guessed = runCatching {
            URLUtil.guessFileName(url, contentDisposition, mimeType)
        }.getOrNull()
        return sanitize(guessed ?: "download")
    }

    /**
     * The MIME type in the header of a data URL ("data:image/png;base64,..."),
     * lowercased, or [DEFAULT_MIME] when the header names no type. A header
     * without a "/" is a parameter or garbage, not a type, and callers
     * compare against lowercase prefixes such as "image/".
     */
    fun mimeOfDataUrl(dataUrl: String): String {
        if (!dataUrl.startsWith("data:", ignoreCase = true)) return DEFAULT_MIME
        val comma = dataUrl.indexOf(',').takeIf { it >= 0 } ?: dataUrl.length
        val header = dataUrl.substring("data:".length, comma)
            .substringBefore(';')
            .trim()
            .lowercase(Locale.ROOT)
        val slash = header.indexOf('/')
        return header.takeIf {
            slash > 0 && slash < header.length - 1 && header.none { c -> c.isWhitespace() }
        } ?: DEFAULT_MIME
    }

    /**
     * [name] itself when [taken] says it is free, else the first
     * "name (n).ext" that is. Below Android 10 a download is a plain
     * file and opening an existing name truncates the earlier save,
     * so a repeat download must step aside instead of destroying it
     * (MediaStore does this itself on newer versions). The counter
     * goes before a plausible extension, so "report.pdf" repeats as
     * "report (1).pdf"; a dot that is most of the name is not an
     * extension and the counter goes at the end.
     */
    fun uniqueName(name: String, taken: (String) -> Boolean): String =
        uniqueCandidates(name).first { !taken(it) }

    /**
     * [name], then "name (1).ext", "name (2).ext", ... without end.
     * The legacy Download path walks this list claiming each
     * candidate with an atomic create, instead of checking a name
     * free and opening it a moment later: two saves running at once
     * (SaveWorkGate allows two, and image saves run beside them)
     * could both see the same name free and then truncate and
     * interleave each other's file. A candidate the storage layer
     * refuses as already there — an earlier save, a folder, a
     * dangling link, a case-variant on case-insensitive storage —
     * is simply stepped over for the next one.
     */
    fun uniqueCandidates(name: String): Sequence<String> = sequence {
        yield(name)
        val dot = name.lastIndexOf('.')
        val ext = if (dot > 0) name.substring(dot) else ""
        val hasExtension = ext.length in 2..MAX_EXTENSION_LENGTH
        val stem = if (hasExtension) name.substring(0, dot) else name
        val suffix = if (hasExtension) ext else ""
        var n = 1
        while (true) {
            yield("$stem ($n)$suffix")
            n++
        }
    }

    /** File extension (without the dot) for [mime], or null if unknown. */
    fun extensionForMime(mime: String?): String? {
        if (mime == null) return null
        val type = mime.substringBefore(';').trim().lowercase(Locale.ROOT)
        return MIME_EXTENSIONS[type] ?: runCatching {
            MimeTypeMap.getSingleton().getExtensionFromMimeType(type)
        }.getOrNull()
    }
}
