package com.erich.elibrary.ui

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.erich.elibrary.AccountSummary
import com.erich.elibrary.ApiClient
import com.erich.elibrary.BookFormat
import com.erich.elibrary.Bookmark
import com.erich.elibrary.EmailConfirm
import com.erich.elibrary.Notifier
import com.erich.elibrary.R
import com.erich.elibrary.Repo
import com.erich.elibrary.databinding.FragmentAccountBinding
import com.erich.elibrary.errorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The Account tab. Signed in: profile, what you have done (saved, favorites, bookmarks, downloads),
 * the download allowance, recent activity, shortcuts, reading settings, help and log out.
 * Guests: what an account adds, plus log in / sign up.
 */
class AccountFragment : Fragment(R.layout.fragment_account) {

    private var _b: FragmentAccountBinding? = null
    private val b get() = _b!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentAccountBinding.bind(view)

        b.btnLogin.setOnClickListener { openAuth("login") }
        b.btnSignUp.setOnClickListener { openAuth("register") }
        b.btnLogout.setOnClickListener { viewLifecycleOwner.lifecycleScope.launch { Repo.logout() } }

        b.btnConfirmCheck.setOnClickListener { checkConfirmed(loud = true) }
        b.btnConfirmResend.setOnClickListener { resend() }

        b.btnGoLibrary.setOnClickListener { findNavController().navigate(R.id.libraryFragment) }
        b.btnGoAssistant.setOnClickListener { findNavController().navigate(R.id.chatFragment) }
        b.btnGoCatalog.setOnClickListener { findNavController().navigate(R.id.booksFragment) }
        b.btnResetReading.setOnClickListener {
            requireContext().getSharedPreferences("reader", Context.MODE_PRIVATE).edit().clear().apply()
            toast("Reading positions and settings were reset on this phone.")
        }
        fillHelp()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Reloads the numbers every time the tab opens, so new bookmarks and downloads show up.
                launch { Repo.user.collect { render(); loadSummary() } }
                launch { Repo.status.collect { render() } }
                // Coming back from the email app confirms automatically.
                launch { checkConfirmedNow(loud = false) }
            }
        }
    }

    private suspend fun checkConfirmedNow(loud: Boolean) {
        if (Repo.user.value?.needsConfirmation != true) return
        try {
            val done = Repo.checkEmailConfirmed()
            if (done) toast("Email confirmed. Thank you!")
            else if (loud) toast("Not confirmed yet. Open the link in your email, then press this again.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (loud) toast(if (e is retrofit2.HttpException) errorMessage(e) else EmailConfirm.message(e))
        }
    }

    private fun checkConfirmed(loud: Boolean) {
        viewLifecycleOwner.lifecycleScope.launch { checkConfirmedNow(loud) }
    }

    private fun resend() {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                Repo.resendConfirmationEmail()
                toast("Confirmation email sent again. Check your inbox and spam folder.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(EmailConfirm.message(e))
            }
        }
    }

    private fun toast(message: String) {
        Notifier.show(message)
    }

    private fun openAuth(mode: String) {
        findNavController().navigate(R.id.authFragment, bundleOf("mode" to mode))
    }

    private fun render() {
        val v = _b ?: return
        val user = Repo.user.value
        val loggedIn = user != null

        v.guestBox.isVisible = !loggedIn
        v.memberArea.isVisible = loggedIn
        v.btnLogout.isVisible = loggedIn
        v.avatar.text = (user?.name?.firstOrNull() ?: 'G').uppercaseChar().toString()

        if (user != null) {
            v.accountName.text = user.name
            v.accountInfo.text = user.email
        } else {
            v.accountName.text = "Browsing as a guest"
            v.accountInfo.text = "Log in to save books to My Library and get 10 downloads."
            v.badges.removeAllViews()
        }

        // Guests see their own counter here; members see the full download card below.
        val s = Repo.status.value
        v.counter.isVisible = s != null && !loggedIn
        if (s != null && !loggedIn) v.counter.text = "Guest: ${s.remaining} of ${s.limit} downloads left"

        val needs = user?.needsConfirmation == true
        v.confirmBox.isVisible = needs
        if (user != null && needs) {
            v.confirmText.text = "Confirm your email. We sent a link to ${user.email}. Until you open it you can browse and read, but not save books or download."
        }
    }

    // ------------------------------------------------------------------ member summary

    private fun loadSummary() {
        if (Repo.user.value == null) return
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val summary = ApiClient.api.accountSummary()
                val marks = ApiClient.api.allBookmarks()
                _b?.let { fill(it, summary, marks) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(errorMessage(e))
            }
        }
    }

    private fun fill(v: FragmentAccountBinding, s: AccountSummary, marks: List<Bookmark>) {
        v.statSaved.text = s.stats.saved.toString()
        v.statFavorites.text = s.stats.favorites.toString()
        v.statBookmarks.text = s.stats.bookmarks.toString()
        v.statDownloads.text = s.stats.downloads.toString()

        v.usageText.text = "${s.downloads.used} of ${s.downloads.limit} used  \u00B7  ${s.downloads.remaining} left. " +
            "Reading online is unlimited."
        v.usageBar.max = s.downloads.limit.coerceAtLeast(1)
        v.usageBar.progress = s.downloads.used

        // badges: role, email, member since
        v.badges.removeAllViews()
        badge(v.badges, if (s.role == "admin") "Administrator" else "Member")
        badge(v.badges, if (s.emailConfirmed) "Email confirmed" else "Email not confirmed")
        s.memberSince?.let { badge(v.badges, "Since ${it.take(7)}") }

        v.bookmarksList.removeAllViews()
        v.bookmarksEmpty.isVisible = marks.isEmpty()
        marks.take(6).forEach { m ->
            val title = BookFormat.shortTitle(m.book?.title.orEmpty()).ifBlank { "Book ${m.bookId}" }
            val sub = "Page ${m.page}" + (m.label?.takeIf { it.isNotBlank() }?.let { "  \u00B7  \u201C$it\u201D" } ?: "")
            row(v.bookmarksList, title, sub) { openBook(m.bookId, m.book?.title.orEmpty(), m.page) }
        }

        v.recentList.removeAllViews()
        v.recentEmpty.isVisible = s.recentDownloads.isEmpty()
        s.recentDownloads.forEach { d ->
            val title = BookFormat.shortTitle(d.title.orEmpty()).ifBlank { "Book ${d.bookId}" }
            row(v.recentList, title, d.at?.take(10).orEmpty()) { openBook(d.bookId, d.title.orEmpty(), 0) }
        }

        val version = runCatching {
            requireContext().packageManager.getPackageInfo(requireContext().packageName, 0).versionName
        }.getOrNull()
        v.aboutText.text = "E-Library AI" + (version?.let { "  \u00B7  version $it" } ?: "") +
            "  \u00B7  a student project for IPT102"
    }

    private fun openBook(bookId: Int, title: String, page: Int) {
        findNavController().navigate(
            R.id.readerFragment,
            bundleOf("bookId" to bookId, "title" to title, "page" to page),
        )
    }

    private fun badge(parent: LinearLayout, text: String) {
        val tv = TextView(requireContext()).apply {
            this.text = text
            textSize = 11f
            setTextColor(Color.BLACK)
            setBackgroundResource(R.drawable.bg_pill)
            val h = (8 * resources.displayMetrics.density).toInt()
            val vv = (2 * resources.displayMetrics.density).toInt()
            setPadding(h, vv, h, vv)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = (6 * resources.displayMetrics.density).toInt() }
        }
        parent.addView(tv)
    }

    /** One tappable line with a title and a smaller second line. */
    private fun row(parent: LinearLayout, title: String, sub: String, onClick: () -> Unit) {
        val item = layoutInflater.inflate(R.layout.item_account_row, parent, false)
        item.findViewById<TextView>(R.id.rowTitle).text = title
        item.findViewById<TextView>(R.id.rowSub).text = sub
        item.setOnClickListener { onClick() }
        parent.addView(item)
    }

    // ------------------------------------------------------------------ help

    private val help = listOf(
        "How do downloads work?" to "A download is a PDF of the book. Guests get 5 and registered members get 10. Reading in the app or on the website does not use them.",
        "Where do the books come from?" to "Every book is public domain and comes from Project Gutenberg, so it is legal to read and keep.",
        "What is the assistant?" to "An AI that searches the real catalog for you. It only proposes saving a book; nothing is saved until you press Confirm.",
        "Do bookmarks sync?" to "Yes. A bookmark added in the app shows up on the website and the other way around, as long as you are logged in.",
    )

    private fun fillHelp() {
        b.helpList.removeAllViews()
        help.forEach { (question, answer) ->
            val item = layoutInflater.inflate(R.layout.item_account_row, b.helpList, false)
            val sub = item.findViewById<TextView>(R.id.rowSub)
            item.findViewById<TextView>(R.id.rowTitle).text = question
            sub.text = answer
            sub.isVisible = false // opens when tapped
            item.setOnClickListener { sub.isVisible = !sub.isVisible }
            b.helpList.addView(item)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
