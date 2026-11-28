package com.audioread.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.audioread.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class AppUpdateManager(
    private val appContext: Context,
    baseClient: OkHttpClient? = null,
    private val apiBaseUrl: String = DEFAULT_GITHUB_API_URL
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client: OkHttpClient = baseClient ?: OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val noRedirectClient: OkHttpClient by lazy {
        client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private val updatesDir: File
        get() = File(appContext.cacheDir, "updates").apply { mkdirs() }

    fun effectiveToken(userToken: String): String {
        return userToken.trim().ifEmpty { BuildConfig.GITHUB_UPDATE_TOKEN.trim() }
    }

    suspend fun checkForUpdate(
        currentVersion: String = BuildConfig.VERSION_NAME,
        owner: String = BuildConfig.GITHUB_OWNER,
        repo: String = BuildConfig.GITHUB_REPO,
        token: String = ""
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val url = "${apiBaseUrl.trimEnd('/')}/repos/$owner/$repo/releases/latest"
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "AudioRead-Android")
            .get()

        val cleanToken = token.trim()
        if (cleanToken.isNotEmpty()) {
            reqBuilder.header("Authorization", "Bearer $cleanToken")
        }

        return@withContext try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                when (response.code) {
                    401, 403 -> UpdateCheckResult.PrivateRepoAuthNeeded
                    404 -> {
                        if (cleanToken.isEmpty()) {
                            UpdateCheckResult.PrivateRepoAuthNeeded
                        } else {
                            UpdateCheckResult.UpToDate(currentVersion)
                        }
                    }
                    in 200..299 -> {
                        val bodyStr = response.body?.string().orEmpty()
                        val release = json.decodeFromString<GitHubRelease>(bodyStr)
                        if (release.draft) {
                            return@use UpdateCheckResult.UpToDate(currentVersion)
                        }
                        val remoteVer = release.tagName.trim().removePrefix("v")
                        if (!SemanticVersion.isNewer(remoteVer, currentVersion)) {
                            return@use UpdateCheckResult.UpToDate(currentVersion)
                        }
                        val apkAsset = pickApkAsset(release.assets)
                            ?: return@use UpdateCheckResult.UpToDate(currentVersion)

                        UpdateCheckResult.UpdateAvailable(
                            AvailableUpdate(
                                versionName = remoteVer,
                                releaseName = release.name?.takeIf { it.isNotBlank() } ?: "v$remoteVer",
                                releaseNotes = release.body.orEmpty().trim(),
                                apkName = apkAsset.name,
                                apkSizeBytes = apkAsset.size,
                                apiAssetUrl = apkAsset.url,
                                browserDownloadUrl = apkAsset.browserDownloadUrl,
                                htmlUrl = release.htmlUrl
                            )
                        )
                    }
                    else -> UpdateCheckResult.Error("GitHub update check failed (HTTP ${response.code}).")
                }
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.localizedMessage ?: "Network error while checking for updates.")
        }
    }

    suspend fun downloadApk(
        update: AvailableUpdate,
        token: String = "",
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        clearCachedUpdates()

        val safeVersion = update.versionName.replace(Regex("""[^0-9A-Za-z._-]"""), "_")
        val destFile = File(updatesDir, "AudioRead-$safeVersion.apk")
        val tmpFile = File(updatesDir, "AudioRead-$safeVersion.apk.tmp")

        val cleanToken = token.trim()
        val response = executeDownloadRequest(update, cleanToken)

        response.use { res ->
            if (!res.isSuccessful) {
                throw IOException("Failed to download APK (HTTP ${res.code}).")
            }
            val body = res.body ?: throw IOException("Empty APK download response.")
            val totalBytes = body.contentLength().takeIf { it > 0L } ?: update.apkSizeBytes

            var bytesReadTotal = 0L
            val headerBytes = ByteArray(4)
            var headerCaptured = 0

            onProgress(0L, totalBytes)
            try {
                body.byteStream().use { input ->
                    tmpFile.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (headerCaptured < 4) {
                                val toCopy = minOf(read, 4 - headerCaptured)
                                System.arraycopy(buffer, 0, headerBytes, headerCaptured, toCopy)
                                headerCaptured += toCopy
                            }
                            output.write(buffer, 0, read)
                            bytesReadTotal += read
                            onProgress(bytesReadTotal, totalBytes)
                        }
                    }
                }

                if (headerCaptured < 4 || !isZipMagic(headerBytes)) {
                    tmpFile.delete()
                    throw IOException("Downloaded file is not a valid APK package.")
                }

                if (destFile.exists()) destFile.delete()
                if (!tmpFile.renameTo(destFile)) {
                    tmpFile.copyTo(destFile, overwrite = true)
                    tmpFile.delete()
                }
                destFile
            } catch (t: Throwable) {
                tmpFile.delete()
                throw t
            }
        }
    }

    fun createInstallIntent(context: Context, apkFile: File): InstallIntentResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            )
            return InstallIntentResult.NeedsUnknownSourcesPermission(settingsIntent)
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return InstallIntentResult.ReadyToInstall(installIntent)
    }

    private fun executeDownloadRequest(update: AvailableUpdate, cleanToken: String): Response {
        if (cleanToken.isNotEmpty() && update.apiAssetUrl.isNotBlank()) {
            val apiReq = Request.Builder()
                .url(update.apiAssetUrl)
                .header("Authorization", "Bearer $cleanToken")
                .header("Accept", "application/octet-stream")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "AudioRead-Android")
                .get()
                .build()

            val firstResponse = noRedirectClient.newCall(apiReq).execute()
            if (firstResponse.code in 300..399) {
                val redirectUrl = firstResponse.header("Location")
                firstResponse.close()
                if (redirectUrl.isNullOrBlank()) {
                    throw IOException("GitHub release download redirect had no Location header.")
                }
                // Never forward GitHub Authorization header to S3/CDN redirect target
                val cdnReq = Request.Builder()
                    .url(redirectUrl)
                    .header("User-Agent", "AudioRead-Android")
                    .get()
                    .build()
                return client.newCall(cdnReq).execute()
            }
            return firstResponse
        }

        val publicUrl = update.browserDownloadUrl.ifBlank { update.apiAssetUrl }
        if (publicUrl.isBlank()) {
            throw IOException("Release APK asset URL is missing.")
        }
        val req = Request.Builder()
            .url(publicUrl)
            .header("User-Agent", "AudioRead-Android")
            .get()
            .build()
        return client.newCall(req).execute()
    }

    private fun pickApkAsset(assets: List<GitHubReleaseAsset>): GitHubReleaseAsset? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apks.isEmpty()) return null
        return apks.firstOrNull { it.name.contains("release", ignoreCase = true) } ?: apks.first()
    }

    private fun isZipMagic(bytes: ByteArray): Boolean {
        return bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()
    }

    private fun clearCachedUpdates() {
        updatesDir.listFiles()?.forEach { it.delete() }
    }

    companion object {
        const val DEFAULT_GITHUB_API_URL = "https://api.github.com"
    }
}
