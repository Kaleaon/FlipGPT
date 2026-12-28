package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins download file-name cleaning. The names are server-controlled and
 * land in the public Download folder — on the Schok (Android 8.1) as a
 * plain file under it — so cleaning must never throw on a hostile
 * header and never produce a name that escapes or hides in that folder.
 */
class FileNamesTest {

    @Test
    fun sanitizeKeepsOrdinaryNames() {
        assertEquals("report.pdf", FileNames.sanitize("report.pdf"))
        assertEquals("my notes (2).txt", FileNames.sanitize("  my notes (2).txt  "))
        assertEquals("archive.tar.gz", FileNames.sanitize("archive.tar.gz"))
    }

    @Test
    fun sanitizeNeutralizesPathsAndIllegalCharacters() {
        assertEquals("_.._etc_passwd", FileNames.sanitize("../../etc/passwd"))
        assertEquals("a_b_c.txt", FileNames.sanitize("a\\b/c.txt"))
        // FAT-style storage rejects these outright.
        assertEquals("12_30 _notes_.txt", FileNames.sanitize("12:30 <notes>.txt"))
        assertEquals("what_.txt", FileNames.sanitize("what?.txt"))
    }

    @Test
    fun sanitizeNeverYieldsADirectoryOrHiddenFile() {
        assertEquals("download", FileNames.sanitize("."))
        assertEquals("download", FileNames.sanitize(".."))
        assertEquals("download", FileNames.sanitize("..."))
        assertEquals("download", FileNames.sanitize(""))
        assertEquals("download", FileNames.sanitize("   "))
        assertEquals("hidden.txt", FileNames.sanitize(".hidden.txt"))
        assertEquals("report.pdf", FileNames.sanitize("report.pdf."))
        assertEquals("shared_file", FileNames.sanitizeShared(".."))
        assertEquals("photo.jpg", FileNames.sanitizeShared(".photo.jpg"))
    }

    @Test
    fun sanitizeDropsControlCharacters() {
        // A percent-decoded header can carry a NUL straight into the name.
        assertEquals("evil.txt", FileNames.sanitize("evil\u0000.txt"))
        assertEquals("ab.txt", FileNames.sanitize("a\u0007b\u007f.txt"))
    }

    @Test
    fun sanitizeCapsLengthKeepingAPlausibleExtension() {
        val capped = FileNames.sanitize("a".repeat(250) + ".pdf")
        assertEquals(200, capped.length)
        assertTrue(capped.endsWith(".pdf"))
        assertEquals(200, FileNames.sanitize("b".repeat(300)).length)
    }

    @Test
    fun sanitizeSurvivesAnExtensionLongerThanTheCap() {
        // The old cap subtracted the extension length from 200 and threw
        // on a name like this — a server could crash every such download.
        val name = "a." + "x".repeat(250)
        val capped = FileNames.sanitize(name)
        assertEquals(200, capped.length)
        assertTrue(capped.startsWith("a."))
    }

    @Test
    fun dispositionPlainForms() {
        assertEquals("x.pdf", FileNames.fromDisposition("attachment; filename=\"x.pdf\""))
        assertEquals("x.pdf", FileNames.fromDisposition("attachment; filename=x.pdf"))
        assertEquals(
            "x.pdf",
            FileNames.fromDisposition("attachment; filename=x.pdf; size=123"),
        )
        assertEquals(
            "a;b.pdf",
            FileNames.fromDisposition("attachment; filename=\"a;b.pdf\""),
        )
        assertEquals(
            "my file.pdf",
            FileNames.fromDisposition("attachment; filename=my%20file.pdf"),
        )
        // '+' is literal in a file name, not a space.
        assertEquals("a+b.pdf", FileNames.fromDisposition("attachment; filename=a+b.pdf"))
        assertNull(FileNames.fromDisposition("attachment"))
        assertNull(FileNames.fromDisposition(null))
        assertNull(FileNames.fromDisposition(""))
        // A different parameter that merely ends in "filename" is not one.
        assertNull(FileNames.fromDisposition("attachment; xfilename=evil.pdf"))
    }

    @Test
    fun dispositionExtendedForms() {
        assertEquals(
            "informe 2026.pdf",
            FileNames.fromDisposition("attachment; filename*=UTF-8''informe%202026.pdf"),
        )
        // The language tag between the quotes is part of the RFC 5987 form.
        assertEquals(
            "informe.pdf",
            FileNames.fromDisposition("attachment; filename*=UTF-8'es'informe.pdf"),
        )
        // Decoded in the charset the header names, not always UTF-8.
        assertEquals(
            "caf\u00e9.pdf",
            FileNames.fromDisposition("attachment; filename*=ISO-8859-1''caf%E9.pdf"),
        )
        // Extended wins over the plain token.
        assertEquals(
            "real.pdf",
            FileNames.fromDisposition(
                "attachment; filename=fallback.pdf; filename*=UTF-8''real.pdf",
            ),
        )
        // A malformed extended form falls back instead of giving up.
        assertEquals(
            "fallback.pdf",
            FileNames.fromDisposition(
                "attachment; filename*=UTF-8''bad%zz.pdf; filename=fallback.pdf",
            ),
        )
    }

    @Test
    fun dataUrlMimeIsNormalizedAndValidated() {
        assertEquals("image/png", FileNames.mimeOfDataUrl("data:image/png;base64,AAAA"))
        assertEquals("image/png", FileNames.mimeOfDataUrl("data:IMAGE/PNG;base64,AAAA"))
        assertEquals(
            "text/plain",
            FileNames.mimeOfDataUrl("data:text/plain;charset=utf-8,hello"),
        )
        assertEquals(FileNames.DEFAULT_MIME, FileNames.mimeOfDataUrl("data:;base64,AAAA"))
        assertEquals(FileNames.DEFAULT_MIME, FileNames.mimeOfDataUrl("data:,hello"))
        assertEquals(FileNames.DEFAULT_MIME, FileNames.mimeOfDataUrl("data:garbage,hello"))
        assertEquals(FileNames.DEFAULT_MIME, FileNames.mimeOfDataUrl("https://example.com/x"))
    }

    @Test
    fun extensionForKnownMimeTypes() {
        assertEquals("pdf", FileNames.extensionForMime("application/pdf"))
        assertEquals("jpg", FileNames.extensionForMime("image/jpeg; charset=binary"))
        assertEquals("md", FileNames.extensionForMime("TEXT/MARKDOWN"))
        assertNull(FileNames.extensionForMime(null))
    }

    @Test
    fun uniqueNameStepsAsideFromEarlierSaves() {
        // Free name is used as-is.
        assertEquals("report.pdf", FileNames.uniqueName("report.pdf") { false })
        // Counter goes before the extension, skipping taken counters.
        val taken = setOf("report.pdf", "report (1).pdf")
        assertEquals("report (2).pdf", FileNames.uniqueName("report.pdf") { it in taken })
        // No extension: counter at the end.
        assertEquals("download (1)", FileNames.uniqueName("download") { it == "download" })
        // A dot that is most of the name is not an extension.
        assertEquals(
            "a.verylongextensionname (1)",
            FileNames.uniqueName("a.verylongextensionname") { it == "a.verylongextensionname" },
        )
    }

    @Test
    fun uniqueCandidatesWalkTheSameNamesInOrder() {
        // The legacy Download claim loop walks these in order,
        // stepping over each name the storage layer refuses.
        assertEquals(
            listOf("report.pdf", "report (1).pdf", "report (2).pdf", "report (3).pdf"),
            FileNames.uniqueCandidates("report.pdf").take(4).toList(),
        )
        assertEquals(
            listOf("download", "download (1)", "download (2)"),
            FileNames.uniqueCandidates("download").take(3).toList(),
        )
        assertEquals(
            listOf("a.verylongextensionname", "a.verylongextensionname (1)"),
            FileNames.uniqueCandidates("a.verylongextensionname").take(2).toList(),
        )
    }

    @Test
    fun fromDownloadPrefersTheHeaderAndCleansIt() {
        assertEquals(
            "_evil.pdf",
            FileNames.fromDownload(
                "https://example.com/x",
                "attachment; filename=\"../evil.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "download",
            FileNames.fromDownload(null, "attachment; filename=\"..\"", null),
        )
    }
}
