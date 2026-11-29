package com.audioread.app.data.drive

import com.audioread.app.data.db.BookEntity
import com.audioread.app.data.db.BookMediaFileEntity
import com.audioread.app.data.parser.BookMetadataParser
import kotlinx.coroutines.CancellationException

data class ScannedBookResult(
    val book: BookEntity,
    val mediaFiles: List<BookMediaFileEntity>
)

data class ScanProgress(
    val foldersVisited: Int = 0,
    val booksFound: Int = 0,
    val currentFolderName: String = ""
)

data class DriveScanOutcome(
    val books: List<ScannedBookResult>,
    val failedFolderIds: Set<String> = emptySet(),
    val errorMessages: List<String> = emptyList()
) {
    val hadErrors: Boolean
        get() = failedFolderIds.isNotEmpty() || errorMessages.isNotEmpty()
}

class LibraryScanner(
    private val driveApi: DriveApi
) {

    private val auxiliaryFolderNames = setOf(
        "maps",
        "maps & illustrations",
        "covers",
        "illustrations",
        "artwork",
        "extras"
    )

    private val audioTrackExtensions = setOf("mp3", "m4a", "opus", "ogg", "flac", "aac")
    private val imageExtensions = setOf("png", "jpg", "jpeg", "webp")

    suspend fun scanLibrary(
        rootFolderId: String,
        existingBooks: Map<String, BookEntity>,
        nowEpochMs: Long = System.currentTimeMillis(),
        onProgress: (ScanProgress) -> Unit = {},
        defaultPlaybackSpeed: Float = 1.0f
    ): List<ScannedBookResult> = scanLibraryDetailed(
        rootFolderId = rootFolderId,
        existingBooks = existingBooks,
        nowEpochMs = nowEpochMs,
        defaultPlaybackSpeed = defaultPlaybackSpeed,
        onProgress = onProgress
    ).books

    suspend fun scanLibraryDetailed(
        rootFolderId: String,
        existingBooks: Map<String, BookEntity>,
        nowEpochMs: Long = System.currentTimeMillis(),
        defaultPlaybackSpeed: Float = 1.0f,
        onProgress: (ScanProgress) -> Unit = {}
    ): DriveScanOutcome {
        val resolvedRootId = resolveTargetFolderId(rootFolderId)
        val visitedFolders = mutableSetOf<String>()
        val results = mutableListOf<ScannedBookResult>()
        val failedFolderIds = mutableSetOf<String>()
        val errorMessages = mutableListOf<String>()
        var foldersVisited = 0

        suspend fun walkFolder(
            folderId: String,
            folderName: String,
            ancestors: List<AncestorInfo>
        ) {
            if (!visitedFolders.add(folderId)) return
            foldersVisited++
            onProgress(ScanProgress(foldersVisited, results.size, folderName))

            val children = try {
                driveApi.listChildren(folderId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                failedFolderIds += folderId
                errorMessages += (e.localizedMessage ?: "Failed to list folder $folderName")
                return
            }

            val subFolders = mutableListOf<DriveFile>()
            val files = mutableListOf<DriveFile>()

            for (child in children) {
                if (child.isFolder) {
                    subFolders += child
                } else {
                    files += child
                }
            }

            val hasMapsSubfolder = subFolders.any { it.name.trim().lowercase() in auxiliaryFolderNames }
            val syncFolder = subFolders.firstOrNull { it.name.trim().lowercase() == BookMediaFileEntity.SYNC_FOLDER_NAME }
            val builtCandidate = buildBookResultIfApplicable(
                folderId = folderId,
                folderName = folderName,
                files = files,
                ancestors = ancestors,
                hasMapsSubfolder = hasMapsSubfolder,
                existingBook = existingBooks[folderId],
                defaultPlaybackSpeed = defaultPlaybackSpeed,
                nowEpochMs = nowEpochMs
            )
            // Sync/ holds read-along artefacts (manifest.json, *.gnp, *.marked.epub) for this
            // book. It is attached to the book instead of being walked as a book of its own.
            val bookCandidate = if (builtCandidate != null && syncFolder != null) {
                val syncChildren = try {
                    driveApi.listChildren(syncFolder.effectiveId)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    emptyList()
                }
                builtCandidate.copy(
                    mediaFiles = builtCandidate.mediaFiles + syncMediaFiles(folderId, syncChildren)
                )
            } else {
                builtCandidate
            }

            if (bookCandidate != null) {
                results += bookCandidate
                onProgress(ScanProgress(foldersVisited, results.size, bookCandidate.book.title))
            }

            val parsedSelf = BookMetadataParser.parseFolderName(folderName)
            val nextAncestors = if (ancestors.isEmpty() && folderId == resolvedRootId) {
                ancestors // Do not include the library root folder itself in seriesPath
            } else {
                ancestors + AncestorInfo(
                    cleanTitle = parsedSelf.cleanTitle,
                    author = parsedSelf.author,
                    sortKey = parsedSelf.sortKey
                )
            }

            for (sub in subFolders) {
                val subName = sub.name.trim().lowercase()
                if (subName in auxiliaryFolderNames || subName == BookMediaFileEntity.SYNC_FOLDER_NAME) {
                    continue
                }
                walkFolder(
                    folderId = sub.effectiveId,
                    folderName = sub.name,
                    ancestors = nextAncestors
                )
            }
        }

        val rootMeta = try {
            driveApi.getFileMetadata(resolvedRootId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
        val rootName = rootMeta?.name ?: "Library"
        walkFolder(
            folderId = resolvedRootId,
            folderName = rootName,
            ancestors = emptyList()
        )

        val sorted = results.sortedWith(
            compareBy<ScannedBookResult>(
                { it.book.seriesSortKey },
                { it.book.bookSortKey },
                { it.book.title.lowercase() }
            )
        )
        return DriveScanOutcome(
            books = sorted,
            failedFolderIds = failedFolderIds,
            errorMessages = errorMessages
        )
    }

    private suspend fun resolveTargetFolderId(folderId: String): String {
        val meta = try {
            driveApi.getFileMetadata(folderId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        } ?: return folderId
        return meta.effectiveId
    }

    private fun syncMediaFiles(bookId: String, syncChildren: List<DriveFile>): List<BookMediaFileEntity> =
        syncChildren
            .filter { !it.isFolder }
            .mapNotNull { file ->
                val role = BookMediaFileEntity.syncRoleFor(file.name) ?: return@mapNotNull null
                file to role
            }
            .sortedBy { it.first.name.lowercase() }
            .mapIndexed { idx, (file, role) ->
                BookMediaFileEntity(
                    fileId = file.effectiveId,
                    bookId = bookId,
                    fileName = file.name,
                    role = role,
                    editionLabel = BookMetadataParser.stripExtension(file.name),
                    sizeBytes = file.sizeBytes,
                    sortOrder = idx
                )
            }

    private fun buildBookResultIfApplicable(
        folderId: String,
        folderName: String,
        files: List<DriveFile>,
        ancestors: List<AncestorInfo>,
        hasMapsSubfolder: Boolean,
        existingBook: BookEntity?,
        defaultPlaybackSpeed: Float,
        nowEpochMs: Long
    ): ScannedBookResult? {
        val epubs = files.filter { ext(it.name) == "epub" }
        val m4bs = files.filter { ext(it.name) == "m4b" }
        val audioTracks = files.filter { ext(it.name) in audioTrackExtensions }

        if (epubs.isEmpty() && m4bs.isEmpty() && audioTracks.isEmpty()) {
            return null
        }

        val parsedFolder = BookMetadataParser.parseFolderName(folderName)
        val inheritedAuthor = parsedFolder.author ?: ancestors.lastOrNull { !it.author.isNullOrBlank() }?.author
        val seriesPath = ancestors.joinToString(" / ") { it.cleanTitle }
        val seriesSortKey = ancestors.joinToString("/") { it.sortKey }

        val txts = files.filter { ext(it.name) == "txt" }
        val covers = files.filter { ext(it.name) in imageExtensions }

        val mediaFiles = mutableListOf<BookMediaFileEntity>()

        // EPUB files (prefer standard/non-annotated edition first)
        val sortedEpubs = epubs.sortedWith(
            compareBy<DriveFile>(
                { it.name.contains("annotated", ignoreCase = true) },
                { it.name.contains("illustrated", ignoreCase = true) },
                { it.name.length },
                { it.name.lowercase() }
            )
        )
        sortedEpubs.forEachIndexed { idx, epub ->
            val meta = BookMetadataParser.parseMediaFileName(epub.name, inheritedAuthor)
            mediaFiles += BookMediaFileEntity(
                fileId = epub.effectiveId,
                bookId = folderId,
                fileName = epub.name,
                role = BookMediaFileEntity.ROLE_EPUB,
                editionLabel = meta.editionLabel,
                sizeBytes = epub.sizeBytes,
                sortOrder = idx
            )
        }

        // Audio files: single M4B editions OR multi-file track folder
        val audioType: String
        val sortedM4bs = m4bs.sortedBy { it.name.lowercase() }
        val sortedTracks = audioTracks.sortedBy { naturalSortKey(it.name) }

        if (sortedM4bs.isNotEmpty()) {
            audioType = BookEntity.AUDIO_TYPE_SINGLE_M4B
            sortedM4bs.forEachIndexed { idx, m4b ->
                val meta = BookMetadataParser.parseMediaFileName(m4b.name, inheritedAuthor)
                val pairedTxt = findBestCompanion(m4b, meta.baseTitle, txts)
                val pairedCover = findBestCompanion(m4b, meta.baseTitle, covers)
                mediaFiles += BookMediaFileEntity(
                    fileId = m4b.effectiveId,
                    bookId = folderId,
                    fileName = m4b.name,
                    role = BookMediaFileEntity.ROLE_M4B,
                    editionLabel = meta.editionLabel,
                    sizeBytes = m4b.sizeBytes,
                    pairedChapterTxtFileId = pairedTxt?.effectiveId,
                    pairedCoverFileId = pairedCover?.effectiveId,
                    pairedCoverThumbnailLink = pairedCover?.thumbnailLink,
                    sortOrder = idx
                )
            }
        } else if (sortedTracks.isNotEmpty()) {
            audioType = BookEntity.AUDIO_TYPE_MULTI_FILE
            sortedTracks.forEachIndexed { idx, track ->
                val meta = BookMetadataParser.parseMediaFileName(track.name, inheritedAuthor)
                mediaFiles += BookMediaFileEntity(
                    fileId = track.effectiveId,
                    bookId = folderId,
                    fileName = track.name,
                    role = BookMediaFileEntity.ROLE_AUDIO_TRACK,
                    editionLabel = meta.baseTitle,
                    sizeBytes = track.sizeBytes,
                    sortOrder = idx
                )
            }
        } else {
            audioType = BookEntity.AUDIO_TYPE_NONE
        }

        // Record txt and cover files too for easy inspection
        txts.forEachIndexed { idx, txt ->
            mediaFiles += BookMediaFileEntity(
                fileId = txt.effectiveId,
                bookId = folderId,
                fileName = txt.name,
                role = BookMediaFileEntity.ROLE_CHAPTER_TXT,
                editionLabel = BookMetadataParser.stripExtension(txt.name),
                sizeBytes = txt.sizeBytes,
                sortOrder = idx
            )
        }
        val sortedCovers = covers.sortedWith(
            compareBy<DriveFile>(
                { it.name.contains("[", ignoreCase = true) },
                { it.name.length },
                { it.name.lowercase() }
            )
        )
        sortedCovers.forEachIndexed { idx, img ->
            mediaFiles += BookMediaFileEntity(
                fileId = img.effectiveId,
                bookId = folderId,
                fileName = img.name,
                role = BookMediaFileEntity.ROLE_COVER,
                editionLabel = BookMetadataParser.stripExtension(img.name),
                sizeBytes = img.sizeBytes,
                pairedCoverThumbnailLink = img.thumbnailLink,
                sortOrder = idx
            )
        }

        val epubIds = sortedEpubs.map { it.effectiveId }.toSet()
        val selectedEpubId = existingBook?.selectedEpubFileId?.takeIf { it in epubIds }
            ?: sortedEpubs.firstOrNull()?.effectiveId

        val selectedAudioKey = when (audioType) {
            BookEntity.AUDIO_TYPE_SINGLE_M4B -> {
                val m4bIds = sortedM4bs.map { it.effectiveId }.toSet()
                existingBook?.selectedAudioKey?.takeIf { it in m4bIds }
                    ?: sortedM4bs.firstOrNull()?.effectiveId
            }
            BookEntity.AUDIO_TYPE_MULTI_FILE -> MULTI_FILE_AUDIO_KEY
            else -> null
        }

        val selectedM4bEntity = mediaFiles.firstOrNull {
            it.role == BookMediaFileEntity.ROLE_M4B && it.fileId == selectedAudioKey
        }
        val defaultCover = sortedCovers.firstOrNull()
        val coverId = selectedM4bEntity?.pairedCoverFileId ?: defaultCover?.effectiveId
        val coverThumb = selectedM4bEntity?.pairedCoverThumbnailLink ?: defaultCover?.thumbnailLink

        val preservedLocalEpub = if (existingBook != null && existingBook.selectedEpubFileId == selectedEpubId) {
            existingBook.epubLocalPath
        } else {
            null
        }

        val book = BookEntity(
            bookId = folderId,
            title = parsedFolder.cleanTitle,
            rawFolderName = folderName,
            author = inheritedAuthor,
            year = parsedFolder.year,
            seriesPath = seriesPath,
            seriesSortKey = seriesSortKey,
            bookSortKey = parsedFolder.sortKey,
            coverDriveFileId = coverId,
            coverThumbnailLink = coverThumb,
            hasMapsSubfolder = hasMapsSubfolder,
            selectedEpubFileId = selectedEpubId,
            selectedAudioKey = selectedAudioKey,
            audioType = audioType,
            epubLocalPath = preservedLocalEpub,
            lastEpubCfi = existingBook?.lastEpubCfi,
            lastEpubFraction = existingBook?.lastEpubFraction ?: 0f,
            lastEpubChapterLabel = existingBook?.lastEpubChapterLabel,
            lastAudioTrackIndex = existingBook?.lastAudioTrackIndex ?: 0,
            lastAudioPositionMs = existingBook?.lastAudioPositionMs ?: 0L,
            audioDurationMs = existingBook?.audioDurationMs ?: 0L,
            playbackSpeed = existingBook?.playbackSpeed ?: defaultPlaybackSpeed,
            lastOpenedEpochMs = existingBook?.lastOpenedEpochMs ?: 0L,
            syncedEpochMs = nowEpochMs
        )

        return ScannedBookResult(book = book, mediaFiles = mediaFiles)
    }

    private fun findBestCompanion(
        m4b: DriveFile,
        baseTitle: String,
        candidates: List<DriveFile>
    ): DriveFile? {
        if (candidates.isEmpty()) return null
        val m4bStem = BookMetadataParser.stripExtension(m4b.name)

        // 1. Exact stem match (e.g., "The Martian [R.C. Bray].m4b" <-> "The Martian [R.C. Bray].txt")
        candidates.firstOrNull {
            BookMetadataParser.stripExtension(it.name).equals(m4bStem, ignoreCase = true)
        }?.let { return it }

        // 2. Bare stem match without [bracket] or (paren) qualifiers
        candidates.firstOrNull { candidate ->
            val cStem = BookMetadataParser.stripExtension(candidate.name)
            !cStem.contains('[') && !cStem.contains('(') && cStem.equals(baseTitle, ignoreCase = true)
        }?.let { return it }

        candidates.firstOrNull { candidate ->
            val cStem = BookMetadataParser.stripExtension(candidate.name)
            !cStem.contains('[')
        }?.let { return it }

        // 3. Sole candidate in folder
        return if (candidates.size == 1) candidates.first() else null
    }

    private fun ext(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot >= 0 && dot < fileName.length - 1) {
            fileName.substring(dot + 1).lowercase()
        } else {
            ""
        }
    }

    private fun naturalSortKey(name: String): String {
        return Regex("""\d+""").replace(name.lowercase()) { it.value.padStart(6, '0') }
    }

    private data class AncestorInfo(
        val cleanTitle: String,
        val author: String?,
        val sortKey: String
    )

    companion object {
        const val MULTI_FILE_AUDIO_KEY = "multi_file"
    }
}
