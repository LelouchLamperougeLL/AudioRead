package com.audioread.app.data.repository

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.audioread.app.data.db.AudioChapterDao
import com.audioread.app.data.db.AudioChapterEntity
import com.audioread.app.data.db.AudioReadDatabase
import com.audioread.app.data.db.BookDao
import com.audioread.app.data.db.BookEntity
import com.audioread.app.data.db.BookMediaFileDao
import com.audioread.app.data.db.BookMediaFileEntity
import com.audioread.app.data.db.BookmarkDao
import com.audioread.app.data.db.BookmarkEntity
import com.audioread.app.data.db.ChapterLinkDao
import com.audioread.app.data.db.ChapterLinkEntity
import com.audioread.app.data.db.HighlightDao
import com.audioread.app.data.db.HighlightEntity
import com.audioread.app.data.db.VocabularyDao
import com.audioread.app.data.db.VocabularyEntity
import androidx.room.withTransaction
import com.audioread.app.data.drive.DriveApi
import com.audioread.app.data.drive.LibraryScanner
import com.audioread.app.data.drive.ScanProgress
import com.audioread.app.data.drive.ScannedBookResult
import com.audioread.app.data.local.LocalLibraryScanner
import com.audioread.app.data.local.LocalMediaIds
import com.audioread.app.data.parser.BookMetadataParser
import com.audioread.app.data.parser.ByteRangeReader
import com.audioread.app.data.parser.ChapterMatcher
import com.audioread.app.data.parser.ChapterTxtParser
import com.audioread.app.data.parser.CoverArtUtils
import com.audioread.app.data.parser.EpubTocItem
import com.audioread.app.data.parser.Mp4ChapterParser
import com.audioread.app.data.parser.Mp4CoverArtExtractor
import com.audioread.app.data.prefs.LocalLibraryFolder
import com.audioread.app.ui.library.MultiFileAudioSummary
import com.audioread.app.ui.library.MultiFileTrackInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer

data class EpubCacheStats(
    val fileCount: Int,
    val totalBytes: Long
)

data class LibrarySyncSummary(
    val driveBookCount: Int = 0,
    val localBookCount: Int = 0,
    val warnings: List<String> = emptyList()
)

internal fun mergeScannedBookMetadata(
    existing: BookEntity?,
    scanned: BookEntity,
    validEpubIds: Set<String>,
    validAudioKeys: Set<String>
): BookEntity {
    if (existing == null) return scanned
    val mergedEpub = existing.selectedEpubFileId?.takeIf { it in validEpubIds }
        ?: scanned.selectedEpubFileId
    val mergedAudioValid = existing.selectedAudioKey?.takeIf { it in validAudioKeys }
    val mergedAudioKey = mergedAudioValid ?: scanned.selectedAudioKey
    val mergedAudioType = if (mergedAudioValid != null) existing.audioType else scanned.audioType
    return scanned.copy(
        author = scanned.author ?: existing.author,
        coverDriveFileId = scanned.coverDriveFileId ?: existing.coverDriveFileId,
        coverThumbnailLink = scanned.coverThumbnailLink ?: existing.coverThumbnailLink,
        selectedEpubFileId = mergedEpub,
        selectedAudioKey = mergedAudioKey,
        audioType = mergedAudioType
    )
}

internal fun isLocalBookSafeToPrune(
    mediaFileIds: List<String>,
    configuredFolders: List<LocalLibraryFolder>,
    reachableRootTreeUris: Set<String>,
    unreachableRootTreeUris: Set<String>
): Boolean {
    if (unreachableRootTreeUris.isEmpty()) return true
    if (mediaFileIds.isEmpty()) return false
    val extractedUris = mediaFileIds.map { LocalMediaIds.extractLocalUri(it) }
    fun belongsToTree(treeUri: String): Boolean {
        val clean = treeUri.trimEnd('/')
        return extractedUris.any { uri ->
            uri == clean || uri.startsWith("$clean/") || uri.startsWith("$clean?")
        }
    }
    if (unreachableRootTreeUris.any { belongsToTree(it) }) return false
    if (reachableRootTreeUris.any { belongsToTree(it) }) return true
    val configuredTrees = configuredFolders.map { it.treeUri }
    val belongsToAnyConfigured = configuredTrees.any { belongsToTree(it) }
    return !belongsToAnyConfigured
}

class LibraryRepository(
    private val appContext: Context,
    private val database: AudioReadDatabase,
    private val driveApi: DriveApi
) {
    private val bookDao: BookDao = database.bookDao()
    private val mediaFileDao: BookMediaFileDao = database.bookMediaFileDao()
    private val chapterDao: AudioChapterDao = database.audioChapterDao()
    private val linkDao: ChapterLinkDao = database.chapterLinkDao()
    private val highlightDao: HighlightDao = database.highlightDao()
    private val bookmarkDao: BookmarkDao = database.bookmarkDao()
    private val vocabularyDao: VocabularyDao = database.vocabularyDao()

    private val scanner = LibraryScanner(driveApi)
    private val epubsDir: File
        get() = File(appContext.filesDir, "epubs").apply { mkdirs() }
    private val coversDir: File
        get() = File(appContext.filesDir, "covers").apply { mkdirs() }
    private val localScanner by lazy { LocalLibraryScanner(appContext, coversDir) }

    fun observeAllBooks(): Flow<List<BookEntity>> = bookDao.observeAllBooks()

    fun observeMostRecentBook(): Flow<BookEntity?> = bookDao.observeMostRecentBook()

    fun observeBook(bookId: String): Flow<BookEntity?> = bookDao.observeBook(bookId)

    fun observeMediaFiles(bookId: String): Flow<List<BookMediaFileEntity>> =
        mediaFileDao.observeFilesForBook(bookId)

    fun observeAudioChapters(bookId: String, audioKey: String): Flow<List<AudioChapterEntity>> =
        chapterDao.observeChapters(bookId, audioKey)

    fun observeHighlightsForBook(bookId: String): Flow<List<HighlightEntity>> =
        highlightDao.observeForBook(bookId)

    fun observeHighlightsForEdition(bookId: String, epubFileId: String): Flow<List<HighlightEntity>> =
        highlightDao.observeForEdition(bookId, epubFileId)

    suspend fun getHighlightsForBookOnce(bookId: String): List<HighlightEntity> =
        highlightDao.getForBookOnce(bookId)

    suspend fun saveHighlight(
        bookId: String,
        epubFileId: String?,
        cfi: String,
        text: String,
        note: String?,
        style: String,
        color: String,
        chapterLabel: String?,
        progressFraction: Float?
    ): HighlightEntity {
        val now = System.currentTimeMillis()
        val existing = highlightDao.getByCfi(bookId, cfi)
        val cleanNote = note?.trim()?.ifEmpty { null }
        val entity = HighlightEntity(
            id = existing?.id ?: 0L,
            bookId = bookId,
            epubFileId = epubFileId ?: existing?.epubFileId,
            cfi = cfi,
            text = text.ifBlank { existing?.text.orEmpty() },
            note = cleanNote,
            style = style,
            color = color,
            chapterLabel = chapterLabel ?: existing?.chapterLabel,
            progressFraction = progressFraction ?: existing?.progressFraction,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now
        )
        val rowId = highlightDao.upsert(entity)
        return if (entity.id != 0L) entity else entity.copy(id = rowId)
    }

    suspend fun updateHighlight(highlight: HighlightEntity) {
        highlightDao.update(
            highlight.copy(
                note = highlight.note?.trim()?.ifEmpty { null },
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteHighlight(id: Long) {
        highlightDao.deleteById(id)
    }

    suspend fun deleteHighlightByCfi(bookId: String, cfi: String) {
        highlightDao.deleteByCfi(bookId, cfi)
    }

    fun observeBookmarksForBook(bookId: String): Flow<List<BookmarkEntity>> =
        bookmarkDao.observeForBook(bookId)

    suspend fun saveBookmark(bookmark: BookmarkEntity): Long =
        bookmarkDao.insert(bookmark)

    suspend fun deleteBookmark(id: Long) {
        bookmarkDao.deleteById(id)
    }

    fun observeVocabulary(): Flow<List<VocabularyEntity>> =
        vocabularyDao.observeAll()

    suspend fun saveVocabulary(entry: VocabularyEntity): Long =
        vocabularyDao.upsert(entry)

    suspend fun deleteVocabulary(id: Long) {
        vocabularyDao.deleteById(id)
    }

    fun observeMultiFileSummaries(): Flow<Map<String, MultiFileAudioSummary>> {
        return combine(
            mediaFileDao.observeAllAudioTrackSizes(),
            chapterDao.observeAllTrackZeroChapters()
        ) { trackRows, durationRows ->
            val durationsByBookAndTrack = durationRows
                .filter { it.audioKey == LibraryScanner.MULTI_FILE_AUDIO_KEY && it.endMs > 0L }
                .associateBy({ it.bookId to it.trackIndex }, { it.endMs })

            trackRows
                .groupBy { it.bookId }
                .mapValues { (bookId, files) ->
                    MultiFileAudioSummary(
                        tracks = files.sortedBy { it.sortOrder }.mapIndexed { idx, file ->
                            MultiFileTrackInfo(
                                trackIndex = idx,
                                durationMs = durationsByBookAndTrack[bookId to idx] ?: 0L,
                                sizeBytes = file.sizeBytes
                            )
                        }
                    )
                }
        }
    }

    suspend fun updateMultiFileTrackDuration(
        bookId: String,
        audioKey: String,
        trackIndex: Int,
        durationMs: Long
    ) {
        if (durationMs <= 0L) return
        chapterDao.updateTrackDuration(
            bookId = bookId,
            audioKey = audioKey,
            trackIndex = trackIndex,
            endMs = durationMs
        )
    }

    fun observeChapterLinks(bookId: String, audioKey: String): Flow<List<ChapterLinkEntity>> =
        linkDao.observeLinks(bookId, audioKey)

    suspend fun getBook(bookId: String): BookEntity? = bookDao.getBookById(bookId)

    suspend fun getCachedBookCount(): Int = bookDao.getBookCount()

    suspend fun getMediaFiles(bookId: String): List<BookMediaFileEntity> =
        mediaFileDao.getFilesForBook(bookId)

    suspend fun syncLibrary(
        rootFolderId: String,
        onProgress: (ScanProgress) -> Unit = {},
        defaultPlaybackSpeed: Float = 1.0f
    ): Int = syncLibraryWithWarnings(rootFolderId, defaultPlaybackSpeed, onProgress).first

    private suspend fun syncLibraryWithWarnings(
        rootFolderId: String,
        defaultPlaybackSpeed: Float,
        onProgress: (ScanProgress) -> Unit
    ): Pair<Int, List<String>> = withContext(Dispatchers.IO) {
        val preScanMap = bookDao.getAllBooksOnce()
            .filterNot { LocalMediaIds.isLocalId(it.bookId) }
            .associateBy { it.bookId }
        val outcome = scanner.scanLibraryDetailed(
            rootFolderId = rootFolderId,
            existingBooks = preScanMap,
            defaultPlaybackSpeed = defaultPlaybackSpeed,
            onProgress = onProgress
        )

        val scannedIds = outcome.books.map { it.book.bookId }.toSet()
        database.withTransaction {
            val liveMap = bookDao.getAllBooksOnce()
                .filterNot { LocalMediaIds.isLocalId(it.bookId) }
                .associateBy { it.bookId }

            if (!outcome.hadErrors) {
                val staleDriveIds = liveMap.keys.filter { it !in scannedIds }
                if (staleDriveIds.isNotEmpty()) {
                    bookDao.deleteBooksByIds(staleDriveIds)
                }
            }

            persistScannedBooksLocked(outcome.books, liveMap)
        }
        outcome.books.size to outcome.errorMessages
    }

    suspend fun syncLocalLibraries(
        localFolders: List<LocalLibraryFolder>,
        onProgress: (ScanProgress) -> Unit = {},
        defaultPlaybackSpeed: Float = 1.0f
    ): Int = syncLocalLibrariesWithWarnings(localFolders, defaultPlaybackSpeed, onProgress).first

    private suspend fun syncLocalLibrariesWithWarnings(
        localFolders: List<LocalLibraryFolder>,
        defaultPlaybackSpeed: Float,
        onProgress: (ScanProgress) -> Unit
    ): Pair<Int, List<String>> = withContext(Dispatchers.IO) {
        val preScanLocalMap = bookDao.getAllBooksOnce()
            .filter { LocalMediaIds.isLocalId(it.bookId) }
            .associateBy { it.bookId }

        if (localFolders.isEmpty()) {
            database.withTransaction {
                val liveLocalIds = bookDao.getAllBooksOnce()
                    .filter { LocalMediaIds.isLocalId(it.bookId) }
                    .map { it.bookId }
                if (liveLocalIds.isNotEmpty()) {
                    bookDao.deleteBooksByIds(liveLocalIds)
                }
            }
            return@withContext 0 to emptyList()
        }

        val outcome = localScanner.scanFoldersDetailed(
            folders = localFolders,
            existingBooks = preScanLocalMap,
            defaultPlaybackSpeed = defaultPlaybackSpeed,
            onProgress = onProgress
        )

        val scannedIds = outcome.books.map { it.book.bookId }.toSet()
        database.withTransaction {
            val liveLocalMap = bookDao.getAllBooksOnce()
                .filter { LocalMediaIds.isLocalId(it.bookId) }
                .associateBy { it.bookId }

            val staleCandidateIds = liveLocalMap.keys.filter { it !in scannedIds }
            if (staleCandidateIds.isNotEmpty()) {
                val allMediaByBook = mediaFileDao.getAllMediaFilesOnce().groupBy { it.bookId }
                val safeToPrune = staleCandidateIds.filter { id ->
                    val fileIds = allMediaByBook[id]?.map { it.fileId }.orEmpty()
                    isLocalBookSafeToPrune(
                        mediaFileIds = fileIds,
                        configuredFolders = localFolders,
                        reachableRootTreeUris = outcome.reachableRootTreeUris,
                        unreachableRootTreeUris = outcome.unreachableRootTreeUris
                    )
                }
                if (safeToPrune.isNotEmpty()) {
                    bookDao.deleteBooksByIds(safeToPrune)
                }
            }

            persistScannedBooksLocked(outcome.books, liveLocalMap)
        }

        val warnings = if (outcome.unreachableRootNames.isNotEmpty()) {
            listOf("Skipped unreachable local folder(s): ${outcome.unreachableRootNames.joinToString(", ")}")
        } else {
            emptyList()
        }
        outcome.books.size to warnings
    }

    private suspend fun persistScannedBooksLocked(
        scannedBooks: List<ScannedBookResult>,
        liveMap: Map<String, BookEntity>
    ) {
        if (scannedBooks.isEmpty()) return
        val newInserts = mutableListOf<BookEntity>()
        for (item in scannedBooks) {
            val existing = liveMap[item.book.bookId]
            val validEpubIds = item.mediaFiles
                .filter { it.role == BookMediaFileEntity.ROLE_EPUB }
                .map { it.fileId }
                .toSet()
            val validAudioKeys = when (item.book.audioType) {
                BookEntity.AUDIO_TYPE_SINGLE_M4B -> item.mediaFiles
                    .filter { it.role == BookMediaFileEntity.ROLE_M4B }
                    .map { it.fileId }
                    .toSet()
                BookEntity.AUDIO_TYPE_MULTI_FILE -> setOf(LibraryScanner.MULTI_FILE_AUDIO_KEY)
                else -> emptySet()
            }
            if (existing == null) {
                newInserts += item.book
            } else {
                val merged = mergeScannedBookMetadata(existing, item.book, validEpubIds, validAudioKeys)
                val selectedM4b = item.mediaFiles.firstOrNull {
                    it.role == BookMediaFileEntity.ROLE_M4B && it.fileId == merged.selectedAudioKey
                }
                val finalCoverId = selectedM4b?.pairedCoverFileId ?: merged.coverDriveFileId
                val finalCoverThumb = selectedM4b?.pairedCoverThumbnailLink ?: merged.coverThumbnailLink
                bookDao.updateBookScanMetadata(
                    bookId = merged.bookId,
                    title = merged.title,
                    rawFolderName = merged.rawFolderName,
                    author = merged.author,
                    year = merged.year,
                    seriesPath = merged.seriesPath,
                    seriesSortKey = merged.seriesSortKey,
                    bookSortKey = merged.bookSortKey,
                    coverDriveFileId = finalCoverId,
                    coverThumbnailLink = finalCoverThumb,
                    hasMapsSubfolder = merged.hasMapsSubfolder,
                    selectedEpubFileId = merged.selectedEpubFileId,
                    selectedAudioKey = merged.selectedAudioKey,
                    audioType = merged.audioType,
                    syncedEpochMs = merged.syncedEpochMs
                )
            }
        }
        if (newInserts.isNotEmpty()) {
            bookDao.insertBooksIgnore(newInserts)
        }
        for (item in scannedBooks) {
            mediaFileDao.replaceForBook(item.book.bookId, item.mediaFiles)
        }
    }

    suspend fun syncAllSources(
        rootFolderId: String?,
        localFolders: List<LocalLibraryFolder>,
        defaultPlaybackSpeed: Float = 1.0f,
        onProgress: (ScanProgress) -> Unit = {}
    ): LibrarySyncSummary = withContext(Dispatchers.IO) {
        val warnings = mutableListOf<String>()
        var driveCount = 0
        var localCount = 0

        if (!rootFolderId.isNullOrBlank()) {
            try {
                val (count, driveWarnings) = syncLibraryWithWarnings(
                    rootFolderId = rootFolderId,
                    defaultPlaybackSpeed = defaultPlaybackSpeed,
                    onProgress = onProgress
                )
                driveCount = count
                warnings += driveWarnings
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                warnings += "Drive sync failed: ${e.localizedMessage ?: "error"}"
            }
        }

        try {
            val (count, localWarnings) = syncLocalLibrariesWithWarnings(
                localFolders = localFolders,
                defaultPlaybackSpeed = defaultPlaybackSpeed,
                onProgress = onProgress
            )
            localCount = count
            warnings += localWarnings
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            warnings += "Local sync failed: ${e.localizedMessage ?: "error"}"
        }

        LibrarySyncSummary(
            driveBookCount = driveCount,
            localBookCount = localCount,
            warnings = warnings
        )
    }

    suspend fun syncAllLibraries(
        rootFolderId: String?,
        localFolders: List<LocalLibraryFolder>,
        onProgress: (ScanProgress) -> Unit = {}
    ): Int {
        val summary = syncAllSources(rootFolderId, localFolders, 1.0f, onProgress)
        return summary.driveBookCount + summary.localBookCount
    }

    suspend fun ensureEpubCached(
        bookId: String,
        epubFileId: String,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        val destFile = File(epubsDir, LocalMediaIds.epubCacheFileName(epubFileId))
        if (destFile.exists() && destFile.length() > 0L) {
            bookDao.updateSelectedEpubAndCache(bookId, epubFileId, destFile.absolutePath)
            return@withContext destFile
        }
        if (LocalMediaIds.isLocalId(epubFileId)) {
            copyLocalDocumentToFile(
                documentUriStr = LocalMediaIds.extractLocalUri(epubFileId),
                destFile = destFile,
                onProgress = onProgress
            )
        } else {
            driveApi.downloadFile(epubFileId, destFile, onProgress)
        }
        bookDao.updateSelectedEpubAndCache(bookId, epubFileId, destFile.absolutePath)
        destFile
    }

    /**
     * Downloads (Drive) or copies (local) a file from a book's Sync/ folder into
     * filesDir/sync. Regenerated files get new Drive ids, so the cache key is the file id;
     * a size mismatch (a local file rewritten in place) forces a fresh copy.
     */
    suspend fun ensureSyncFileCached(
        file: BookMediaFileEntity,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        val dir = File(appContext.filesDir, "sync").apply { mkdirs() }
        val ext = file.fileName.substringAfterLast('.', "bin").lowercase()
        val dest = File(dir, "${LocalMediaIds.sha256Hex(file.fileId).take(24)}.$ext")
        val sizeMatches = file.sizeBytes <= 0L || dest.length() == file.sizeBytes
        if (dest.exists() && dest.length() > 0L && sizeMatches) return@withContext dest
        if (LocalMediaIds.isLocalId(file.fileId)) {
            copyLocalDocumentToFile(
                documentUriStr = LocalMediaIds.extractLocalUri(file.fileId),
                destFile = dest,
                onProgress = onProgress
            )
        } else {
            driveApi.downloadFile(file.fileId, dest, onProgress)
        }
        dest
    }

    private fun copyLocalDocumentToFile(
        documentUriStr: String,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ) {
        val uri = Uri.parse(documentUriStr)
        destFile.parentFile?.mkdirs()
        val tmpFile = File(destFile.parentFile, "${destFile.name}.tmp")
        if (tmpFile.exists()) tmpFile.delete()
        val totalBytes = appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use {
            it.length.takeIf { len -> len > 0L } ?: 0L
        } ?: 0L
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw java.io.IOException("Cannot open local EPUB: $documentUriStr")
        var copied = 0L
        onProgress(0L, totalBytes)
        input.use { src ->
            tmpFile.outputStream().use { out ->
                val buf = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = src.read(buf)
                    if (read < 0) break
                    out.write(buf, 0, read)
                    copied += read
                    onProgress(copied, totalBytes)
                }
            }
        }
        if (destFile.exists()) destFile.delete()
        if (!tmpFile.renameTo(destFile)) {
            tmpFile.copyTo(destFile, overwrite = true)
            tmpFile.delete()
        }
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
                    val txtContent = runCatching {
                        if (LocalMediaIds.isLocalId(txtId)) {
                            appContext.contentResolver.openInputStream(Uri.parse(LocalMediaIds.extractLocalUri(txtId)))
                                ?.bufferedReader()
                                ?.use { it.readText() }
                        } else {
                            driveApi.downloadText(txtId)
                        }
                    }.getOrNull()
                    if (!txtContent.isNullOrBlank()) {
                        ChapterTxtParser.parse(txtContent, book.audioDurationMs)
                    } else {
                        emptyList()
                    }
                } else {
                    emptyList()
                }.ifEmpty {
                    runCatching {
                        val reader = createByteRangeReader(m4b.fileId)
                        Mp4ChapterParser.parse(reader, book.audioDurationMs)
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
            val cached = File(epubsDir, LocalMediaIds.epubCacheFileName(epubFileId))
            bookDao.updateSelectedEpubAndCache(
                bookId = bookId,
                epubFileId = epubFileId,
                localPath = cached.takeIf { it.exists() && it.length() > 0L }?.absolutePath
            )
        }
        if (audioKey != null && audioKey != current.selectedAudioKey) {
            bookDao.updateSelectedAudio(bookId, audioKey)
            val m4bCover = mediaFileDao.getFilesForBook(bookId).firstOrNull {
                it.role == BookMediaFileEntity.ROLE_M4B && it.fileId == audioKey
            }
            if (m4bCover?.pairedCoverFileId != null) {
                bookDao.updateBookCover(
                    bookId = bookId,
                    coverDriveFileId = m4bCover.pairedCoverFileId,
                    coverThumbnailLink = m4bCover.pairedCoverThumbnailLink ?: current.coverThumbnailLink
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
        return "https://appassets.androidplatform.net/epubs/${LocalMediaIds.epubCacheFileName(epubFileId)}"
    }

    fun resolveHighResBookCoverUrl(book: BookEntity): String? {
        val coverId = book.coverDriveFileId
        if (!coverId.isNullOrBlank()) {
            return if (LocalMediaIds.isLocalId(coverId)) {
                LocalMediaIds.extractLocalUri(coverId)
            } else {
                driveApi.mediaStreamUrl(coverId)
            }
        }
        return CoverArtUtils.upgradeDriveThumbnailUrl(book.coverThumbnailLink, 1200)
    }

    fun getCachedMediaCoverPath(bookId: String, audioKey: String): String? {
        val file = File(coversDir, LocalMediaIds.mediaCoverCacheFileName(bookId, audioKey))
        return file.takeIf { it.exists() && it.length() > 12L }?.absolutePath
    }

    suspend fun saveEmbeddedMediaCover(
        bookId: String,
        audioKey: String,
        bytes: ByteArray
    ): String? = withContext(Dispatchers.IO) {
        if (!CoverArtUtils.looksLikeValidImage(bytes)) return@withContext null
        coversDir.mkdirs()
        val dest = File(coversDir, LocalMediaIds.mediaCoverCacheFileName(bookId, audioKey))
        dest.writeBytes(bytes)
        dest.absolutePath
    }

    suspend fun extractAndCacheMediaCover(
        book: BookEntity,
        files: List<BookMediaFileEntity>
    ): String? = withContext(Dispatchers.IO) {
        val audioKey = book.selectedAudioKey ?: return@withContext null
        getCachedMediaCoverPath(book.bookId, audioKey)?.let { return@withContext it }

        val targetFileId = when (book.audioType) {
            BookEntity.AUDIO_TYPE_SINGLE_M4B -> {
                files.firstOrNull {
                    it.role == BookMediaFileEntity.ROLE_M4B && it.fileId == audioKey
                }?.fileId ?: files.firstOrNull { it.role == BookMediaFileEntity.ROLE_M4B }?.fileId
            }
            BookEntity.AUDIO_TYPE_MULTI_FILE -> {
                files.firstOrNull { it.role == BookMediaFileEntity.ROLE_AUDIO_TRACK }?.fileId
            }
            else -> null
        } ?: return@withContext null

        val extractedBytes: ByteArray? = if (LocalMediaIds.isLocalId(targetFileId)) {
            val uri = Uri.parse(LocalMediaIds.extractLocalUri(targetFileId))
            val retriever = MediaMetadataRetriever()
            val mmrBytes = runCatching {
                retriever.setDataSource(appContext, uri)
                retriever.embeddedPicture
            }.getOrNull()
            runCatching { retriever.release() }
            if (CoverArtUtils.looksLikeValidImage(mmrBytes)) {
                mmrBytes
            } else {
                runCatching { Mp4CoverArtExtractor.extract(createByteRangeReader(targetFileId)) }.getOrNull()
            }
        } else if (book.audioType == BookEntity.AUDIO_TYPE_SINGLE_M4B) {
            runCatching { Mp4CoverArtExtractor.extract(createByteRangeReader(targetFileId)) }.getOrNull()
        } else {
            null
        }

        if (CoverArtUtils.looksLikeValidImage(extractedBytes)) {
            saveEmbeddedMediaCover(book.bookId, audioKey, extractedBytes!!)
        } else {
            null
        }
    }

    private fun createByteRangeReader(fileId: String): ByteRangeReader {
        if (!LocalMediaIds.isLocalId(fileId)) {
            return driveApi.createRangeReader(fileId)
        }
        val uri = Uri.parse(LocalMediaIds.extractLocalUri(fileId))
        return ByteRangeReader { offset, length ->
            withContext(Dispatchers.IO) {
                if (length <= 0) return@withContext ByteArray(0)
                val pfd = appContext.contentResolver.openFileDescriptor(uri, "r")
                    ?: return@withContext ByteArray(0)
                pfd.use { fd ->
                    FileInputStream(fd.fileDescriptor).channel.use { channel ->
                        val size = channel.size()
                        if (offset >= size) return@withContext ByteArray(0)
                        val clampedLen = length.toLong().coerceAtMost(size - offset).toInt()
                        val buf = ByteBuffer.allocate(clampedLen)
                        channel.read(buf, offset)
                        buf.array()
                    }
                }
            }
        }
    }

    fun audioMediaStreamUrls(book: BookEntity, files: List<BookMediaFileEntity>): List<Pair<String, String>> {
        fun resolveMediaUri(fileId: String): String {
            return if (LocalMediaIds.isLocalId(fileId)) {
                LocalMediaIds.extractLocalUri(fileId)
            } else {
                driveApi.mediaStreamUrl(fileId)
            }
        }
        return when (book.audioType) {
            BookEntity.AUDIO_TYPE_SINGLE_M4B -> {
                val m4b = files.firstOrNull {
                    it.role == BookMediaFileEntity.ROLE_M4B && it.fileId == book.selectedAudioKey
                } ?: files.firstOrNull { it.role == BookMediaFileEntity.ROLE_M4B }
                if (m4b != null) {
                    listOf(resolveMediaUri(m4b.fileId) to book.title)
                } else {
                    emptyList()
                }
            }
            BookEntity.AUDIO_TYPE_MULTI_FILE -> {
                files.filter { it.role == BookMediaFileEntity.ROLE_AUDIO_TRACK }
                    .sortedBy { it.sortOrder }
                    .map { resolveMediaUri(it.fileId) to BookMetadataParser.stripExtension(it.fileName) }
            }
            else -> emptyList()
        }
    }
}
