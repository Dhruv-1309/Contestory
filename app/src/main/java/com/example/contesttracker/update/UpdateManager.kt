package com.example.contesttracker.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.contesttracker.BuildConfig
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

/**
 * In-app updater modeled after BitChord's `AppUpdateChecker`:
 *
 * - Polls GitHub Releases (`/releases/latest`) once per cold launch.
 * - Selects the uploaded APK matching this device's ABI (or universal fallback).
 * - Streams the APK directly into `cacheDir/updates/<file>.part` on an
 *   app-scoped coroutine so leaving the dialog or rotating does not cancel it.
 * - Supports HTTP `Range` resume, immediate cancel, and exponential-backoff
 *   retries on transient network errors.
 * - Verifies exact file size, SHA-256 (from GitHub's built-in asset `digest`,
 *   falling back to a `.sha256` sidecar), and archive package name before
 *   handing the APK to the system package installer via [FileProvider].
 */
object UpdateManager {

    private const val TAG = "UpdateManager"

    data class UpdateInfo(
        val version: String,
        val tagName: String,
        val releaseUrl: String,
        val apkUrl: String?,
        val apkFileName: String?,
        /** Lowercase 64-char hex SHA-256, without the `sha256:` prefix. */
        val apkSha256: String?,
        val apkSize: Long?,
        val notes: String?
    )

    internal data class UpdateAsset(
        val name: String,
        val url: String,
        val sha256: String?,
        val size: Long?
    )

    sealed interface DownloadState {
        data object Idle : DownloadState
        data class Downloading(
            val fraction: Float,
            val bytesRead: Long,
            val totalBytes: Long?
        ) : DownloadState
        data class Ready(val version: String, val file: File) : DownloadState
        data class Failed(val message: String) : DownloadState
    }

    sealed interface CheckResult {
        data class UpdateAvailable(val info: UpdateInfo) : CheckResult
        data class UpToDate(val currentVersion: String) : CheckResult
        data object NoReleases : CheckResult
        data class Failed(val message: String) : CheckResult
    }

    private const val MAX_SIDECAR_BYTES = 4_096L
    private val CONTENT_RANGE_START_REGEX =
        Regex("""^bytes\s+(\d+)-\d+/(?:\d+|\*)$""", RegexOption.IGNORE_CASE)
    private val CONTENT_RANGE_TOTAL_REGEX =
        Regex("""^bytes\s+\*/(\d+)$""", RegexOption.IGNORE_CASE)

    /** App-scoped coroutine scope so downloads survive dialog dismissal and Activity recreation. */
    private val updateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadLock = Any()
    private val downloadGeneration = AtomicInteger(0)
    private val manualCheckInFlight = AtomicBoolean(false)

    @Volatile
    private var downloadJob: Job? = null

    /** In-flight HTTP request so Cancel stops a stalled transfer immediately. */
    @Volatile
    private var activeCall: Call? = null

    /** Ensures auto-check pops up the dialog at most once per app launch for a given tag. */
    private val autoShownTags = mutableSetOf<String>()

    @Volatile
    private var checkedThisLaunch = false

    private val _available = MutableStateFlow<UpdateInfo?>(null)
    val available: StateFlow<UpdateInfo?> = _available.asStateFlow()

    private val _download = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val download: StateFlow<DownloadState> = _download.asStateFlow()

    // -----------------------------------------------------------------------
    // Cache cleanup
    // -----------------------------------------------------------------------

    /**
     * Deletes finished leftover APKs on cold start while preserving any active
     * download, a Ready APK for the current session, and `.part` files needed
     * to resume interrupted downloads.
     */
    fun clearStaleCacheAsync(context: Context) {
        val appContext = context.applicationContext
        updateScope.launch {
            clearCache(appContext)
        }
    }

    internal fun clearCache(context: Context) {
        val current = _download.value
        if (downloadJob?.isActive == true) return
        if (current is DownloadState.Ready && current.file.exists()) return
        val dir = File(context.cacheDir, UpdateConfig.CACHE_SUBDIR)
        dir.listFiles()?.forEach { file ->
            if (!file.name.endsWith(UpdateConfig.PARTIAL_SUFFIX)) {
                file.delete()
            }
        }
    }

    private fun syncAvailableInfo(info: UpdateInfo) {
        val previous = _available.value
        _available.value = info
        if (previous != null && previous.tagName != info.tagName) {
            val state = _download.value
            if (state is DownloadState.Ready && state.version != info.version) {
                _download.value = DownloadState.Idle
            } else if (state is DownloadState.Downloading) {
                cancelDownload()
            } else if (state is DownloadState.Failed) {
                _download.value = DownloadState.Idle
            }
        }
    }

    // -----------------------------------------------------------------------
    // Update checks
    // -----------------------------------------------------------------------

    /**
     * Checks GitHub's latest release silently once per cold launch.
     * Shows the update dialog once per launch if a newer release is available.
     */
    fun checkForUpdates(activity: Activity) {
        if (checkedThisLaunch) return
        checkedThisLaunch = true

        val appContext = activity.applicationContext
        val prefs = UpdatePreferences(appContext)
        val currentVersion = getCurrentVersion(appContext)

        updateScope.launch {
            try {
                val info = fetchLatestUpdateInfo() ?: return@launch
                prefs.markChecked()

                if (!VersionComparator.isNewerVersion(currentVersion, info.tagName)) {
                    _available.value = null
                    Log.d(TAG, "App is up to date ($currentVersion)")
                    return@launch
                }

                syncAvailableInfo(info)

                val shouldAutoShow = synchronized(autoShownTags) {
                    autoShownTags.add(info.tagName)
                }
                if (shouldAutoShow) {
                    withContext(Dispatchers.Main) {
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            UpdateDialog.show(activity, info)
                        }
                    }
                }
            } catch (e: Exception) {
                // Silent fail on automatic launch check — never disrupt the user.
                checkedThisLaunch = false
                Log.e(TAG, "Automatic update check failed: ${e.message}")
            }
        }
    }

    /**
     * Force-checks `/releases/latest` for the user (from Settings → App updates).
     * Reports a typed [CheckResult] on the main thread if [activity] is still alive.
     */
    fun checkForUpdatesManually(activity: Activity, onResult: (CheckResult) -> Unit) {
        if (!manualCheckInFlight.compareAndSet(false, true)) return

        val appContext = activity.applicationContext
        val prefs = UpdatePreferences(appContext)
        val currentVersion = getCurrentVersion(appContext)

        updateScope.launch {
            try {
                val info = fetchLatestUpdateInfo()
                prefs.markChecked()

                val result = when {
                    info == null -> CheckResult.NoReleases
                    VersionComparator.isNewerVersion(currentVersion, info.tagName) -> {
                        syncAvailableInfo(info)
                        CheckResult.UpdateAvailable(info)
                    }
                    else -> {
                        _available.value = null
                        if (_download.value !is DownloadState.Downloading) {
                            _download.value = DownloadState.Idle
                        }
                        CheckResult.UpToDate(currentVersion)
                    }
                }

                withContext(Dispatchers.Main) {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        if (result is CheckResult.UpdateAvailable) {
                            UpdateDialog.show(activity, result.info)
                        }
                        onResult(result)
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        onResult(CheckResult.Failed(e.message ?: "Network error"))
                    }
                }
            } finally {
                manualCheckInFlight.set(false)
            }
        }
    }

    /** Re-opens the update dialog if an update is currently known. */
    fun showUpdateDialogIfAvailable(activity: Activity) {
        val info = _available.value ?: return
        if (!activity.isFinishing && !activity.isDestroyed) {
            UpdateDialog.show(activity, info)
        }
    }

    private suspend fun fetchLatestUpdateInfo(): UpdateInfo? {
        val release = GitHubUpdateService.api.getLatestRelease(
            UpdateConfig.GITHUB_OWNER,
            UpdateConfig.GITHUB_REPO
        )
        if (release.isDraft || release.isPreRelease) return null

        val cleanVersion = release.tagName.trimStart('v', 'V')
        if (cleanVersion.isBlank()) return null

        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val asset = selectUpdateApk(release.assets, abis, UpdateConfig.APK_ASSET_PREFIX)

        // Prefer GitHub's built-in asset digest; fall back to legacy `.sha256` sidecar if absent.
        val resolvedSha256 = asset?.sha256 ?: fetchFallbackSidecarHash(release.assets)

        val fallbackUrl = "https://github.com/${UpdateConfig.GITHUB_OWNER}/${UpdateConfig.GITHUB_REPO}/releases/tag/${release.tagName}"
        return UpdateInfo(
            version = cleanVersion,
            tagName = release.tagName,
            releaseUrl = release.htmlUrl?.takeIf { it.isNotBlank() } ?: fallbackUrl,
            apkUrl = asset?.url,
            apkFileName = asset?.name,
            apkSha256 = resolvedSha256,
            apkSize = asset?.size?.takeIf { it > 0L },
            notes = formatReleaseNotes(release.releaseNotes)
        )
    }

    /**
     * Picks the best APK asset for this device: matching ABI split first
     * (`Contestory-v1.0.0_arm64-v8a.apk`), then the universal APK (no `_ABI` suffix).
     */
    internal fun selectUpdateApk(
        assets: List<GitHubAsset>,
        supportedAbis: List<String>,
        prefix: String
    ): UpdateAsset? {
        val apks = assets.mapNotNull { asset ->
            val stateOk = asset.state == null || asset.state.equals("uploaded", ignoreCase = true)
            val isOurs = stateOk &&
                asset.name.startsWith(prefix, ignoreCase = true) &&
                asset.name.endsWith(UpdateConfig.APK_ASSET_EXTENSION, ignoreCase = true) &&
                asset.downloadUrl.isNotBlank()
            if (!isOurs) return@mapNotNull null

            val digest = asset.digest
                ?.removePrefix("sha256:")
                ?.trim()
                ?.lowercase(Locale.ROOT)
                ?.takeIf(::isValidSha256)
            UpdateAsset(
                name = asset.name,
                url = asset.downloadUrl,
                sha256 = digest,
                size = asset.size.takeIf { it > 0L }
            )
        }

        supportedAbis.forEach { abi ->
            apks.firstOrNull {
                it.name.substringBeforeLast('.').endsWith("_$abi", ignoreCase = true)
            }?.let { return it }
        }

        // Prefer universal APK without any `_ABI` suffix.
        return apks.firstOrNull { asset ->
            val withoutExt = asset.name.substringBeforeLast('.')
            val tail = if (withoutExt.startsWith(prefix, ignoreCase = true)) {
                withoutExt.substring(prefix.length)
            } else {
                withoutExt
            }
            !tail.contains('_')
        } ?: apks.firstOrNull()
    }

    private fun fetchFallbackSidecarHash(assets: List<GitHubAsset>): String? {
        val sidecar = assets.firstOrNull {
            it.name.endsWith(UpdateConfig.SHA256_ASSET_SUFFIX, ignoreCase = true) ||
                it.name.equals("sha256.txt", ignoreCase = true)
        } ?: return null

        return runCatching {
            val req = Request.Builder().url(sidecar.downloadUrl).build()
            GitHubUpdateService.okHttpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body ?: return@use null
                val len = body.contentLength()
                if (len > MAX_SIDECAR_BYTES) return@use null
                body.byteStream().use { input ->
                    val buffer = ByteArray(MAX_SIDECAR_BYTES.toInt())
                    var total = 0
                    while (total < buffer.size) {
                        val read = input.read(buffer, total, buffer.size - total)
                        if (read == -1) break
                        total += read
                    }
                    String(buffer, 0, total, Charsets.UTF_8)
                        .trim()
                        .split(Regex("\\s+"))
                        .firstOrNull()
                        ?.lowercase(Locale.ROOT)
                        ?.takeIf(::isValidSha256)
                }
            }
        }.getOrNull()
    }

    internal fun isValidSha256(hash: String): Boolean =
        hash.length == 64 && hash.all { it.isDigit() || it in 'a'..'f' }

    // -----------------------------------------------------------------------
    // Resumable in-app download
    // -----------------------------------------------------------------------

    /** Starts streaming the available update APK on the app-scoped coroutine scope. */
    fun startDownload(context: Context) {
        val appContext = context.applicationContext
        val info = _available.value ?: return
        synchronized(downloadLock) {
            if (downloadJob?.isActive == true && _download.value is DownloadState.Downloading) return
            val token = downloadGeneration.incrementAndGet()
            val previous = downloadJob
            downloadJob = updateScope.launch {
                previous?.join()
                if (downloadGeneration.get() != token) return@launch
                downloadApk(appContext, info, token)
            }
        }
    }

    internal suspend fun downloadApk(
        context: Context,
        info: UpdateInfo,
        token: Int
    ) = withContext(Dispatchers.IO) {
        val isStale: () -> Boolean = {
            downloadGeneration.get() != token || !coroutineContext.isActive
        }
        val url = info.apkUrl
        if (url.isNullOrBlank()) {
            if (!isStale()) {
                _download.value = DownloadState.Failed("This release has no APK asset.")
            }
            return@withContext
        }

        val dir = File(context.cacheDir, UpdateConfig.CACHE_SUBDIR).apply { mkdirs() }
        val target = File(dir, "contestory-${info.version}.apk")
        val partial = File(dir, target.name + UpdateConfig.PARTIAL_SUFFIX)

        // Drop unrelated cached APKs / partials while keeping this version's `.part` for resume.
        dir.listFiles()?.forEach { file ->
            if (file != partial) file.delete()
        }

        if (isStale()) return@withContext
        _download.value = DownloadState.Downloading(
            fraction = if (info.apkSize != null && info.apkSize > 0L) {
                (partial.length().toFloat() / info.apkSize).coerceIn(0f, 1f)
            } else 0f,
            bytesRead = partial.length(),
            totalBytes = info.apkSize
        )

        var attempt = 0
        while (true) {
            try {
                val completed = transfer(url, partial, info.apkSize, isStale)
                if (!completed || isStale()) {
                    if (downloadGeneration.get() == token) {
                        _download.value = DownloadState.Idle
                    }
                    return@withContext
                }

                val failure = verifyDownload(context, info.apkSize, info.apkSha256, partial)
                if (isStale()) return@withContext
                if (failure != null) {
                    partial.delete()
                    _download.value = DownloadState.Failed(failure)
                    return@withContext
                }

                if (target.exists()) target.delete()
                if (!partial.renameTo(target)) {
                    throw IOException("Couldn't save the downloaded update.")
                }

                if (downloadGeneration.get() == token) {
                    _download.value = DownloadState.Ready(info.version, target)
                }
                return@withContext
            } catch (e: CancellationException) {
                if (downloadGeneration.get() == token) {
                    _download.value = DownloadState.Idle
                }
                throw e
            } catch (e: IOException) {
                if (isStale()) {
                    if (downloadGeneration.get() == token) {
                        _download.value = DownloadState.Idle
                    }
                    return@withContext
                }
                if (++attempt > UpdateConfig.MAX_RETRIES) {
                    _download.value = DownloadState.Failed(e.message ?: "Download failed.")
                    return@withContext
                }
                delay(UpdateConfig.RETRY_BASE_DELAY_MS shl (attempt - 1))
            } catch (e: Exception) {
                if (downloadGeneration.get() == token) {
                    _download.value = DownloadState.Failed(e.message ?: "Download failed.")
                }
                return@withContext
            }
        }
    }

    private fun isTransientHttpCode(code: Int): Boolean =
        code == 408 || code == 425 || code == 429 || code >= 500

    internal fun parseContentRangeStart(header: String?): Long? =
        header?.trim()?.let { CONTENT_RANGE_START_REGEX.matchEntire(it)?.groupValues?.get(1)?.toLongOrNull() }

    internal fun parseContentRangeTotal(header: String?): Long? =
        header?.trim()?.let { CONTENT_RANGE_TOTAL_REGEX.matchEntire(it)?.groupValues?.get(1)?.toLongOrNull() }

    internal fun transfer(
        url: String,
        partial: File,
        expectedTotalSize: Long?,
        isCancelled: () -> Boolean
    ): Boolean {
        val have = partial.length()
        val request = Request.Builder()
            .url(url)
            .header("Accept-Encoding", "identity")
            .apply {
                if (have > 0L) header("Range", "bytes=$have-")
            }
            .build()

        val call = GitHubUpdateService.okHttpClient.newCall(request)
        activeCall = call
        try {
            if (isCancelled()) return false
            call.execute().use { response ->
                if (response.code == 416) {
                    val serverSize = parseContentRangeTotal(response.header("Content-Range"))
                    if (serverSize != null && serverSize == have) return true
                    partial.delete()
                    throw IOException("Download restarted.")
                }

                if (isTransientHttpCode(response.code)) {
                    throw IOException("Download failed (HTTP ${response.code}).")
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException("Download failed (HTTP ${response.code}).")
                }

                val body = response.body ?: throw IOException("Empty download response.")
                val resumed = response.code == 206 && have > 0L
                if (resumed) {
                    val rangeStart = parseContentRangeStart(response.header("Content-Range"))
                    if (rangeStart != have) {
                        partial.delete()
                        throw IOException("Server resumed from an unexpected offset.")
                    }
                }

                val offset = if (resumed) have else 0L
                val remaining = body.contentLength().takeIf { it > 0L }
                val total = remaining?.let { it + offset } ?: expectedTotalSize

                var written = offset
                var lastEmitTime = 0L
                body.byteStream().use { input ->
                    FileOutputStream(partial, resumed).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (isCancelled()) return false
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            written += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime >= 80L || (total != null && written >= total)) {
                                lastEmitTime = now
                                val fraction = if (total != null && total > 0L) {
                                    (written.toFloat() / total).coerceIn(0f, 1f)
                                } else 0f
                                if (!isCancelled()) {
                                    _download.value = DownloadState.Downloading(
                                        fraction = fraction,
                                        bytesRead = written,
                                        totalBytes = total
                                    )
                                }
                            }
                        }
                    }
                }

                if (total != null && written != total) {
                    throw IOException("Connection closed before download finished.")
                }
            }
        } finally {
            if (activeCall === call) {
                activeCall = null
            }
        }
        return true
    }

    /** Stops the in-flight download immediately while leaving `.part` on disk for resume. */
    fun cancelDownload() {
        synchronized(downloadLock) {
            downloadGeneration.incrementAndGet()
            activeCall?.cancel()
            activeCall = null
            downloadJob?.cancel()
            downloadJob = null
            _download.value = DownloadState.Idle
        }
    }

    /** Resets failure state back to Idle so the user can retry cleanly. */
    fun resetDownload() {
        if (_download.value !is DownloadState.Downloading) {
            _download.value = DownloadState.Idle
        }
    }

    // -----------------------------------------------------------------------
    // Verification & Install
    // -----------------------------------------------------------------------

    /**
     * Verifies exact file size, SHA-256 digest, and APK package name.
     * Returns an error message on failure, or null when valid.
     */
    internal fun verifyDownload(
        context: Context,
        expectedSize: Long?,
        expectedSha256: String?,
        file: File
    ): String? {
        if (!file.exists()) {
            return "Downloaded update file is missing."
        }
        if (expectedSize != null && expectedSize > 0L && file.length() != expectedSize) {
            return "The downloaded file appears incomplete. Try again."
        }
        if (expectedSha256.isNullOrBlank()) {
            return "This release is missing verification data. Open the release page to download it manually."
        }
        if (!SecurityVerifier.verify(file, expectedSha256)) {
            return "The downloaded update couldn't be verified. Try downloading again."
        }
        val archivePackage = runCatching {
            context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)?.packageName
        }.getOrNull()
        if (!isExpectedPackage(archivePackage, context.packageName)) {
            return "The downloaded file doesn't match Contestory. Open the release page to download the official APK."
        }
        return null
    }

    internal fun isExpectedPackage(archivePackage: String?, ownPackage: String): Boolean =
        archivePackage != null && archivePackage == ownPackage

    /**
     * Hands the verified APK to the system package installer.
     * On Android 8+, checks `canRequestPackageInstalls()` first and directs
     * the user to the "Install unknown apps" permission screen if needed.
     */
    fun installApk(activity: Activity, file: File) {
        if (!file.exists()) {
            _download.value = DownloadState.Failed("Update file not found. Please download again.")
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            showInstallPermissionDialog(activity)
            return
        }

        val archivePackage = runCatching {
            activity.packageManager.getPackageArchiveInfo(file.absolutePath, 0)?.packageName
        }.getOrNull()
        if (!isExpectedPackage(archivePackage, activity.packageName)) {
            file.delete()
            _download.value = DownloadState.Failed("Downloaded APK does not match ${activity.packageName}.")
            return
        }

        try {
            val uri: Uri = FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.fileprovider",
                file
            )
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_ACTIVITY_NEW_TASK
                )
            }
            activity.startActivity(viewIntent)
        } catch (e: Exception) {
            Toast.makeText(
                activity,
                "Could not open installer: ${e.localizedMessage ?: "Unknown error"}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun showInstallPermissionDialog(activity: Activity) {
        MaterialAlertDialogBuilder(activity)
            .setTitle("Allow app installs")
            .setMessage(
                "To install updates inside Contestory, enable \"Allow from this source\" " +
                    "for Contestory, then return and tap Install Now."
            )
            .setPositiveButton("Open settings") { _, _ ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    runCatching {
                        activity.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${activity.packageName}")
                            )
                        )
                    }.onFailure {
                        Toast.makeText(activity, "Could not open install settings.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun openReleasePage(activity: Activity, url: String) {
        runCatching {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            Toast.makeText(activity, "Could not open browser.", Toast.LENGTH_SHORT).show()
        }
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private fun getCurrentVersion(context: Context): String = try {
        context.packageManager
            .getPackageInfo(context.packageName, 0)
            .versionName ?: BuildConfig.VERSION_NAME
    } catch (_: Exception) {
        BuildConfig.VERSION_NAME
    }

    /** Formats bytes nicely (e.g. `7.0 MB`). */
    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.1f MB", mb)
    }

    /**
     * Converts GitHub release Markdown into concise mobile-friendly changelog text.
     * Keeps only what's added/changed while removing embedded screenshot tables,
     * download/install blocks, SHA-256/SSH/checksum trailers, and redundant headings.
     */
    internal fun formatReleaseNotes(raw: String?): String? {
        if (raw.isNullOrBlank()) return null

        val preCleaned = raw
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            // Drop HTML table blocks (e.g., embedded screenshot grids)
            .replace(Regex("<table[\\s\\S]*?</table>", RegexOption.IGNORE_CASE), "")
            // Drop remaining HTML tags (<img>, <div>, etc.)
            .replace(Regex("<[^>]+>"), "")
            // Drop markdown image syntax ![alt](url)
            .replace(Regex("!\\[[^]]*]\\([^)]*\\)"), "")

        val headingRegex = Regex("^(#{1,6})\\s+(.+)$")
        val excludedSectionRegex = Regex(
            "^(?:screenshots?|downloads?|install(?:ation)?|how\\s+to\\s+install|" +
                "checksums?|sha[-\\s]?256|sha[-\\s]?512|sha[-\\s]?1|md5|ssh|hashes?|" +
                "signatures?|verif(?:y|ication)|integrity|assets?|full\\s+changelog|" +
                "requirements?|notes?\\s+for\\s+upgrading)$",
            RegexOption.IGNORE_CASE
        )
        val redundantWrapperHeadingRegex = Regex(
            "^(?:what'?s\\s+(?:new|changed)|highlights?|release\\s+notes?|changelog)$",
            RegexOption.IGNORE_CASE
        )
        val releaseTitleRegex = Regex(
            "^(?:release\\s+)?(?:${Regex.escape(UpdateConfig.APK_ASSET_PREFIX)}\\s+)?v?\\d+\\.\\d+(?:\\.\\d+)?(?:[-+][\\w.-]+)?$",
            RegexOption.IGNORE_CASE
        )
        val metadataLineRegex = Regex(
            "^(?:[-*•]\\s*)?(?:apk|file|filename|sha[-\\s]?256|sha[-\\s]?512|sha[-\\s]?1|md5|ssh|" +
                "checksum|hash|digest|signature|gpg|pgp|full\\s+changelog)\\s*:",
            RegexOption.IGNORE_CASE
        )
        val pureHexHashRegex = Regex("^[a-f0-9]{40,128}$", RegexOption.IGNORE_CASE)
        val pipeTableRowRegex = Regex("^\\|.*\\|$")
        val pipeDividerRegex = Regex("^[|\\s:-]+$")

        fun stripHeadingDecoration(text: String): String =
            text.replace(Regex("[^\\p{L}\\p{N}'\\s.&+-]"), "")
                .replace(Regex("\\s+"), " ")
                .trim()

        fun cleanInlineMarkdown(text: String): String =
            text
                .replace(Regex("\\[([^]]+)]\\([^)]+\\)"), "$1")
                .replace(Regex("\\*\\*(.+?)\\*\\*"), "$1")
                .replace(Regex("__(.+?)__"), "$1")
                .replace(Regex("`([^`]+)`"), "$1")
                .replace(Regex("(?<!\\*)\\*([^*\\n]+)\\*(?!\\*)"), "$1")
                .trim()

        val outputLines = mutableListOf<String>()
        var skipSectionLevel: Int? = null

        for (rawLine in preCleaned.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) {
                if (skipSectionLevel == null && outputLines.isNotEmpty() && outputLines.last().isNotEmpty()) {
                    outputLines.add("")
                }
                continue
            }

            // Skip horizontal rules
            if (trimmed.matches(Regex("^[-*_]{3,}$"))) continue

            val headingMatch = headingRegex.matchEntire(trimmed)
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length
                val rawTitle = cleanInlineMarkdown(headingMatch.groupValues[2])
                val normalizedTitle = stripHeadingDecoration(rawTitle)

                // Resume if we hit a same-or-higher-level heading
                if (skipSectionLevel != null && level <= skipSectionLevel) {
                    skipSectionLevel = null
                }

                if (skipSectionLevel != null) continue

                if (excludedSectionRegex.matches(normalizedTitle)) {
                    skipSectionLevel = level
                    continue
                }

                // Skip redundant top release title (dialog already displays version)
                if (releaseTitleRegex.matches(normalizedTitle)) continue

                // Skip redundant wrapper headings like "What's Changed" / "Highlights"
                if (redundantWrapperHeadingRegex.matches(normalizedTitle)) continue

                outputLines.add(rawTitle)
                continue
            }

            if (skipSectionLevel != null) continue

            // Drop leftover markdown screenshot/metadata tables
            if (pipeTableRowRegex.matches(trimmed) || pipeDividerRegex.matches(trimmed)) continue

            // Normalize bullet prefixes before cleaning inline italic markers
            val bulletNormalized = trimmed.replace(Regex("^[-*]\\s+"), "• ")
            val cleanedLine = cleanInlineMarkdown(bulletNormalized)
            if (cleanedLine.isEmpty()) continue

            // Drop trailing APK / SHA-256 / SSH / checksum metadata lines wherever they appear
            if (metadataLineRegex.containsMatchIn(cleanedLine)) continue
            if (pureHexHashRegex.matches(cleanedLine)) continue

            // Drop bare horizontal-divider leftovers or empty bullet markers
            if (cleanedLine.matches(Regex("^[-*•]+$"))) continue

            outputLines.add(cleanedLine)
        }

        // Trim leading/trailing blank lines and collapse multiple blank lines
        val collapsed = outputLines
            .joinToString("\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
        return collapsed.takeIf { it.isNotBlank() }
    }
}
