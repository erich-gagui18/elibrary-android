package com.erich.elibrary.ui

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.erich.elibrary.AgentAction
import com.erich.elibrary.AgentMessage
import com.erich.elibrary.AgentRequest
import com.erich.elibrary.ApiClient
import com.erich.elibrary.R
import com.erich.elibrary.Repo
import com.erich.elibrary.databinding.FragmentChatBinding
import com.erich.elibrary.errorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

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
    }

    private val adapter = ChatAdapter(Memory.messages, onConfirm = { confirm(it) })
    private var waiting = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentChatBinding.bind(view)
        b.recycler.layoutManager = LinearLayoutManager(requireContext()).apply { stackFromEnd = true }
        b.recycler.adapter = adapter

        b.send.setOnClickListener { send() }
        b.input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEND) { send(); true } else false
        }
        Memory.refresh = { _b?.let { adapter.notifyDataSetChanged(); scrollToEnd() } }
        b.hint.isVisible = adapter.itemCount == 0
        scrollToEnd()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                Repo.library.collect { items -> adapter.savedBookIds = items.map { it.bookId }.toSet() }
            }
        }
    }

    private fun send() {
        val text = b.input.text.toString().trim()
        if (text.isEmpty() || waiting) return
        b.input.text = null
        b.hint.isVisible = false

        Memory.history.add(AgentMessage("user", text))
        adapter.add(ChatMessage(fromUser = true, text = text))
        adapter.add(ChatMessage(fromUser = false, text = "", pending = true))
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Memory.history.removeLastOrNull() // let the user retry the same question
                Memory.messages[Memory.messages.lastIndex] = ChatMessage(fromUser = false, text = errorMessage(e))
            } finally {
                setWaiting(false)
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
        _b?.send?.isEnabled = !on
    }

    private fun scrollToEnd() {
        _b?.recycler?.post { _b?.recycler?.scrollToPosition(adapter.itemCount - 1) }
    }

    private fun toast(message: String) {
        context?.let { Toast.makeText(it, message, Toast.LENGTH_LONG).show() }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        Memory.refresh = null
        _b = null
    }
}
