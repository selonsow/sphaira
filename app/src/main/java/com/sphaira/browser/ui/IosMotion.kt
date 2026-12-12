package com.sphaira.browser.ui

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator

/**
 * Fluid Apple-inspired motion helpers (critically damped ease-out curves & tactile press springs)
 * to eliminate abrupt Android snaps and rigid button taps.
 */
object IosMotion {
    val EASE_OUT = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    val EASE_IN_OUT = PathInterpolator(0.4f, 0f, 0.2f, 1f)

    @SuppressLint("ClickableViewAccessibility")
    fun attachPressScale(view: View, pressedScale: Float = 0.94f) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(pressedScale)
                        .scaleY(pressedScale)
                        .alpha(0.82f)
                        .setDuration(90)
                        .setInterpolator(EASE_OUT)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .alpha(1f)
                        .setDuration(180)
                        .setInterpolator(EASE_OUT)
                        .start()
                }
            }
            false
        }
    }

    fun showSmoothOverlay(view: View, slideY: Float = 18f, duration: Long = 210L) {
        view.animate().cancel()
        view.alpha = 0f
        view.translationY = slideY
        view.visibility = View.VISIBLE
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(duration)
            .setInterpolator(EASE_OUT)
            .start()
    }

    fun hideSmoothOverlay(view: View, slideY: Float = 16f, duration: Long = 160L) {
        if (view.visibility != View.VISIBLE) return
        view.animate().cancel()
        view.animate()
            .alpha(0f)
            .translationY(slideY)
            .setDuration(duration)
            .setInterpolator(EASE_IN_OUT)
            .withEndAction {
                view.visibility = View.GONE
                view.alpha = 1f
                view.translationY = 0f
            }
            .start()
    }
}
