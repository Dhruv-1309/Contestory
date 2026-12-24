package com.example.contesttracker.update

/**
 * Single source of truth for all OTA update configuration.
 */
object UpdateConfig {
    const val GITHUB_OWNER = "Dhruv-1309"
    const val GITHUB_REPO = "Contestory"

    /** Prefix of the APK asset file name on GitHub Releases, e.g. "Contestory" */
    const val APK_ASSET_PREFIX = "Contestory"
    const val APK_ASSET_EXTENSION = ".apk"

    /** Fallback suffix for legacy SHA-256 sidecar files when GitHub asset digest is absent. */
    const val SHA256_ASSET_SUFFIX = ".sha256"

    const val GITHUB_API_BASE = "https://api.github.com/"

    /** Subdirectory inside Context.cacheDir used to store downloaded update APKs and `.part` files. */
    const val CACHE_SUBDIR = "updates"
    const val PARTIAL_SUFFIX = ".part"

    /** Retry policy for transient network failures during streaming APK downloads. */
    const val MAX_RETRIES = 5
    const val RETRY_BASE_DELAY_MS = 1_000L
}
