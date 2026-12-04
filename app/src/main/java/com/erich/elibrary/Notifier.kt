package com.erich.elibrary

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.max

/**
 * Pop-up notices that slide down from the top of the screen (replaces Toast).
 * Tap it or swipe it up to dismiss; it also hides by itself. Call Notifier.show("...") from anywhere.
 */
object Notifier {
    private val main = Handler(Looper.getMainLooper())
    private var app: Application? = null
    private var current: WeakReference<Activity>? = null
    private var banner: View? = null
    private val hideRunnable = Runnable { dismiss() }

    fun init(application: Application) {
        app = application
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                current = WeakReference(activity)
            }

            override fun onActivityPaused(activity: Activity) {
                if (current?.get() === activity) {
                    current = null
                    removeNow()
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    fun show(message: String) {
        if (message.isBlank()) return
        main.post { showNow(message) }
    }

    private fun dp(view: View, value: Int) = (value * view.resources.displayMetrics.density)

    private fun showNow(message: String) {
        val activity = current?.get()
        if (activity == null || activity.isFinishing) {
            // No screen is showing (app in the background): fall back to the system toast.
            app?.let { Toast.makeText(it, message, Toast.LENGTH_LONG).show() }
            return
        }
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return

        val existing = banner
        val fresh = existing == null || existing.parent !== content
        val view: View
        if (fresh) {
            removeNow()
            view = LayoutInflater.from(activity).inflate(R.layout.view_notice, content, false)
            val inset = ViewCompat.getRootWindowInsets(content)
                ?.getInsets(WindowInsetsCompat.Type.systemBars())?.top ?: 0
            val where = IntArray(2)
            content.getLocationInWindow(where)
            val sideMargin = dp(view, 12).toInt()
            view.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            ).apply {
                // Below the status bar whether or not the app draws behind it.
                setMargins(sideMargin, max(0, inset - where[1]) + dp(view, 8).toInt(), sideMargin, 0)
            }
            view.alpha = 0f
            view.translationY = -dp(view, 120)
            view.setOnTouchListener(swipeToDismiss)
            content.addView(view)
            banner = view
        } else {
            view = existing!!
        }

        view.findViewById<TextView>(R.id.noticeText).text = message
        view.findViewById<TextView>(R.id.noticeIcon).text = glyphFor(message)

        view.animate().cancel()
        if (fresh) {
            view.animate().alpha(1f).translationY(0f).setDuration(280)
                .setInterpolator(DecelerateInterpolator(1.6f)).start()
        } else {
            // A new message while one is showing: update in place with a small bounce.
            view.alpha = 1f
            view.translationY = 0f
            view.scaleX = 0.97f
            view.scaleY = 0.97f
            view.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
        }
        schedule(message)
    }

    private fun schedule(message: String? = null) {
        main.removeCallbacks(hideRunnable)
        val length = message?.length ?: 60
        main.postDelayed(hideRunnable, (2800L + length * 35L).coerceAtMost(6500L))
    }

    private fun dismiss() {
        main.removeCallbacks(hideRunnable)
        val view = banner ?: return
        view.animate().cancel()
        view.animate().alpha(0f).translationY(-dp(view, 120)).setDuration(220)
            .withEndAction { removeNow() }.start()
    }

    private fun removeNow() {
        main.removeCallbacks(hideRunnable)
        banner?.let {
            it.animate().cancel()
            (it.parent as? ViewGroup)?.removeView(it)
        }
        banner = null
    }

    /** Check mark for good news, "!" for problems, "i" for everything else. */
    private fun glyphFor(message: String): String = when {
        Regex("(?i)could not|cannot|can't|failed|error|unavailable|limit|invalid|not confirmed|too many|wrong|denied|expired|try again|log in to")
            .containsMatchIn(message) -> "!"
        Regex("(?i)saved|confirmed|sent|removed|thank|welcome|signed")
            .containsMatchIn(message) -> "\u2713"
        else -> "i"
    }

    private val swipeToDismiss = object : View.OnTouchListener {
        private var downY = 0f

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.rawY
                    main.removeCallbacks(hideRunnable)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    view.translationY = (event.rawY - downY).coerceAtMost(0f)
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val dy = event.rawY - downY
                    if (dy < -dp(view, 32) || abs(dy) < dp(view, 6)) {
                        view.performClick()
                        dismiss() // swiped up, or just tapped
                    } else {
                        view.animate().translationY(0f).setDuration(150).start()
                        schedule()
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    view.animate().translationY(0f).setDuration(150).start()
                    schedule()
                    return true
                }
            }
            return false
        }
    }
}
