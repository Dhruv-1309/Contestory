package com.example.contesttracker.update

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.example.contesttracker.BuildConfig
import com.example.contesttracker.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * In-app Material 3 update dialog modeled after BitChord's `UpdateAvailableDialog`.
 *
 * Stays open through download → verification → ready → install:
 * - Idle (APK available): Download Now / Later
 * - Idle (no APK asset):  Open Releases / Later
 * - Downloading:          live progress bar + Cancel / Hide (keeps downloading)
 * - Ready:                Install Now / Later
 * - Failed:               error message + Try Again / Open Releases
 */
object UpdateDialog {

    private var activeDialogRef: WeakReference<AlertDialog>? = null
    private var observerJob: Job? = null

    fun show(activity: Activity, info: UpdateManager.UpdateInfo) {
        if (activity.isFinishing || activity.isDestroyed) return

        // Avoid stacking duplicate dialogs if already open.
        val existing = activeDialogRef?.get()
        if (existing != null && existing.isShowing) return

        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_update_available, null)
        val tvTitle = view.findViewById<TextView>(R.id.tvUpdateDialogTitle)
        val tvSubtitle = view.findViewById<TextView>(R.id.tvUpdateDialogSubtitle)
        val tvVersions = view.findViewById<TextView>(R.id.tvUpdateDialogVersions)
        val tvSize = view.findViewById<TextView>(R.id.tvUpdateDialogSize)
        val progressContainer = view.findViewById<View>(R.id.updateProgressContainer)
        val progressBar = view.findViewById<LinearProgressIndicator>(R.id.updateProgressBar)
        val tvProgressBytes = view.findViewById<TextView>(R.id.tvUpdateProgressBytes)
        val tvProgressPercent = view.findViewById<TextView>(R.id.tvUpdateProgressPercent)
        val tvError = view.findViewById<TextView>(R.id.tvUpdateDialogError)
        val notesContainer = view.findViewById<View>(R.id.updateNotesContainer)
        val tvNotes = view.findViewById<TextView>(R.id.tvUpdateDialogNotes)
        val btnSecondary = view.findViewById<MaterialButton>(R.id.btnUpdateSecondary)
        val btnPrimary = view.findViewById<MaterialButton>(R.id.btnUpdatePrimary)

        val currentVersion = runCatching {
            activity.packageManager.getPackageInfo(activity.packageName, 0).versionName
        }.getOrNull() ?: BuildConfig.VERSION_NAME

        tvVersions.text = "v$currentVersion  \u2192  v${info.version}"
        if (info.apkSize != null && info.apkSize > 0L) {
            tvSize.isVisible = true
            tvSize.text = UpdateManager.formatBytes(info.apkSize)
        } else {
            tvSize.isVisible = false
        }

        if (!info.notes.isNullOrBlank()) {
            notesContainer.isVisible = true
            tvNotes.text = info.notes
        } else {
            notesContainer.isVisible = false
        }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(view)
            .setCancelable(true)
            .create()

        fun renderState(state: UpdateManager.DownloadState) {
            when (state) {
                is UpdateManager.DownloadState.Idle -> {
                    tvTitle.text = activity.getString(R.string.update_dialog_title_available)
                    tvSubtitle.text = activity.getString(R.string.update_dialog_body_available, info.version)
                    progressContainer.isVisible = false
                    tvError.isVisible = false

                    btnSecondary.text = activity.getString(R.string.update_action_later)
                    btnSecondary.setOnClickListener { dialog.dismiss() }

                    if (!info.apkUrl.isNullOrBlank()) {
                        btnPrimary.text = activity.getString(R.string.update_action_download)
                        btnPrimary.setOnClickListener {
                            UpdateManager.startDownload(activity)
                        }
                    } else {
                        btnPrimary.text = activity.getString(R.string.update_action_open_releases)
                        btnPrimary.setOnClickListener {
                            UpdateManager.openReleasePage(activity, info.releaseUrl)
                            dialog.dismiss()
                        }
                    }
                }

                is UpdateManager.DownloadState.Downloading -> {
                    tvTitle.text = activity.getString(R.string.update_dialog_title_downloading)
                    tvSubtitle.text = activity.getString(R.string.update_dialog_body_downloading, info.version)
                    progressContainer.isVisible = true
                    tvError.isVisible = false

                    val total = state.totalBytes
                    if (total != null && total > 0L) {
                        val pct = (state.fraction * 100f).toInt().coerceIn(0, 100)
                        progressBar.isIndeterminate = false
                        progressBar.setProgressCompat(pct, true)
                        tvProgressBytes.text = "${UpdateManager.formatBytes(state.bytesRead)} / ${UpdateManager.formatBytes(total)}"
                        tvProgressPercent.text = "$pct%"
                    } else {
                        progressBar.isIndeterminate = true
                        tvProgressBytes.text = UpdateManager.formatBytes(state.bytesRead)
                        tvProgressPercent.text = ""
                    }

                    // Secondary button hides the dialog while leaving the download running in background.
                    btnSecondary.text = activity.getString(R.string.update_action_hide)
                    btnSecondary.setOnClickListener { dialog.dismiss() }

                    btnPrimary.text = activity.getString(R.string.update_action_cancel)
                    btnPrimary.setOnClickListener {
                        UpdateManager.cancelDownload()
                    }
                }

                is UpdateManager.DownloadState.Ready -> {
                    tvTitle.text = activity.getString(R.string.update_dialog_title_ready)
                    tvSubtitle.text = activity.getString(R.string.update_dialog_body_ready, info.version)
                    progressContainer.isVisible = false
                    tvError.isVisible = false

                    btnSecondary.text = activity.getString(R.string.update_action_later)
                    btnSecondary.setOnClickListener { dialog.dismiss() }

                    btnPrimary.text = activity.getString(R.string.update_action_install)
                    btnPrimary.setOnClickListener {
                        UpdateManager.installApk(activity, state.file)
                    }
                }

                is UpdateManager.DownloadState.Failed -> {
                    tvTitle.text = activity.getString(R.string.update_dialog_title_failed)
                    tvSubtitle.text = activity.getString(R.string.update_dialog_body_failed, info.version)
                    progressContainer.isVisible = false
                    tvError.isVisible = true
                    tvError.text = state.message

                    btnSecondary.text = activity.getString(R.string.update_action_open_releases)
                    btnSecondary.setOnClickListener {
                        UpdateManager.openReleasePage(activity, info.releaseUrl)
                        dialog.dismiss()
                    }

                    btnPrimary.text = activity.getString(R.string.update_action_retry)
                    btnPrimary.setOnClickListener {
                        UpdateManager.resetDownload()
                        UpdateManager.startDownload(activity)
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
}
