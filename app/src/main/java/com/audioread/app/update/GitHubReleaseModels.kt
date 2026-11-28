package com.audioread.app.update

import android.content.Intent
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class GitHubRelease(
    @SerialName("tag_name") val tagName: String = "",
    val name: String? = null,
    val body: String? = null,
    @SerialName("html_url") val htmlUrl: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubReleaseAsset> = emptyList()
)

@Serializable
data class GitHubReleaseAsset(
    val id: Long = 0L,
    val name: String = "",
    val url: String = "",
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    val size: Long = 0L,
    @SerialName("content_type") val contentType: String = ""
)

data class AvailableUpdate(
    val versionName: String,
    val releaseName: String,
    val releaseNotes: String,
    val apkName: String,
    val apkSizeBytes: Long,
    val apiAssetUrl: String,
    val browserDownloadUrl: String,
    val htmlUrl: String
)

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val update: AvailableUpdate) : UpdateCheckResult
    data class UpToDate(val currentVersion: String) : UpdateCheckResult
    data object PrivateRepoAuthNeeded : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

sealed interface InstallIntentResult {
    data class ReadyToInstall(val intent: Intent) : InstallIntentResult
    data class NeedsUnknownSourcesPermission(val settingsIntent: Intent) : InstallIntentResult
}
