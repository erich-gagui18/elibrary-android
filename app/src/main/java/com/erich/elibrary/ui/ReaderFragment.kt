package com.erich.elibrary.ui

import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AlignmentSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.erich.elibrary.ApiClient
import com.erich.elibrary.BookFormat
import com.erich.elibrary.ReadPage
import com.erich.elibrary.hideSkeleton
import com.erich.elibrary.showSkeleton
import com.erich.elibrary.R
import com.erich.elibrary.databinding.FragmentReaderBinding
import com.erich.elibrary.errorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Reads a book inside the app, one page at a time. The API fetches and cleans the text
 * from Project Gutenberg and caches it, so reading is not a download and does not use the limit.
 * The last page and the text size are remembered on this phone.
 */
class ReaderFragment : Fragment(R.layout.fragment_reader) {

    private var _b: FragmentReaderBinding? = null
    private val b get() = _b!!

    private val bookId by lazy { requireArguments().getInt("bookId") }
    private val prefs by lazy { requireContext().getSharedPreferences("reader", Context.MODE_PRIVATE) }

    private var page = 1
    private var totalPages = 1
    private var textSize = 18f
    private var failedTarget: Int? = null // set when a page failed to load; Next retries it

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentReaderBinding.bind(view)

        b.title.text = BookFormat.shortTitle(requireArguments().getString("title").orEmpty())
        page = savedInstanceState?.getInt("page") ?: prefs.getInt("page_$bookId", 1)
        textSize = prefs.getFloat("size", 18f)
        b.body.textSize = textSize

        b.back.setOnClickListener { findNavController().popBackStack() }
        b.prev.setOnClickListener { if (page > 1) load(page - 1) }
        b.next.setOnClickListener {
            val retry = failedTarget
            if (retry != null) load(retry) else if (page < totalPages) load(page + 1)
        }
        b.smaller.setOnClickListener { resize(-2f) }
        b.larger.setOnClickListener { resize(2f) }

        load(page)
    }

    private fun resize(delta: Float) {
        textSize = (textSize + delta).coerceIn(12f, 30f)
        b.body.textSize = textSize
        prefs.edit().putFloat("size", textSize).apply()
    }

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
                prefs.edit().putInt("page_$bookId", page).apply()

                v.body.text = render(p)
                v.scroll.scrollTo(0, 0)
                v.status.isVisible = false
                v.skeleton.root.hideSkeleton()
                v.pageLabel.text = "Page $page of $totalPages"
                v.prev.isEnabled = page > 1
                v.next.isEnabled = page < totalPages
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

    /** Same copy as the PDF: a title block on page 1, centered chapter headings, then paragraphs. */
    private fun render(p: ReadPage): CharSequence {
        val sb = SpannableStringBuilder()

        fun add(text: String, size: Float, style: Int, center: Boolean) {
            val start = sb.length
            sb.append(text)
            val end = sb.length
            sb.append("\n\n")
            if (style != Typeface.NORMAL) sb.setSpan(StyleSpan(style), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (size != 1f) sb.setSpan(RelativeSizeSpan(size), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (center) sb.setSpan(AlignmentSpan.Standard(Layout.Alignment.ALIGN_CENTER), start, end + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        if (p.page == 1) {
            val (main, sub) = BookFormat.splitTitle(p.title)
            add(main, 1.5f, Typeface.BOLD, true)
            if (sub.isNotEmpty()) add(sub, 1.1f, Typeface.ITALIC, true)
            add(p.author, 1.15f, Typeface.NORMAL, true)
        }
        for (block in BookFormat.blocks(p.text)) {
            if (block.heading) add(block.text, 1.2f, Typeface.BOLD, true) else add(block.text, 1f, Typeface.NORMAL, false)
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
