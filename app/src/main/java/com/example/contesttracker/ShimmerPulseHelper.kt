package com.example.contesttracker

import android.animation.ObjectAnimator
import android.view.View

/**
 * Subtle one-shot fade-in helper for neutral skeleton loading placeholders.
 * Avoids continuous pulsing loops and respects the system reduced-motion setting.
 */
class ShimmerPulseHelper(private val target: View) {
    private var animator: ObjectAnimator? = null

    fun start() {
        if (ContestoryMotion.isReducedMotionEnabled(target.context)) {
            stop()
            return
        }
        if (animator?.isRunning == true) return
        target.alpha = 0.72f
        animator = ObjectAnimator.ofFloat(target, View.ALPHA, 0.72f, 1f).apply {
            duration = ContestoryMotion.SKELETON_FADE_DURATION_MS
            interpolator = ContestoryMotion.EASE_OUT
            start()
        }
    }

    fun stop() {
        animator?.cancel()
        animator = null
        target.alpha = 1f
    }
}
