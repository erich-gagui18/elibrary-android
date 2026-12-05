package com.erich.elibrary

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan

/**
 * A small Markdown reader for the assistant's answers: **bold**, *italic*, bullet and numbered
 * lists, headings and paragraphs. It only produces styled text, never anything executable.
 */
object Markdown {
    private val bold = Regex("""\*\*(.+?)\*\*""")
    private val italic = Regex("""\*([^*\s](?:[^*]*[^*\s])?)\*""")
    private val bullet = Regex("""^\s*[*\-\u2022]\s+(.*)$""")
    private val numbered = Regex("""^\s*(\d+)[.)]\s+(.*)$""")
    private val heading = Regex("""^#{1,6}\s+(.*)$""")
    private const val FLAGS = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE

    fun render(text: String, density: Float): CharSequence {
        val sb = SpannableStringBuilder()
        var first = true
        var gap = false
        var previousWasList = false

        for (raw in text.replace("\r", "").split("\n")) {
            val line = raw.trimEnd()
            if (line.isBlank()) {
                gap = true
                continue
            }
            val b = bullet.find(line)
            val n = numbered.find(line)
            val h = heading.find(line)
            val isList = b != null || n != null

            if (!first) {
                sb.append('\n')
                if (gap && !(previousWasList && isList)) {
                    // a blank line in the answer: a half-height spacer between paragraphs
                    val s = sb.length
                    sb.append('\n')
                    sb.setSpan(RelativeSizeSpan(0.5f), s, sb.length, FLAGS)
                }
            }
            first = false
            gap = false
            previousWasList = isList

            val start = sb.length
            when {
                b != null -> {
                    sb.append("\u2022  ")
                    inline(sb, b.groupValues[1])
                    sb.setSpan(LeadingMarginSpan.Standard(0, (18 * density).toInt()), start, sb.length, FLAGS)
                }
                n != null -> {
                    sb.append(n.groupValues[1]).append(".  ")
                    inline(sb, n.groupValues[2])
                    sb.setSpan(LeadingMarginSpan.Standard(0, (22 * density).toInt()), start, sb.length, FLAGS)
                }
                h != null -> {
                    inline(sb, h.groupValues[1])
                    sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, FLAGS)
                }
                else -> inline(sb, line.trim())
            }
        }
        return sb
    }

    private fun inline(sb: SpannableStringBuilder, text: String) {
        var last = 0
        for (m in bold.findAll(text)) {
            italics(sb, text.substring(last, m.range.first))
            val s = sb.length
            italics(sb, m.groupValues[1])
            sb.setSpan(StyleSpan(Typeface.BOLD), s, sb.length, FLAGS)
            last = m.range.last + 1
        }
        italics(sb, text.substring(last))
    }

    private fun italics(sb: SpannableStringBuilder, text: String) {
        var last = 0
        for (m in italic.findAll(text)) {
            sb.append(text.substring(last, m.range.first))
            val s = sb.length
            sb.append(m.groupValues[1])
            sb.setSpan(StyleSpan(Typeface.ITALIC), s, sb.length, FLAGS)
            last = m.range.last + 1
        }
        sb.append(text.substring(last))
    }
}

/**
 * The assistant's tools run on the server. Their internal names are never shown to people:
 * this turns them into a plain sentence (unknown names are left out).
 */
object ToolLabels {
    private val labels = mapOf(
        "search_books" to "Searched the catalog",
        "get_book_details" to "Looked up book details",
        "compare_books" to "Compared books",
        "list_categories" to "Checked the categories",
        "my_library" to "Looked at your library",
        "save_to_library" to "Prepared a save for you to confirm",
    )

    fun summary(names: List<String>): String =
        names.distinct().mapNotNull { labels[it] }.joinToString(" \u00B7 ")
}
