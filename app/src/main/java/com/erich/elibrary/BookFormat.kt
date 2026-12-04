package com.erich.elibrary

/** One piece of a book: a chapter-style heading or an ordinary paragraph. */
data class Block(val heading: Boolean, val text: String)

/**
 * Shared by the reader and the PDF builder, so both show the same copy. The API marks
 * headings with a leading "# " (the same rule the website uses).
 */
object BookFormat {

    private val titleSplit = Regex("""\s*[:;]\s+""")

    /** "A Carol in Prose; Being a Ghost Story" -> ("A Carol in Prose", "Being a Ghost Story"). */
    fun splitTitle(full: String): Pair<String, String> {
        val m = titleSplit.find(full)
        if (m == null || m.range.first < 3) return full.trim() to ""
        return full.substring(0, m.range.first).trim() to full.substring(m.range.last + 1).trim()
    }

    fun shortTitle(full: String): String = splitTitle(full).first

    fun blocks(text: String): List<Block> =
        text.split("\n\n")
            .filter { it.isNotBlank() }
            .map { if (it.startsWith("# ")) Block(true, it.removePrefix("# ")) else Block(false, it) }

    fun fileName(title: String): String {
        val base = shortTitle(title)
            .replace(Regex("[^\\p{L}\\p{N} _-]"), "")
            .trim()
            .replace(Regex("\\s+"), " ")
            .take(60)
        return (base.ifBlank { "book" }) + ".pdf"
    }
}
