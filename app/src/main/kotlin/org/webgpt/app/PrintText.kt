package org.webgpt.app

import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.FileOutputStream

/**
 * Prints plain text (a typed draft) through Android's print
 * screen, for paper or Save as PDF. The chat prints through the
 * WebView's own adapter; a draft is not on the page as a document,
 * so it is laid out here: wrapped to the paper width, paged by
 * line height (PrintChat.pageBreaks), drawn a page at a time.
 * Coordinates are PDF points (72 to the inch); margins are half
 * an inch and the text is 12-point, readable without zoom.
 */
internal class PrintTextAdapter(
    private val jobName: String,
    private val text: String,
) : PrintDocumentAdapter() {

    private var layout: StaticLayout? = null
    private var pageStarts: List<Int> = listOf(0)
    private var pageWidth = DEFAULT_WIDTH
    private var pageHeight = DEFAULT_HEIGHT

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes?,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback?,
        extras: Bundle?,
    ) {
        val media = newAttributes?.mediaSize
        pageWidth = media?.let { it.widthMils * POINTS_PER_INCH / 1000 }
            ?.takeIf { it > MARGIN * 2 } ?: DEFAULT_WIDTH
        pageHeight = media?.let { it.heightMils * POINTS_PER_INCH / 1000 }
            ?.takeIf { it > MARGIN * 2 } ?: DEFAULT_HEIGHT
        val paint = TextPaint().apply {
            color = Color.BLACK
            textSize = TEXT_SIZE
        }
        @Suppress("DEPRECATION")
        val laidOut = StaticLayout(
            text,
            paint,
            pageWidth - MARGIN * 2,
            Layout.Alignment.ALIGN_NORMAL,
            1.0f,
            0.0f,
            false,
        )
        layout = laidOut
        val heights = (0 until laidOut.lineCount).map { line ->
            laidOut.getLineBottom(line) - laidOut.getLineTop(line)
        }
        pageStarts = PrintChat.pageBreaks(heights, pageHeight - MARGIN * 2)
        val info = PrintDocumentInfo.Builder(jobName)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(pageStarts.size)
            .build()
        callback?.onLayoutFinished(info, true)
    }

    override fun onWrite(
        pages: Array<out PageRange>?,
        destination: ParcelFileDescriptor?,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback?,
    ) {
        val laidOut = layout
        if (laidOut == null || destination == null) {
            callback?.onWriteFailed(null)
            return
        }
        val document = PdfDocument()
        try {
            val written = mutableListOf<PageRange>()
            for (page in pageStarts.indices) {
                if (pages != null &&
                    pages.none { page in it.start..it.end }
                ) {
                    continue
                }
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onWriteCancelled()
                    return
                }
                val startLine = pageStarts[page]
                val endLine = if (page + 1 < pageStarts.size) {
                    pageStarts[page + 1] - 1
                } else {
                    laidOut.lineCount - 1
                }
                val info = PdfDocument.PageInfo.Builder(
                    pageWidth, pageHeight, page
                ).create()
                val pdfPage = document.startPage(info)
                val canvas = pdfPage.canvas
                canvas.save()
                // Clip to the last line on this page so the next
                // page's first line never peeks into the margin.
                val clipBottom = MARGIN +
                    (laidOut.getLineBottom(endLine) -
                        laidOut.getLineTop(startLine))
                canvas.clipRect(
                    MARGIN, MARGIN, pageWidth - MARGIN, clipBottom
                )
                canvas.translate(
                    MARGIN.toFloat(),
                    (MARGIN - laidOut.getLineTop(startLine)).toFloat(),
                )
                laidOut.draw(canvas)
                canvas.restore()
                document.finishPage(pdfPage)
                written.add(PageRange(page, page))
            }
            FileOutputStream(destination.fileDescriptor).use { out ->
                document.writeTo(out)
            }
            callback?.onWriteFinished(written.toTypedArray())
        } catch (t: Throwable) {
            callback?.onWriteFailed(t.message)
        } finally {
            document.close()
        }
    }

    private companion object {
        const val POINTS_PER_INCH = 72
        const val MARGIN = 36
        const val TEXT_SIZE = 12f
        const val DEFAULT_WIDTH = 612
        const val DEFAULT_HEIGHT = 792
    }
}
