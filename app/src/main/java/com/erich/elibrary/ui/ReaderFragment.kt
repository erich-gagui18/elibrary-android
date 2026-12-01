package com.erich.elibrary.ui

import android.content.Context
import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.erich.elibrary.ApiClient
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

        b.title.text = requireArguments().getString("title").orEmpty()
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
        showStatus("Loading…")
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

                v.body.text = p.text
                v.scroll.scrollTo(0, 0)
                v.status.isVisible = false
                v.pageLabel.text = "Page $page of $totalPages"
                v.prev.isEnabled = page > 1
                v.next.isEnabled = page < totalPages
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failedTarget = target
                showStatus(errorMessage(e) + "\n\nTap Next to retry.")
                _b?.next?.isEnabled = true
            }
        }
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
