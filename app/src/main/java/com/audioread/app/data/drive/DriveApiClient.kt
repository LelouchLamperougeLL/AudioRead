package com.audioread.app.data.drive

import com.audioread.app.data.parser.ByteRangeReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

interface DriveApi {
    suspend fun listChildren(folderId: String): List<DriveFile>
    suspend fun listRootFolders(): List<DriveFile>
    suspend fun listSharedWithMeFolders(): List<DriveFile>
    suspend fun getFileMetadata(fileId: String): DriveFile
    suspend fun downloadText(fileId: String): String
    suspend fun downloadFile(
        fileId: String,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> }
    )
    fun mediaStreamUrl(fileId: String): String
    fun createRangeReader(fileId: String): ByteRangeReader
}

class DriveApiException(
    val code: Int,
    message: String
) : IOException(message)

class OkHttpDriveApiClient(
    private val okHttpClient: OkHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL
) : DriveApi {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override suspend fun listChildren(folderId: String): List<DriveFile> {
        val safeId = sanitizeDriveId(folderId)
        val query = "'$safeId' in parents and trashed = false"
        return queryAllPages(
            q = query,
            orderBy = "folder,name"
        )
    }

    override suspend fun listRootFolders(): List<DriveFile> {
        val query = "'root' in parents and trashed = false and " +
            "(mimeType = '${DriveFile.MIME_FOLDER}' or mimeType = '${DriveFile.MIME_SHORTCUT}')"
        return queryAllPages(q = query, orderBy = "name")
    }

    override suspend fun listSharedWithMeFolders(): List<DriveFile> {
        val query = "sharedWithMe = true and trashed = false and " +
            "(mimeType = '${DriveFile.MIME_FOLDER}' or mimeType = '${DriveFile.MIME_SHORTCUT}')"
        return queryAllPages(q = query, orderBy = "name")
    }

    override suspend fun getFileMetadata(fileId: String): DriveFile = withContext(Dispatchers.IO) {
        val safeId = sanitizeDriveId(fileId)
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("drive/v3/files")
            .addPathSegment(safeId)
            .addQueryParameter("supportsAllDrives", "true")
            .addQueryParameter("fields", FILE_FIELDS)
            .build()

        val request = Request.Builder().url(url).get().build()
        executeJsonCallWithRetry(request, "Drive metadata failed") { bodyStr ->
            json.decodeFromString<DriveFile>(bodyStr)
        }
    }

    override suspend fun downloadText(fileId: String): String = withContext(Dispatchers.IO) {
        val url = mediaStreamUrl(fileId)
        val request = Request.Builder().url(url).get().build()
        okHttpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw DriveApiException(
                    response.code,
                    "Drive text download failed (${response.code}): ${bodyStr.take(300)}"
                )
            }
            bodyStr
        }
    }

    override suspend fun downloadFile(
        fileId: String,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): Unit = withContext(Dispatchers.IO) {
        destFile.parentFile?.mkdirs()
        val tmpFile = File(destFile.parentFile, "${destFile.name}.tmp")
        if (tmpFile.exists()) tmpFile.delete()

        val url = mediaStreamUrl(fileId)
        val request = Request.Builder().url(url).get().build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val errBody = response.body?.string().orEmpty()
                throw DriveApiException(
                    response.code,
                    "Drive file download failed (${response.code}): ${errBody.take(300)}"
                )
            }
            val body = response.body ?: throw IOException("Empty Drive response body")
            val totalBytes = body.contentLength().coerceAtLeast(0L)
            var readTotal = 0L
            onProgress(0L, totalBytes)

            try {
                body.byteStream().use { input ->
                    tmpFile.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            readTotal += read
                            onProgress(readTotal, totalBytes)
                        }
                    }
                }
                if (destFile.exists()) destFile.delete()
                if (!tmpFile.renameTo(destFile)) {
                    tmpFile.copyTo(destFile, overwrite = true)
                    tmpFile.delete()
                }
            } catch (t: Throwable) {
                tmpFile.delete()
                throw t
            }
        }
    }

    override fun mediaStreamUrl(fileId: String): String {
        val safeId = sanitizeDriveId(fileId)
        return baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("drive/v3/files")
            .addPathSegment(safeId)
            .addQueryParameter("alt", "media")
            .addQueryParameter("supportsAllDrives", "true")
            .build()
            .toString()
    }

    override fun createRangeReader(fileId: String): ByteRangeReader {
        val url = mediaStreamUrl(fileId)
        return ByteRangeReader { offset, length ->
            withContext(Dispatchers.IO) {
                if (length <= 0) return@withContext ByteArray(0)
                val endInclusive = offset + length - 1
                val request = Request.Builder()
                    .url(url)
                    .header("Range", "bytes=$offset-$endInclusive")
                    .get()
                    .build()
                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful && response.code != 206) {
                        throw DriveApiException(
                            response.code,
                            "Range request failed (${response.code})"
                        )
                    }
                    response.body?.bytes() ?: ByteArray(0)
                }
            }
        }
    }

    private suspend fun queryAllPages(
        q: String,
        orderBy: String
    ): List<DriveFile> = withContext(Dispatchers.IO) {
        val results = mutableListOf<DriveFile>()
        var pageToken: String? = null
        do {
            val urlBuilder = baseUrl.toHttpUrl().newBuilder()
                .addPathSegments("drive/v3/files")
                .addQueryParameter("q", q)
                .addQueryParameter("supportsAllDrives", "true")
                .addQueryParameter("includeItemsFromAllDrives", "true")
                .addQueryParameter("pageSize", "1000")
                .addQueryParameter("orderBy", orderBy)
                .addQueryParameter("fields", LIST_FIELDS)
            if (!pageToken.isNullOrBlank()) {
                urlBuilder.addQueryParameter("pageToken", pageToken)
            }
            val request = Request.Builder().url(urlBuilder.build()).get().build()
            val page = executeJsonCallWithRetry(request, "Drive list failed") { bodyStr ->
                json.decodeFromString<DriveFileList>(bodyStr)
            }
            results += page.files
            pageToken = page.nextPageToken
        } while (!pageToken.isNullOrBlank())

        results
    }

    private suspend fun <T> executeJsonCallWithRetry(
        request: Request,
        errorPrefix: String,
        parse: (String) -> T
    ): T {
        val maxAttempts = 4
        var lastError: Exception? = null
        for (attempt in 0 until maxAttempts) {
            var retryDelayMs: Long? = null
            val response = try {
                okHttpClient.newCall(request).execute()
            } catch (e: IOException) {
                lastError = e
                if (attempt >= maxAttempts - 1) throw e
                retryDelayMs = 500L shl attempt
                null
            }

            if (response != null) {
                response.use { res ->
                    val bodyStr = res.body?.string().orEmpty()
                    if (res.isSuccessful) {
                        return parse(bodyStr)
                    }
                    val code = res.code
                    val ex = DriveApiException(
                        code,
                        "$errorPrefix ($code): ${bodyStr.take(300)}"
                    )
                    lastError = ex
                    val isTransient = code == 429 || code == 500 || code == 502 || code == 503 || code == 504
                    if (!isTransient || attempt >= maxAttempts - 1) {
                        throw ex
                    }
                    retryDelayMs = parseRetryAfterMs(res.header("Retry-After")) ?: (500L shl attempt)
                }
            }

            if (retryDelayMs != null) {
                delay(retryDelayMs)
            }
        }
        throw (lastError ?: IOException("$errorPrefix after retries"))
    }

    private fun parseRetryAfterMs(raw: String?): Long? {
        val seconds = raw?.trim()?.toLongOrNull() ?: return null
        return (seconds * 1_000L).coerceIn(500L, 10_000L)
    }

    private fun sanitizeDriveId(raw: String): String {
        return raw.trim().replace("'", "")
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://www.googleapis.com"
        private const val FILE_FIELDS = "id,name,mimeType,size,parents,shortcutDetails,thumbnailLink"
        private const val LIST_FIELDS = "nextPageToken,files($FILE_FIELDS)"

        private val foldersUrlRegex = Regex("""/folders/([A-Za-z0-9_-]{10,})""")
        private val idParamRegex = Regex("""[?&]id=([A-Za-z0-9_-]{10,})""")
        private val rawIdRegex = Regex("""^[A-Za-z0-9_-]{10,}$""")

        fun parseFolderIdFromInput(input: String): String? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null
            foldersUrlRegex.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
            idParamRegex.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
            if (rawIdRegex.matches(trimmed)) return trimmed
            return null
        }
    }
}
