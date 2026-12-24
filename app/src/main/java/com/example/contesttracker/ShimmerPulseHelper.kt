package com.example.contesttracker

import android.animation.ObjectAnimator
import android.provider.Settings
import android.view.View

/**
 * Subtle one-shot fade-in helper for neutral skeleton loading placeholders.
 * Avoids continuous pulsing loops and respects the system reduced-motion setting.
 */
class ShimmerPulseHelper(private val target: View) {
    private var animator: ObjectAnimator? = null

    fun start() {
        if (isReducedMotion()) {
            stop()
            return
        }
        if (animator?.isRunning == true) return
        target.alpha = 0.72f
        animator = ObjectAnimator.ofFloat(target, View.ALPHA, 0.72f, 1f).apply {
            duration = 200L
            start()
        }
    }

    fun stop() {
        animator?.cancel()
        animator = null
        target.alpha = 1f
    }

    private fun isReducedMotion(): Boolean = runCatching {
        Settings.Global.getFloat(
            target.context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) == 0f
    }.getOrDefault(false)
}
