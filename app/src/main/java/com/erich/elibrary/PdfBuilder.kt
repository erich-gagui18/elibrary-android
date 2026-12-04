package com.erich.elibrary

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.StaticLayout
import android.text.TextPaint
import java.io.OutputStream

/**
 * Draws a book as an A5 PDF with the phone's own PdfDocument (no extra library), from the same
 * text the reader shows: a title page, centered chapter headings, paragraphs and page numbers.
 */
object PdfBuilder {
    private const val W = 420 // A5 in points
    private const val H = 595
    private const val MX = 46f
    private const val TOP = 54f
    private const val BOTTOM = 58f

    fun write(title: String, author: String, text: String, out: OutputStream) {
        val doc = PdfDocument()
        val usable = (W - MX * 2).toInt()

        fun paint(size: Float, style: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SERIF, style)
            textSize = size
            color = Color.BLACK
        }
        val body = paint(11f, Typeface.NORMAL)
        val heading = paint(15f, Typeface.BOLD)
        val big = paint(24f, Typeface.BOLD)
        val subP = paint(13f, Typeface.ITALIC)
        val authorP = paint(15f, Typeface.NORMAL)
        val small = paint(8f, Typeface.NORMAL)
        val number = paint(9f, Typeface.NORMAL)

        /** The lines a paragraph wraps into at the usable width. */
        fun lines(t: String, p: TextPaint): List<String> {
            if (t.isEmpty()) return emptyList()
            val layout = StaticLayout.Builder.obtain(t, 0, t.length, p, usable).setIncludePad(false).build()
            return (0 until layout.lineCount).map { i ->
                t.substring(layout.getLineStart(i), layout.getLineEnd(i)).trimEnd()
            }
        }

        var pageNo = 0
        var page: PdfDocument.Page? = null
        var y = 0f

        fun finishPage() {
            val pg = page ?: return
            if (pageNo > 1) { // the title page has no number
                val label = (pageNo - 1).toString()
                pg.canvas.drawText(label, (W - number.measureText(label)) / 2f, H - 28f, number)
            }
            doc.finishPage(pg)
        }

        fun newPage() {
            finishPage()
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            y = TOP
        }

        fun centered(t: String, p: TextPaint, step: Float) {
            for (l in lines(t, p)) {
                page!!.canvas.drawText(l, (W - p.measureText(l)) / 2f, y, p)
                y += step
            }
        }

        // ---- Title page ----
        val (main, sub) = BookFormat.splitTitle(title)
        newPage()
        y = 170f
        centered(main, big, 30f)
        if (sub.isNotEmpty()) {
            y += 6f
            centered(sub, subP, 18f)
        }
        y += 22f
        centered(author, authorP, 20f)
        val credit = "Text from Project Gutenberg (gutenberg.org). Public domain in the United States."
        page!!.canvas.drawText(credit, (W - small.measureText(credit)) / 2f, H - 40f, small)

        // ---- Body ----
        newPage()
        for (b in BookFormat.blocks(text)) {
            if (b.heading) {
                val ls = lines(b.text, heading)
                if (y > TOP && y + ls.size * 20f + 70f > H - BOTTOM) {
                    newPage() // keep a heading together with the text after it
                } else if (y > TOP) {
                    y += 14f
                }
                for (l in ls) {
                    page!!.canvas.drawText(l, (W - heading.measureText(l)) / 2f, y, heading)
                    y += 20f
                }
                y += 8f
            } else {
                for (l in lines(b.text, body)) {
                    if (y > H - BOTTOM) newPage()
                    page!!.canvas.drawText(l, MX, y, body)
                    y += 15.5f
                }
                y += 5f
            }
        }

        finishPage()
        doc.writeTo(out)
        doc.close()
    }
}
