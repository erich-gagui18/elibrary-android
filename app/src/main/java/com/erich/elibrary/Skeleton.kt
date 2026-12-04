package com.erich.elibrary

import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.TextView
import androidx.core.view.isVisible

/**
 * Placeholder screens shown while content loads. The root is a white FrameLayout whose first child
 * holds the gray blocks: the blocks pulse, and the whole thing fades out when the content arrives.
 */
fun View.showSkeleton() {
    animate().cancel()
    alpha = 1f
    isVisible = true
    if (getTag(R.id.skeleton_anim) != null) return
    val blocks = (this as? ViewGroup)?.getChildAt(0) ?: this
    val pulse = ObjectAnimator.ofFloat(blocks, View.ALPHA, 1f, 0.45f).apply {
        duration = 750
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
        interpolator = AccelerateDecelerateInterpolator()
        start()
    }
    setTag(R.id.skeleton_anim, pulse)
}

fun View.hideSkeleton() {
    (getTag(R.id.skeleton_anim) as? Animator)?.cancel()
    setTag(R.id.skeleton_anim, null)
    if (!isVisible) return
    animate().alpha(0f).setDuration(220).withEndAction {
        isVisible = false
        alpha = 1f
    }.start()
}

/** "Thinking" with animated dots, for the assistant while it works on an answer. */
object TypingDots {
    fun start(view: TextView) {
        if (view.getTag(R.id.typing_anim) != null) return
        val anim = ValueAnimator.ofInt(0, 4).apply {
            duration = 1200
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { view.text = "Thinking" + ".".repeat(it.animatedValue as Int) }
            start()
        }
        view.setTag(R.id.typing_anim, anim)
    }

    fun stop(view: TextView) {
        (view.getTag(R.id.typing_anim) as? Animator)?.cancel()
        view.setTag(R.id.typing_anim, null)
    }
}
