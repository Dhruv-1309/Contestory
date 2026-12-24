package com.example.contesttracker.update

import com.google.gson.annotations.SerializedName
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path
import java.util.concurrent.TimeUnit

// ---------------------------------------------------------------------------
// Data models
// ---------------------------------------------------------------------------

data class GitHubRelease(
    @SerializedName("tag_name") val tagName: String,
    @SerializedName("name") val releaseName: String?,
    @SerializedName("html_url") val htmlUrl: String?,
    @SerializedName("body") val releaseNotes: String?,
    @SerializedName("draft") val isDraft: Boolean = false,
    @SerializedName("prerelease") val isPreRelease: Boolean = false,
    @SerializedName("assets") val assets: List<GitHubAsset> = emptyList()
)

data class GitHubAsset(
    @SerializedName("name") val name: String,
    @SerializedName("browser_download_url") val downloadUrl: String,
    @SerializedName("size") val size: Long = 0L,
    @SerializedName("state") val state: String? = null,
    @SerializedName("digest") val digest: String? = null
)

// ---------------------------------------------------------------------------
// Retrofit interface
// ---------------------------------------------------------------------------

interface GitHubApiService {

    /** Returns the latest published non-draft, non-prerelease release for the repo. */
    @GET("repos/{owner}/{repo}/releases/latest")
    suspend fun getLatestRelease(
        @Path("owner") owner: String,
        @Path("repo") repo: String
    ): GitHubRelease
}

// ---------------------------------------------------------------------------
// Singleton service
// ---------------------------------------------------------------------------

object GitHubUpdateService {
    /** Shared OkHttp client reused by both Retrofit API calls and streaming APK downloads. */
    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    val api: GitHubApiService by lazy {
        Retrofit.Builder()
            .baseUrl(UpdateConfig.GITHUB_API_BASE)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(GitHubApiService::class.java)
    }
}
