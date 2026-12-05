package com.erich.elibrary.ui

import android.graphics.Color
import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.erich.elibrary.AgentAction
import com.erich.elibrary.Markdown
import com.erich.elibrary.R
import com.erich.elibrary.ToolLabels
import com.erich.elibrary.TypingDots
import com.erich.elibrary.databinding.ItemChatBinding
import com.google.android.material.button.MaterialButton

data class ChatMessage(
    val fromUser: Boolean,
    val text: String,
    val actions: List<AgentAction> = emptyList(),
    val tools: List<String> = emptyList(),
    val pending: Boolean = false,
)

class ChatAdapter(
    private val items: MutableList<ChatMessage>,
    private val onConfirm: (AgentAction) -> Unit,
) : RecyclerView.Adapter<ChatAdapter.VH>() {

    class VH(val b: ItemChatBinding) : RecyclerView.ViewHolder(b.root)

    var savedBookIds: Set<Int> = emptySet()
        set(value) { field = value; notifyDataSetChanged() }

    fun add(m: ChatMessage) { items.add(m); notifyItemInserted(items.lastIndex) }

    fun replaceLast(m: ChatMessage) { items[items.lastIndex] = m; notifyItemChanged(items.lastIndex) }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(ItemChatBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onViewRecycled(holder: VH) {
        TypingDots.stop(holder.b.text) // stop the dots animation on rows that scroll away
        super.onViewRecycled(holder)
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val m = items[position]
        val b = h.b
        if (m.pending) {
            TypingDots.start(b.text) // animated "Thinking..."
        } else {
            TypingDots.stop(b.text)
            // Assistant answers get bold text and lists; the person's own message stays plain.
            b.text.text = if (m.fromUser) m.text else Markdown.render(m.text, b.root.resources.displayMetrics.density)
        }

        // User bubbles: black, right. Assistant bubbles: outlined, left.
        b.bubble.setBackgroundResource(if (m.fromUser) R.drawable.bg_bubble_user else R.drawable.bg_input)
        b.text.setTextColor(if (m.fromUser) Color.WHITE else Color.BLACK)
        (b.bubble.layoutParams as FrameLayout.LayoutParams).gravity =
            if (m.fromUser) Gravity.END else Gravity.START

        val used = ToolLabels.summary(m.tools) // friendly sentence, never the internal tool names
        b.tools.isVisible = used.isNotEmpty()
        b.tools.text = used

        // The assistant only proposes a save. The user's tap here does the real save.
        b.actions.removeAllViews()
        for (a in m.actions) {
            val saved = a.bookId in savedBookIds
            val btn = MaterialButton(b.root.context).apply {
                text = if (saved) "Saved “${a.title}”" else "Confirm: save “${a.title}”"
                isEnabled = !saved
                isAllCaps = false
                setOnClickListener { onConfirm(a) }
            }
            b.actions.addView(btn)
        }
    }
}
