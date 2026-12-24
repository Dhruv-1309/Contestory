package com.example.contesttracker

import android.content.Context
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat

/**
 * Resolves muted, high-contrast Light & Dark theme colors for each supported
 * competitive programming platform without harsh neon saturation.
 */
object PlatformColors {

    data class Palette(
        @param:ColorInt @get:ColorInt val foreground: Int,
        @param:ColorInt @get:ColorInt val background: Int
    )

    @ColorRes
    fun textColorRes(platform: Platform): Int = when (platform) {
        Platform.CODEFORCES -> R.color.platform_codeforces_text
        Platform.LEETCODE -> R.color.platform_leetcode_text
        Platform.CODECHEF -> R.color.platform_codechef_text
        Platform.ATCODER -> R.color.platform_atcoder_text
    }

    @ColorRes
    fun backgroundColorRes(platform: Platform): Int = when (platform) {
        Platform.CODEFORCES -> R.color.platform_codeforces_bg
        Platform.LEETCODE -> R.color.platform_leetcode_bg
        Platform.CODECHEF -> R.color.platform_codechef_bg
        Platform.ATCODER -> R.color.platform_atcoder_bg
    }

    @ColorInt
    fun textColor(context: Context, platform: Platform): Int =
        ContextCompat.getColor(context, textColorRes(platform))

    @ColorInt
    fun backgroundColor(context: Context, platform: Platform): Int =
        ContextCompat.getColor(context, backgroundColorRes(platform))

    fun palette(context: Context, platform: Platform): Palette = Palette(
        foreground = textColor(context, platform),
        background = backgroundColor(context, platform)
    )
}
