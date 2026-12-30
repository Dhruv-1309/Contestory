package com.example.contesttracker.update

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.LeadingMarginSpan
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.example.contesttracker.BuildConfig
import com.example.contesttracker.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * In-app Material 3 bottom sheet matching Contestory's Contest Detail sheet.
 *
 * Stays open through download → verification → ready → install:
 * - Idle (APK available): Download now / Later
 * - Idle (no APK asset):  Open releases / Later
 * - Downloading:          live progress + Hide (safe primary) / Cancel download
 * - Ready:                Install now / Later
 * - Failed:               error banner + Try again / Open releases
 */
object UpdateDialog {

    private var activeDialogRef: WeakReference<BottomSheetDialog>? = null
    private var observerJob: Job? = null

    fun show(activity: Activity, info: UpdateManager.UpdateInfo) {
        if (activity.isFinishing || activity.isDestroyed) return

        // Avoid stacking duplicate sheets if already open.
        val existing = activeDialogRef?.get()
        if (existing != null && existing.isShowing) return

        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_update_available, null)
        val root = view.findViewById<View>(R.id.updateSheetRoot)
        val iconBadge = view.findViewById<View>(R.id.updateStateIconBadge)
        val ivIcon = view.findViewById<ImageView>(R.id.ivUpdateDialogIcon)
        val tvTitle = view.findViewById<TextView>(R.id.tvUpdateDialogTitle)
        val tvSubtitle = view.findViewById<TextView>(R.id.tvUpdateDialogSubtitle)
        val metaRow = view.findViewById<View>(R.id.updateMetaRow)
        val tvVersionFrom = view.findViewById<TextView>(R.id.tvUpdateVersionFrom)
        val tvVersionTo = view.findViewById<TextView>(R.id.tvUpdateVersionTo)
        val tvSize = view.findViewById<TextView>(R.id.tvUpdateDialogSize)
        val progressContainer = view.findViewById<View>(R.id.updateProgressContainer)
        val progressBar = view.findViewById<LinearProgressIndicator>(R.id.updateProgressBar)
        val tvProgressBytes = view.findViewById<TextView>(R.id.tvUpdateProgressBytes)
        val tvProgressPercent = view.findViewById<TextView>(R.id.tvUpdateProgressPercent)
        val errorContainer = view.findViewById<View>(R.id.updateErrorContainer)
        val tvError = view.findViewById<TextView>(R.id.tvUpdateDialogError)
        val notesContainer = view.findViewById<View>(R.id.updateNotesContainer)
        val notesScrollView = view.findViewById<View>(R.id.updateNotesScrollView)
        val tvNotes = view.findViewById<TextView>(R.id.tvUpdateDialogNotes)
        val btnPrimary = view.findViewById<MaterialButton>(R.id.btnUpdatePrimary)
        val btnSecondary = view.findViewById<MaterialButton>(R.id.btnUpdateSecondary)

        val currentVersion = runCatching {
            activity.packageManager.getPackageInfo(activity.packageName, 0).versionName
        }.getOrNull() ?: BuildConfig.VERSION_NAME

        tvVersionFrom.text = activity.getString(R.string.update_version_label, currentVersion)
        tvVersionTo.text = activity.getString(R.string.update_version_label, info.version)
        metaRow.contentDescription = activity.getString(
            R.string.update_version_transition_a11y,
            currentVersion,
            info.version
        )

        if (info.apkSize != null && info.apkSize > 0L) {
            tvSize.isVisible = true
            tvSize.text = UpdateManager.formatBytes(info.apkSize)
        } else {
            tvSize.isVisible = false
        }

        if (!info.notes.isNullOrBlank()) {
            notesContainer.isVisible = true
            val density = activity.resources.displayMetrics.density
            val defaultMaxPx = (220f * density).toInt()
            val minMaxPx = (96f * density).toInt()
            val viewportCapPx = (activity.resources.displayMetrics.heightPixels * 0.28f).toInt()
            (notesScrollView?.layoutParams as? ConstraintLayout.LayoutParams)?.let { lp ->
                lp.matchConstraintMaxHeight = minOf(defaultMaxPx, maxOf(minMaxPx, viewportCapPx))
                notesScrollView.layoutParams = lp
            }
            val bulletIndentPx = (14f * density).toInt()
            tvNotes.text = formatBulletsWithHangingIndent(info.notes, bulletIndentPx)
        } else {
            notesContainer.isVisible = false
        }

        val dialog = BottomSheetDialog(activity)
        dialog.setContentView(view)
        dialog.setCancelable(true)
        dialog.dismissWithAnimation = true

        val baseBottomPad = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val navInset = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            v.updatePadding(bottom = baseBottomPad + navInset)
            insets
        }

        dialog.setOnShowListener {
            val bottomSheet =
                dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                    ?: return@setOnShowListener
            bottomSheet.setBackgroundColor(Color.TRANSPARENT)
            BottomSheetBehavior.from(bottomSheet).apply {
                skipCollapsed = true
                state = BottomSheetBehavior.STATE_EXPANDED
            }
        }

        val colorPrimary = MaterialColors.getColor(
            view,
            com.google.android.material.R.attr.colorPrimary
        )
        val colorPrimaryContainer = MaterialColors.getColor(
            view,
            com.google.android.material.R.attr.colorPrimaryContainer
        )
        val colorSuccess = ContextCompat.getColor(activity, R.color.banner_battery_text)
        val colorSuccessBg = ContextCompat.getColor(activity, R.color.banner_battery_bg)
        val colorError = ContextCompat.getColor(activity, R.color.alarm_banner_text)
        val colorErrorBg = ContextCompat.getColor(activity, R.color.alarm_banner_bg)

        fun applyBadge(iconRes: Int, iconTint: Int, badgeBg: Int) {
            ivIcon.setImageResource(iconRes)
            ivIcon.imageTintList = ColorStateList.valueOf(iconTint)
            iconBadge.backgroundTintList = ColorStateList.valueOf(badgeBg)
        }

        fun renderState(state: UpdateManager.DownloadState) {
            when (state) {
                is UpdateManager.DownloadState.Idle -> {
                    applyBadge(R.drawable.ic_update_download, colorPrimary, colorPrimaryContainer)
                    tvTitle.text = activity.getString(R.string.update_dialog_title_available)
                    tvSubtitle.text = activity.getString(R.string.update_dialog_body_available)
                    progressContainer.isVisible = false
                    errorContainer.isVisible = false

                    btnSecondary.text = activity.getString(R.string.update_action_later)
                    btnSecondary.setOnClickListener { dialog.dismiss() }

                    if (!info.apkUrl.isNullOrBlank()) {
                        btnPrimary.text = activity.getString(R.string.update_action_download)
                        btnPrimary.setIconResource(R.drawable.ic_update_download)
                        btnPrimary.setOnClickListener {
                            UpdateManager.startDownload(activity)
                        }
                    } else {
                        btnPrimary.text = activity.getString(R.string.update_action_open_releases)
                        btnPrimary.setIconResource(R.drawable.ic_open_in_browser)
                        btnPrimary.setOnClickListener {
                            UpdateManager.openReleasePage(activity, info.releaseUrl)
                            dialog.dismiss()
                        }
                    }
                }

                is UpdateManager.DownloadState.Downloading -> {
                    applyBadge(R.drawable.ic_update_download, colorPrimary, colorPrimaryContainer)
                    tvTitle.text = activity.getString(R.string.update_dialog_title_downloading)
                    tvSubtitle.text = activity.getString(R.string.update_dialog_body_downloading, info.version)
                    progressContainer.isVisible = true
                    errorContainer.isVisible = false

                    val total = state.totalBytes
                    if (total != null && total > 0L) {
                        val pct = (state.fraction * 100f).toInt().coerceIn(0, 100)
                        progressBar.isIndeterminate = false
                        progressBar.setProgressCompat(pct, true)
                        tvProgressBytes.text =
                            "${UpdateManager.formatBytes(state.bytesRead)} / ${UpdateManager.formatBytes(total)}"
                        tvProgressPercent.text = "$pct%"
                    } else {
                        progressBar.isIndeterminate = true
                        tvProgressBytes.text = UpdateManager.formatBytes(state.bytesRead)
                        tvProgressPercent.text = ""
                    }

                    // Keep Hide as the primary safe action so users don't accidentally cancel.
                    btnPrimary.text = activity.getString(R.string.update_action_hide)
                    btnPrimary.icon = null
                    btnPrimary.setOnClickListener { dialog.dismiss() }

                    btnSecondary.text = activity.getString(R.string.update_action_cancel)
                    btnSecondary.setOnClickListener {
                        UpdateManager.cancelDownload()
                    }
                }

                is UpdateManager.DownloadState.Ready -> {
                    applyBadge(R.drawable.ic_update_check_circle, colorSuccess, colorSuccessBg)
                    tvTitle.text = activity.getString(R.string.update_dialog_title_ready)
                    tvSubtitle.text = activity.getString(R.string.update_dialog_body_ready, info.version)
                    progressContainer.isVisible = false
                    errorContainer.isVisible = false

                    btnPrimary.text = activity.getString(R.string.update_action_install)
                    btnPrimary.setIconResource(R.drawable.ic_update_install)
                    btnPrimary.setOnClickListener {
                        UpdateManager.installApk(activity, state.file)
                    }

                    btnSecondary.text = activity.getString(R.string.update_action_later)
                    btnSecondary.setOnClickListener { dialog.dismiss() }
                }

                is UpdateManager.DownloadState.Failed -> {
                    applyBadge(R.drawable.ic_error_outline, colorError, colorErrorBg)
                    tvTitle.text = activity.getString(R.string.update_dialog_title_failed)
                    tvSubtitle.text = activity.getString(R.string.update_dialog_body_failed, info.version)
                    progressContainer.isVisible = false
                    errorContainer.isVisible = true
                    tvError.text = state.message

                    btnPrimary.text = activity.getString(R.string.update_action_retry)
                    btnPrimary.setIconResource(R.drawable.ic_update_refresh)
                    btnPrimary.setOnClickListener {
                        UpdateManager.resetDownload()
                        UpdateManager.startDownload(activity)
                    }

                    btnSecondary.text = activity.getString(R.string.update_action_open_releases)
                    btnSecondary.setOnClickListener {
                        UpdateManager.openReleasePage(activity, info.releaseUrl)
                        dialog.dismiss()
                    }
                }
            }
        }

        renderState(UpdateManager.download.value)

        val owner = activity as? LifecycleOwner
        if (owner != null) {
            observerJob?.cancel()
            observerJob = owner.lifecycleScope.launch {
                UpdateManager.download.collectLatest { state ->
                    if (dialog.isShowing && !activity.isFinishing && !activity.isDestroyed) {
                        renderState(state)
                    }
                }
            }
        }

        dialog.setOnDismissListener {
            observerJob?.cancel()
            observerJob = null
            if (activeDialogRef?.get() === dialog) {
                activeDialogRef = null
            }
        }

        activeDialogRef = WeakReference(dialog)
        dialog.show()
    }

    /**
     * Applies hanging indentation to bullet lines (`• ...`) so wrapped text
     * aligns neatly beneath the first word instead of beneath the bullet.
     */
    private fun formatBulletsWithHangingIndent(text: String, indentPx: Int): CharSequence {
        val ssb = SpannableStringBuilder()
        val lines = text.lines()
        lines.forEachIndexed { index, line ->
            val start = ssb.length
            ssb.append(line)
            if (line.startsWith("• ")) {
                ssb.setSpan(
                    LeadingMarginSpan.Standard(0, indentPx),
                    start,
                    ssb.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            if (index < lines.lastIndex) {
                ssb.append('\n')
            }
        }
        return ssb
    }
}
