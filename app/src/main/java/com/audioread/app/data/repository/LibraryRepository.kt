package com.audioread.app.data.repository

import android.content.Context
import com.audioread.app.data.db.AudioChapterDao
import com.audioread.app.data.db.AudioChapterEntity
import com.audioread.app.data.db.AudioReadDatabase
import com.audioread.app.data.db.BookDao
import com.audioread.app.data.db.BookEntity
import com.audioread.app.data.db.BookMediaFileDao
import com.audioread.app.data.db.BookMediaFileEntity
import com.audioread.app.data.db.ChapterLinkDao
import com.audioread.app.data.db.ChapterLinkEntity
import com.audioread.app.data.drive.DriveApi
import com.audioread.app.data.drive.LibraryScanner
import com.audioread.app.data.drive.ScanProgress
import com.audioread.app.data.parser.BookMetadataParser
import com.audioread.app.data.parser.ChapterMatcher
import com.audioread.app.data.parser.ChapterTxtParser
import com.audioread.app.data.parser.EpubTocItem
import com.audioread.app.data.parser.Mp4ChapterParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

data class EpubCacheStats(
    val fileCount: Int,
    val totalBytes: Long
)

class LibraryRepository(
    private val appContext: Context,
    private val database: AudioReadDatabase,
    private val driveApi: DriveApi
) {
    private val bookDao: BookDao = database.bookDao()
    private val mediaFileDao: BookMediaFileDao = database.bookMediaFileDao()
    private val chapterDao: AudioChapterDao = database.audioChapterDao()
    private val linkDao: ChapterLinkDao = database.chapterLinkDao()

    private val scanner = LibraryScanner(driveApi)
    private val epubsDir: File
        get() = File(appContext.filesDir, "epubs").apply { mkdirs() }

    fun observeAllBooks(): Flow<List<BookEntity>> = bookDao.observeAllBooks()

    fun observeMostRecentBook(): Flow<BookEntity?> = bookDao.observeMostRecentBook()

    fun observeBook(bookId: String): Flow<BookEntity?> = bookDao.observeBook(bookId)

    fun observeMediaFiles(bookId: String): Flow<List<BookMediaFileEntity>> =
        mediaFileDao.observeFilesForBook(bookId)

    fun observeAudioChapters(bookId: String, audioKey: String): Flow<List<AudioChapterEntity>> =
        chapterDao.observeChapters(bookId, audioKey)

    fun observeChapterLinks(bookId: String, audioKey: String): Flow<List<ChapterLinkEntity>> =
        linkDao.observeLinks(bookId, audioKey)

    suspend fun getBook(bookId: String): BookEntity? = bookDao.getBookById(bookId)

    suspend fun getCachedBookCount(): Int = bookDao.getBookCount()

    suspend fun getMediaFiles(bookId: String): List<BookMediaFileEntity> =
        mediaFileDao.getFilesForBook(bookId)

    suspend fun syncLibrary(
        rootFolderId: String,
        onProgress: (ScanProgress) -> Unit = {}
    ): Int = withContext(Dispatchers.IO) {
        val existingMap = bookDao.getAllBooksOnce().associateBy { it.bookId }
        val scanned = scanner.scanLibrary(
            rootFolderId = rootFolderId,
            existingBooks = existingMap,
            onProgress = onProgress
        )

        val scannedIds = scanned.map { it.book.bookId }.toSet()
        val staleIds = existingMap.keys.filter { it !in scannedIds }
        if (staleIds.isNotEmpty()) {
            bookDao.deleteBooksByIds(staleIds)
        }

        if (scanned.isNotEmpty()) {
            bookDao.upsertBooks(scanned.map { it.book })
            for (item in scanned) {
                mediaFileDao.replaceForBook(item.book.bookId, item.mediaFiles)
            }
        }
        scanned.size
    }

    suspend fun ensureEpubCached(
        bookId: String,
        epubFileId: String,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        val destFile = File(epubsDir, "$epubFileId.epub")
        if (destFile.exists() && destFile.length() > 0L) {
            bookDao.updateSelectedEpubAndCache(bookId, epubFileId, destFile.absolutePath)
            return@withContext destFile
        }
        driveApi.downloadFile(epubFileId, destFile, onProgress)
        bookDao.updateSelectedEpubAndCache(bookId, epubFileId, destFile.absolutePath)
        destFile
    }

    suspend fun ensureAudioChaptersLoaded(
        book: BookEntity
    ): List<AudioChapterEntity> = withContext(Dispatchers.IO) {
        val audioKey = book.selectedAudioKey ?: return@withContext emptyList()
        val existing = chapterDao.getChapters(book.bookId, audioKey)
        if (existing.isNotEmpty()) return@withContext existing

        val files = mediaFileDao.getFilesForBook(book.bookId)
        val loadedChapters: List<AudioChapterEntity> = when (book.audioType) {
            BookEntity.AUDIO_TYPE_SINGLE_M4B -> {
                val m4b = files.firstOrNull {
                    it.role == BookMediaFileEntity.ROLE_M4B && it.fileId == audioKey
                } ?: files.firstOrNull { it.role == BookMediaFileEntity.ROLE_M4B }
                    ?: return@withContext emptyList()

                val txtId = m4b.pairedChapterTxtFileId
                val parsed = if (!txtId.isNullOrBlank()) {
                    val txtContent = runCatching { driveApi.downloadText(txtId) }.getOrNull()
                    if (!txtContent.isNullOrBlank()) {
                        ChapterTxtParser.parse(txtContent, book.audioDurationMs)
                    } else {
                        emptyList()
                    }
                } else {
                    emptyList()
                }.ifEmpty {
                    runCatching {
                        Mp4ChapterParser.parse(driveApi.createRangeReader(m4b.fileId), book.audioDurationMs)
                    }.getOrDefault(emptyList())
                }

                parsed.map { ch ->
                    AudioChapterEntity(
                        bookId = book.bookId,
                        audioKey = audioKey,
                        chapterIndex = ch.index,
                        title = ch.title,
                        trackIndex = 0,
                        startMs = ch.startMs,
                        endMs = ch.endMs
                    )
                }
            }
            BookEntity.AUDIO_TYPE_MULTI_FILE -> {
                val tracks = files
                    .filter { it.role == BookMediaFileEntity.ROLE_AUDIO_TRACK }
                    .sortedBy { it.sortOrder }
                tracks.mapIndexed { idx, track ->
                    AudioChapterEntity(
                        bookId = book.bookId,
                        audioKey = audioKey,
                        chapterIndex = idx,
                        title = BookMetadataParser.stripExtension(track.fileName),
                        trackIndex = idx,
                        startMs = 0L,
                        endMs = 0L
                    )
                }
            }
            else -> emptyList()
        }

        if (loadedChapters.isNotEmpty()) {
            chapterDao.replaceChapters(book.bookId, audioKey, loadedChapters)
        }
        loadedChapters
    }

    suspend fun computeAndSaveChapterLinks(
        bookId: String,
        audioKey: String,
        epubToc: List<EpubTocItem>
    ): List<ChapterLinkEntity> = withContext(Dispatchers.IO) {
        val audioChapters = chapterDao.getChapters(bookId, audioKey)
        if (audioChapters.isEmpty() || epubToc.isEmpty()) {
            return@withContext linkDao.getLinks(bookId, audioKey)
        }
        val existingLinks = linkDao.getLinks(bookId, audioKey)
        val manualLinks = existingLinks.filter { it.isManualOverride }
        val merged = ChapterMatcher.matchChapters(
            bookId = bookId,
            audioKey = audioKey,
            audioChapters = audioChapters,
            epubToc = epubToc,
            existingManualLinks = manualLinks
        )
        val autoOnly = merged.filter { !it.isManualOverride }
        linkDao.replaceAutoLinksPreservingManual(bookId, audioKey, autoOnly)
        linkDao.getLinks(bookId, audioKey)
    }

    suspend fun setManualChapterLink(
        bookId: String,
        audioKey: String,
        epubItem: EpubTocItem,
        audioChapter: AudioChapterEntity
    ) = withContext(Dispatchers.IO) {
        linkDao.setManualLink(
            ChapterLinkEntity(
                bookId = bookId,
                audioKey = audioKey,
                epubChapterHref = epubItem.href,
                epubChapterTitle = epubItem.label,
                audioChapterIndex = audioChapter.chapterIndex,
                audioChapterTitle = audioChapter.title,
                audioTrackIndex = audioChapter.trackIndex,
                audioStartMs = audioChapter.startMs,
                audioEndMs = audioChapter.endMs,
                isManualOverride = true
            )
        )
    }

    suspend fun selectBookEditions(
        bookId: String,
        epubFileId: String?,
        audioKey: String?
    ) = withContext(Dispatchers.IO) {
        val current = bookDao.getBookById(bookId) ?: return@withContext
        if (epubFileId != null && epubFileId != current.selectedEpubFileId) {
            val cached = File(epubsDir, "$epubFileId.epub")
            bookDao.updateSelectedEpubAndCache(
                bookId = bookId,
                epubFileId = epubFileId,
                localPath = cached.takeIf { it.exists() && it.length() > 0L }?.absolutePath
            )
        }
        if (audioKey != null && audioKey != current.selectedAudioKey) {
            bookDao.updateSelectedAudio(bookId, audioKey)
            val updated = bookDao.getBookById(bookId)
            val m4bCover = mediaFileDao.getFilesForBook(bookId).firstOrNull {
                it.role == BookMediaFileEntity.ROLE_M4B && it.fileId == audioKey
            }
            if (updated != null && m4bCover?.pairedCoverFileId != null) {
                bookDao.upsertBook(
                    updated.copy(
                        coverDriveFileId = m4bCover.pairedCoverFileId,
                        coverThumbnailLink = m4bCover.pairedCoverThumbnailLink ?: updated.coverThumbnailLink
                    )
                )
            }
        }
    }

    suspend fun updateReadingProgress(
        bookId: String,
        cfi: String,
        fraction: Float,
        chapterLabel: String?
    ) {
        bookDao.updateReadingProgress(
            bookId = bookId,
            cfi = cfi,
            fraction = fraction,
            chapterLabel = chapterLabel,
            openedEpochMs = System.currentTimeMillis()
        )
    }

    suspend fun updateAudioProgress(
        bookId: String,
        trackIndex: Int,
        positionMs: Long,
        durationMs: Long,
        speed: Float
    ) {
        bookDao.updateAudioProgress(
            bookId = bookId,
            trackIndex = trackIndex,
            positionMs = positionMs,
            durationMs = durationMs,
            speed = speed,
            openedEpochMs = System.currentTimeMillis()
        )
    }

    suspend fun updatePlaybackSpeed(bookId: String, speed: Float) {
        bookDao.updatePlaybackSpeed(bookId, speed)
    }

    suspend fun getEpubCacheStats(): EpubCacheStats = withContext(Dispatchers.IO) {
        val files = epubsDir.listFiles()?.filter { it.isFile && it.extension.equals("epub", ignoreCase = true) }.orEmpty()
        EpubCacheStats(
            fileCount = files.size,
            totalBytes = files.sumOf { it.length() }
        )
    }

    suspend fun clearEpubCache() = withContext(Dispatchers.IO) {
        epubsDir.listFiles()?.forEach { it.delete() }
        bookDao.clearAllEpubCachePaths()
    }

    fun epubAssetRelativeUrl(epubFileId: String): String {
        return "https://appassets.androidplatform.net/epubs/$epubFileId.epub"
    }

    fun audioMediaStreamUrls(book: BookEntity, files: List<BookMediaFileEntity>): List<Pair<String, String>> {
        return when (book.audioType) {
            BookEntity.AUDIO_TYPE_SINGLE_M4B -> {
                val m4b = files.firstOrNull {
                    it.role == BookMediaFileEntity.ROLE_M4B && it.fileId == book.selectedAudioKey
                } ?: files.firstOrNull { it.role == BookMediaFileEntity.ROLE_M4B }
                if (m4b != null) {
                    listOf(driveApi.mediaStreamUrl(m4b.fileId) to book.title)
                } else {
                    emptyList()
                }
            }
            BookEntity.AUDIO_TYPE_MULTI_FILE -> {
                files.filter { it.role == BookMediaFileEntity.ROLE_AUDIO_TRACK }
                    .sortedBy { it.sortOrder }
                    .map { driveApi.mediaStreamUrl(it.fileId) to BookMetadataParser.stripExtension(it.fileName) }
            }
            else -> emptyList()
        }
    }
}
