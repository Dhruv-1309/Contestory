package com.example.contesttracker

import android.content.res.ColorStateList
import android.view.HapticFeedbackConstants
import android.view.animation.PathInterpolator
import android.widget.ImageButton
import androidx.core.widget.ImageViewCompat
import com.google.android.material.color.MaterialColors

/**
 * Shared visual-state and tactile-feedback helper for contest reminder bells.
 */
object BellButtonUi {

    private val easeOut = PathInterpolator(0.23f, 1f, 0.32f, 1f)

    fun applyState(button: ImageButton, enabled: Boolean, animateToggle: Boolean = false) {
        button.setBackgroundResource(
            if (enabled) R.drawable.bg_bell_active else R.drawable.bg_bell_inactive
        )
        button.setImageResource(
            if (enabled) R.drawable.ic_bell_on else R.drawable.ic_bell_off
        )

        val tintAttr = if (enabled) {
            com.google.android.material.R.attr.colorOnPrimary
        } else {
            com.google.android.material.R.attr.colorOnSurfaceVariant
        }
        val tintColor = MaterialColors.getColor(button, tintAttr)
        ImageViewCompat.setImageTintList(button, ColorStateList.valueOf(tintColor))

        if (animateToggle) {
            button.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            button.animate().cancel()
            button.scaleX = 0.92f
            button.scaleY = 0.92f
            button.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(140L)
                .setInterpolator(easeOut)
                .start()
        } else {
            button.scaleX = 1f
            button.scaleY = 1f
        }
    }
}
