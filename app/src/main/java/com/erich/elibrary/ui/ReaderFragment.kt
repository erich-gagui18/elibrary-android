package com.erich.elibrary.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AlignmentSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.erich.elibrary.ApiClient
import com.erich.elibrary.Bookmark
import com.erich.elibrary.BookFormat
import com.erich.elibrary.BookmarkRequest
import com.erich.elibrary.Notifier
import com.erich.elibrary.R
import com.erich.elibrary.ReadPage
import com.erich.elibrary.Repo
import com.erich.elibrary.databinding.FragmentReaderBinding
import com.erich.elibrary.databinding.SheetReaderSettingsBinding
import com.erich.elibrary.errorMessage
import com.erich.elibrary.hideSkeleton
import com.erich.elibrary.showSkeleton
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Reads a book inside the app, one page at a time. The API fetches and cleans the text from
 * Project Gutenberg and caches it, so reading is not a download and does not use the limit.
 *
 * Readability: theme (white, sepia, dark), font, size, line spacing, margins, justified text and
 * a reading progress bar, all remembered on this phone. Members can bookmark pages (shared with
 * the website) and jump to any page by number.
 */
class ReaderFragment : Fragment(R.layout.fragment_reader) {

    private var _b: FragmentReaderBinding? = null
    private val b get() = _b!!

    private val bookId by lazy { requireArguments().getInt("bookId") }
    private val prefs by lazy { requireContext().getSharedPreferences("reader", Context.MODE_PRIVATE) }

    private var page = 1
    private var totalPages = 1
    private var failedTarget: Int? = null // set when a page failed to load; Next retries it
    private var currentText = ""
    private var marks: List<Bookmark> = emptyList()

    // How the page looks (saved on this phone)
    private var sizeSp = 18f
    private var theme = 0
    private var font = 0
    private var spacing = 1
    private var margin = 1
    private var justify = false
    private var keepOn = true

    private data class Look(val bg: Int, val fg: Int, val muted: Int, val line: Int)

    private val looks = listOf(
        Look(0xFFFFFFFF.toInt(), 0xFF1A1A1A.toInt(), 0xFF666666.toInt(), 0xFFE2E2E2.toInt()), // white
        Look(0xFFF4ECD8.toInt(), 0xFF3B2F1E.toInt(), 0xFF7A6A52.toInt(), 0xFFE0D5BC.toInt()), // sepia
        Look(0xFF121212.toInt(), 0xFFE6E1D8.toInt(), 0xFF9A968D.toInt(), 0xFF2A2A2A.toInt()), // dark
    )
    private val spacingValues = listOf(1.3f, 1.55f, 1.85f)
    private val marginDp = listOf(12, 22, 36)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentReaderBinding.bind(view)

        b.title.text = BookFormat.shortTitle(requireArguments().getString("title").orEmpty())
        val startPage = requireArguments().getInt("page", 0) // set when a bookmark opens the book
        page = savedInstanceState?.getInt("page")?.takeIf { it > 0 }
            ?: startPage.takeIf { it > 0 }
            ?: prefs.getInt("page_$bookId", 1)

        loadLook()
        b.body.breakStrategy = Layout.BREAK_STRATEGY_HIGH_QUALITY
        b.body.hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NORMAL
        applyLook()

        b.back.setOnClickListener { findNavController().popBackStack() }
        b.prev.setOnClickListener { if (page > 1) load(page - 1) }
        b.next.setOnClickListener {
            val retry = failedTarget
            if (retry != null) load(retry) else if (page < totalPages) load(page + 1)
        }
        b.pageLabel.setOnClickListener { askPage() }
        b.bookmarkBtn.setOnClickListener { toggleMark() }
        b.bookmarksBtn.setOnClickListener { showMarks() }
        b.aaBtn.setOnClickListener { showSettings() }

        // Bookmarks follow the account: reload them whenever someone logs in or out.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                Repo.user.collect { loadMarks() }
            }
        }

        load(page)
    }

    // ------------------------------------------------------------------ look

    private fun loadLook() {
        sizeSp = prefs.getFloat("size", 18f)
        theme = prefs.getInt("theme", 0).coerceIn(0, looks.lastIndex)
        font = prefs.getInt("font", 0).coerceIn(0, 1)
        spacing = prefs.getInt("spacing", 1).coerceIn(0, 2)
        margin = prefs.getInt("margin", 1).coerceIn(0, 2)
        justify = prefs.getBoolean("justify", false)
        keepOn = prefs.getBoolean("keepOn", true)
    }

    private fun saveLook() {
        prefs.edit()
            .putFloat("size", sizeSp).putInt("theme", theme).putInt("font", font)
            .putInt("spacing", spacing).putInt("margin", margin)
            .putBoolean("justify", justify).putBoolean("keepOn", keepOn)
            .apply()
    }

    private fun applyLook() {
        val v = _b ?: return
        val look = looks[theme]
        val density = resources.displayMetrics.density

        v.readerRoot.setBackgroundColor(look.bg)
        v.headerBar.setBackgroundColor(look.bg)
        v.footerBar.setBackgroundColor(look.bg)
        v.dividerTop.setBackgroundColor(look.line)
        v.dividerBottom.setBackgroundColor(look.line)
        listOf(v.back, v.bookmarkBtn, v.bookmarksBtn, v.aaBtn).forEach { it.setTextColor(look.fg) }
        v.title.setTextColor(look.fg)
        v.pageLabel.setTextColor(look.fg)
        v.status.setTextColor(look.muted)
        v.prev.setTextColor(look.fg)
        v.prev.strokeColor = ColorStateList.valueOf(look.muted)
        v.next.backgroundTintList = ColorStateList.valueOf(look.fg)
        v.next.setTextColor(look.bg)
        v.readProgress.progressTintList = ColorStateList.valueOf(look.fg)
        v.readProgress.progressBackgroundTintList = ColorStateList.valueOf(look.line)
        v.skeleton.root.setBackgroundColor(look.bg)

        v.body.setTextColor(look.fg)
        v.body.typeface = if (font == 0) Typeface.SERIF else Typeface.SANS_SERIF
        v.body.textSize = sizeSp
        v.body.setLineSpacing(0f, spacingValues[spacing])
        val side = (marginDp[margin] * density).toInt()
        val vertical = (20 * density).toInt()
        v.body.setPadding(side, vertical, side, vertical)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.body.justificationMode =
                if (justify) Layout.JUSTIFICATION_MODE_INTER_WORD else Layout.JUSTIFICATION_MODE_NONE
        }
        v.body.keepScreenOn = keepOn
    }

    private fun showSettings() {
        val dialog = BottomSheetDialog(requireContext())
        val s = SheetReaderSettingsBinding.inflate(layoutInflater)
        dialog.setContentView(s.root)

        s.sizeSlider.value = sizeSp.coerceIn(14f, 30f).toInt().toFloat()
        s.sizeSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                sizeSp = value
                applyLook()
                saveLook()
            }
        }
        choices(s.themeGroup, listOf("White", "Sepia", "Dark"), theme) { theme = it; applyLook(); saveLook() }
        choices(s.fontGroup, listOf("Serif", "Sans"), font) { font = it; applyLook(); saveLook() }
        choices(s.spacingGroup, listOf("Tight", "Normal", "Roomy"), spacing) { spacing = it; applyLook(); saveLook() }
        choices(s.marginGroup, listOf("Narrow", "Normal", "Wide"), margin) { margin = it; applyLook(); saveLook() }

        s.justifySwitch.isChecked = justify
        s.justifySwitch.setOnCheckedChangeListener { _, on -> justify = on; applyLook(); saveLook() }
        s.keepOnSwitch.isChecked = keepOn
        s.keepOnSwitch.setOnCheckedChangeListener { _, on -> keepOn = on; applyLook(); saveLook() }

        s.resetReading.setOnClickListener {
            sizeSp = 18f; theme = 0; font = 0; spacing = 1; margin = 1; justify = false; keepOn = true
            applyLook()
            saveLook()
            dialog.dismiss()
            Notifier.show("Reading settings reset.")
        }
        dialog.show()
    }

    private fun choices(group: ChipGroup, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        group.removeAllViews()
        labels.forEachIndexed { i, label ->
            val chip = layoutInflater.inflate(R.layout.chip_filter, group, false) as Chip
            chip.id = View.generateViewId()
            chip.text = label
            chip.isCheckable = true
            chip.isChecked = i == selected
            chip.setOnClickListener { onPick(i) }
            group.addView(chip)
        }
    }

    // ------------------------------------------------------------------ pages

    private fun load(target: Int) {
        b.status.isVisible = false
        b.skeleton.root.showSkeleton() // lines of placeholder text while the page loads
        b.prev.isEnabled = false
        b.next.isEnabled = false

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val p = ApiClient.api.readBook(bookId, target)
                val v = _b ?: return@launch
                failedTarget = null
                page = p.page
                totalPages = p.totalPages
                currentText = p.text
                prefs.edit().putInt("page_$bookId", page).apply()

                v.body.text = render(p)
                v.scroll.scrollTo(0, 0)
                v.status.isVisible = false
                v.skeleton.root.hideSkeleton()
                v.pageLabel.text = "Page $page of $totalPages  \u25BE"
                v.readProgress.max = totalPages
                v.readProgress.progress = page
                v.prev.isEnabled = page > 1
                v.next.isEnabled = page < totalPages
                updateMarkButtons()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failedTarget = target
                _b?.skeleton?.root?.hideSkeleton()
                showStatus(errorMessage(e) + "\n\nTap Next to retry.")
                _b?.next?.isEnabled = true
            }
        }
    }

    /** Tap "Page 3 of 40" to jump to any page. */
    private fun askPage() {
        val ctx = requireContext()
        val input = EditText(ctx).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "1 to $totalPages"
            setSingleLine()
        }
        val pad = (24 * resources.displayMetrics.density).toInt()
        val box = FrameLayout(ctx).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle("Go to page")
            .setMessage("This book has $totalPages pages.")
            .setView(box)
            .setPositiveButton("Go") { _, _ ->
                val n = input.text.toString().toIntOrNull()
                if (n == null || n !in 1..totalPages) {
                    Notifier.show("Enter a page from 1 to $totalPages.")
                } else {
                    load(n)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ------------------------------------------------------------------ bookmarks

    private fun loadMarks() {
        if (Repo.user.value == null) {
            marks = emptyList()
            updateMarkButtons()
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                marks = ApiClient.api.bookmarks(bookId)
                updateMarkButtons()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // bookmarks are optional: reading still works
            }
        }
    }

    private fun updateMarkButtons() {
        val v = _b ?: return
        v.bookmarkBtn.text = if (marks.any { it.page == page }) "\u2605" else "\u2606"
        v.bookmarksBtn.text = if (marks.isEmpty()) "Marks" else "Marks (${marks.size})"
    }

    /** A short quote from the page, so the bookmark list is readable. */
    private fun snippet(): String =
        BookFormat.blocks(currentText).firstOrNull { !it.heading }
            ?.text?.replace(Regex("\\s+"), " ")?.take(90).orEmpty()

    private fun toggleMark() {
        if (Repo.user.value == null) {
            Notifier.show("Log in to save bookmarks that sync with the website.")
            return
        }
        val existing = marks.firstOrNull { it.page == page }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                if (existing != null) {
                    ApiClient.api.deleteBookmark(existing.id)
                    marks = marks - existing
                    Notifier.show("Bookmark removed.")
                } else {
                    val m = ApiClient.api.addBookmark(bookId, BookmarkRequest(page, snippet()))
                    marks = (marks + m).sortedBy { it.page }
                    Notifier.show("Bookmarked page ${m.page}.")
                }
                updateMarkButtons()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Notifier.show(errorMessage(e))
            }
        }
    }

    private fun showMarks() {
        if (Repo.user.value == null) {
            Notifier.show("Log in to see your bookmarks. They sync with the website.")
            return
        }
        if (marks.isEmpty()) {
            Notifier.show("No bookmarks in this book yet. Tap the star to add one.")
            return
        }
        val labels = marks.map { m ->
            "Page ${m.page}" + (m.label?.takeIf { it.isNotBlank() }?.let { "  \u00B7  $it" } ?: "")
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Bookmarks")
            .setItems(labels.toTypedArray()) { _, i -> markActions(marks[i]) }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun markActions(m: Bookmark) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Page ${m.page}")
            .setMessage(m.label?.takeIf { it.isNotBlank() })
            .setPositiveButton("Go to page") { _, _ -> load(m.page) }
            .setNegativeButton("Remove") { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        ApiClient.api.deleteBookmark(m.id)
                        marks = marks - m
                        updateMarkButtons()
                        Notifier.show("Bookmark removed.")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Notifier.show(errorMessage(e))
                    }
                }
            }
            .setNeutralButton("Cancel", null)
            .show()
    }

    // ------------------------------------------------------------------ text

    /** Same copy as the PDF: a title block on page 1, centered chapter headings, then paragraphs. */
    private fun render(p: ReadPage): CharSequence {
        val sb = SpannableStringBuilder()
        val flag = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE

        // A half-height line between paragraphs reads more like a book than a full blank line.
        fun spacer(scale: Float) {
            val s = sb.length
            sb.append('\n')
            sb.setSpan(RelativeSizeSpan(scale), s, sb.length, flag)
        }

        fun add(text: String, size: Float, style: Int, center: Boolean, after: Float) {
            val start = sb.length
            sb.append(text)
            val end = sb.length
            sb.append('\n')
            if (style != Typeface.NORMAL) sb.setSpan(StyleSpan(style), start, end, flag)
            if (size != 1f) sb.setSpan(RelativeSizeSpan(size), start, end, flag)
            if (center) sb.setSpan(AlignmentSpan.Standard(Layout.Alignment.ALIGN_CENTER), start, end + 1, flag)
            spacer(after)
        }

        if (p.page == 1) {
            val (main, sub) = BookFormat.splitTitle(p.title)
            add(main, 1.5f, Typeface.BOLD, true, 0.6f)
            if (sub.isNotEmpty()) add(sub, 1.1f, Typeface.ITALIC, true, 0.6f)
            add(p.author, 1.15f, Typeface.NORMAL, true, 1.2f)
        }
        for (block in BookFormat.blocks(p.text)) {
            if (block.heading) {
                if (sb.isNotEmpty()) spacer(0.9f)
                add(block.text, 1.2f, Typeface.BOLD, true, 0.7f)
            } else {
                add(block.text, 1f, Typeface.NORMAL, false, 0.5f)
            }
        }
        return sb
    }

    private fun showStatus(message: String) {
        _b?.status?.apply { text = message; isVisible = true }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("page", page)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
