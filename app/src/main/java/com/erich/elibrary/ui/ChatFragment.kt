package com.erich.elibrary.ui

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.erich.elibrary.AgentAction
import com.erich.elibrary.AgentMessage
import com.erich.elibrary.AgentRequest
import com.erich.elibrary.AgentUsage
import com.erich.elibrary.ApiClient
import com.erich.elibrary.Notifier
import com.erich.elibrary.R
import com.erich.elibrary.Repo
import com.erich.elibrary.databinding.FragmentChatBinding
import com.erich.elibrary.errorMessage
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import retrofit2.HttpException

/**
 * The embedded AI assistant. The server runs the LLM and its tools (search, compare,
 * save proposals) against the real library; this screen only sends the conversation
 * and shows the answer. Saving always needs the user's tap on Confirm.
 */
class ChatFragment : Fragment(R.layout.fragment_chat) {

    private var _b: FragmentChatBinding? = null
    private val b get() = _b!!

    // The conversation survives tab switches while the app is open.
    private object Memory {
        val history = mutableListOf<AgentMessage>()
        val messages = mutableListOf<ChatMessage>()
        // A reply that arrives after you left the tab is still stored, so it shows when you return.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        var refresh: (() -> Unit)? = null
        // Questions left today. The API counts and enforces them; this is only shown.
        var usage: AgentUsage? = null
    }

    private val adapter = ChatAdapter(Memory.messages, onConfirm = { confirm(it) })
    private var waiting = false

    // Ready-made questions. Each one makes the assistant use its real tools on the catalog.
    private val suggestions = listOf(
        "Recommend a short adventure book",
        "Compare Dracula and Frankenstein",
        "Find books by Jane Austen",
        "What categories do you have?",
        "Suggest a classic I can read in a weekend",
        "What's in my library?",
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentChatBinding.bind(view)
        b.recycler.layoutManager = LinearLayoutManager(requireContext()).apply { stackFromEnd = true }
        b.recycler.adapter = adapter

        b.send.setOnClickListener { send() }
        b.input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEND) { send(); true } else false
        }
        Memory.refresh = { _b?.let { adapter.notifyDataSetChanged(); scrollToEnd() } }
        fillSuggestions(b.suggestionsBig)
        fillSuggestions(b.suggestions)
        updateEmptyState()
        scrollToEnd()
        updateQuota()
        loadUsage()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                Repo.library.collect { items -> adapter.savedBookIds = items.map { it.bookId }.toSet() }
            }
        }
    }

    /** One tappable chip per ready-made question; tapping sends it straight away. */
    private fun fillSuggestions(group: ChipGroup) {
        group.removeAllViews()
        suggestions.forEach { question ->
            val chip = layoutInflater.inflate(R.layout.chip_suggestion, group, false) as Chip
            chip.text = question
            chip.isEnabled = !waiting
            chip.setOnClickListener { send(question) }
            group.addView(chip)
        }
    }

    /** Big welcome with the questions on an empty chat; a compact chip row above the input afterwards. */
    private fun updateEmptyState() {
        val v = _b ?: return
        val empty = adapter.itemCount == 0
        v.hint.isVisible = empty
        v.suggestionScroll.isVisible = !empty
    }

    /** Asks the API how many questions are left today (it differs for guests, members and admins). */
    private fun loadUsage() {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                Memory.usage = ApiClient.api.agentUsage()
                updateQuota()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The counter is optional: the chat still works without it.
            }
        }
    }

    private fun updateQuota() {
        val v = _b ?: return
        val u = Memory.usage
        if (u == null || u.limit <= 0) {
            v.quota.isVisible = false
        } else {
            val left = u.remaining ?: 0
            v.quota.isVisible = true
            v.quota.text = if (u.isOut) {
                if (u.tier == "guest") "No questions left today. Log in for more." else "No questions left today."
            } else {
                "$left of ${u.limit} questions left today."
            }
        }
        applyEnabled()
    }

    private fun applyEnabled() {
        val v = _b ?: return
        val blocked = Memory.usage?.isOut == true
        v.send.isEnabled = !waiting && !blocked
        v.input.isEnabled = !blocked
        v.suggestions.children.forEach { it.isEnabled = !waiting && !blocked }
        v.suggestionsBig.children.forEach { it.isEnabled = !waiting && !blocked }
    }

    private fun send(preset: String? = null) {
        val text = (preset ?: b.input.text.toString()).trim()
        if (text.isEmpty() || waiting || Memory.usage?.isOut == true) return
        if (preset == null) b.input.text = null

        Memory.history.add(AgentMessage("user", text))
        adapter.add(ChatMessage(fromUser = true, text = text))
        adapter.add(ChatMessage(fromUser = false, text = "", pending = true))
        updateEmptyState()
        scrollToEnd()
        setWaiting(true)

        Memory.scope.launch {
            try {
                // Send the last 12 turns only, to keep requests small.
                val res = ApiClient.api.agentChat(AgentRequest(Memory.history.takeLast(12)))
                Memory.history.add(AgentMessage("assistant", res.reply))
                Memory.messages[Memory.messages.lastIndex] = ChatMessage(
                    fromUser = false,
                    text = res.reply,
                    actions = res.actions.orEmpty(),
                    tools = res.tools.orEmpty().map { it.name },
                )
                res.usage?.let { Memory.usage = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Memory.history.removeLastOrNull() // let the user retry the same question
                if (e is HttpException && e.code() == 429) {
                    // Daily limit reached (enforced by the API): show its message and block further questions.
                    val u = Memory.usage
                    val limit = maxOf(u?.limit ?: 0, 1)
                    Memory.usage = AgentUsage(u?.tier, limit, limit, 0)
                }
                Memory.messages[Memory.messages.lastIndex] = ChatMessage(fromUser = false, text = errorMessage(e))
            } finally {
                setWaiting(false)
                updateQuota()
                Memory.refresh?.invoke()
            }
        }
    }

    private fun confirm(action: AgentAction) {
        if (Repo.user.value == null) {
            toast("Log in to save books to your library.")
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                // Same call the Save button uses: POST /library
                Repo.saveBookById(action.bookId)
                toast("Saved “${action.title}”")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(errorMessage(e))
            }
        }
    }

    private fun setWaiting(on: Boolean) {
        waiting = on
        applyEnabled()
    }

    private fun scrollToEnd() {
        _b?.recycler?.post { _b?.recycler?.scrollToPosition(adapter.itemCount - 1) }
    }

    private fun toast(message: String) {
        Notifier.show(message)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        Memory.refresh = null
        _b = null
    }
}
