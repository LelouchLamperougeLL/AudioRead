package com.audioread.app.data.local

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import com.audioread.app.data.db.BookEntity
import com.audioread.app.data.db.BookMediaFileEntity
import com.audioread.app.data.drive.LibraryScanner
import com.audioread.app.data.drive.ScanProgress
import com.audioread.app.data.drive.ScannedBookResult
import com.audioread.app.data.parser.BookMetadataParser
import com.audioread.app.data.parser.CoverArtUtils
import com.audioread.app.data.prefs.LocalLibraryFolder
import java.io.File

data class LocalScanOutcome(
    val books: List<ScannedBookResult>,
    val reachableRootTreeUris: Set<String> = emptySet(),
    val unreachableRootTreeUris: Set<String> = emptySet(),
    val unreachableRootNames: List<String> = emptyList()
) {
    val hadErrors: Boolean
        get() = unreachableRootTreeUris.isNotEmpty() || unreachableRootNames.isNotEmpty()
}

class LocalLibraryScanner(
    private val context: Context,
    private val coversDir: File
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

    private data class DocEntry(
        val documentId: String,
        val name: String,
        val mimeType: String,
        val sizeBytes: Long,
        val uriString: String
    ) {
        val isDirectory: Boolean
            get() = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
    }

    private data class AncestorInfo(
        val cleanTitle: String,
        val author: String?,
        val sortKey: String
    )

    suspend fun scanFolders(
        folders: List<LocalLibraryFolder>,
        existingBooks: Map<String, BookEntity>,
        nowEpochMs: Long = System.currentTimeMillis(),
        onProgress: (ScanProgress) -> Unit = {},
        defaultPlaybackSpeed: Float = 1.0f
    ): List<ScannedBookResult> = scanFoldersDetailed(
        folders = folders,
        existingBooks = existingBooks,
        nowEpochMs = nowEpochMs,
        defaultPlaybackSpeed = defaultPlaybackSpeed,
        onProgress = onProgress
    ).books

    suspend fun scanFoldersDetailed(
        folders: List<LocalLibraryFolder>,
        existingBooks: Map<String, BookEntity>,
        nowEpochMs: Long = System.currentTimeMillis(),
        defaultPlaybackSpeed: Float = 1.0f,
        onProgress: (ScanProgress) -> Unit = {}
    ): LocalScanOutcome {
        val results = mutableListOf<ScannedBookResult>()
        val seenBookIds = mutableSetOf<String>()
        val reachableRootTreeUris = mutableSetOf<String>()
        val unreachableRootTreeUris = mutableSetOf<String>()
        val unreachableRootNames = mutableListOf<String>()
        var foldersVisited = 0

        for (folder in folders) {
            val treeUri = runCatching { Uri.parse(folder.treeUri) }.getOrNull()
            val rootDocId = if (treeUri != null) {
                runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            } else {
                null
            }
            if (treeUri == null || rootDocId.isNullOrBlank()) {
                unreachableRootTreeUris += folder.treeUri
                unreachableRootNames += folder.displayName
                continue
            }

            val visitedDocIds = mutableSetOf<String>()
            var folderHadErrors = false

            fun walk(
                folderDocId: String,
                folderName: String,
                ancestors: List<AncestorInfo>,
                isTreeRoot: Boolean
            ) {
                if (!visitedDocIds.add(folderDocId)) return
                foldersVisited++
                onProgress(ScanProgress(foldersVisited, results.size, folderName))

                val children = queryChildDocumentsStrict(treeUri, folderDocId)
                if (children == null) {
                    folderHadErrors = true
                    return
                }
                val subFolders = mutableListOf<DocEntry>()
                val files = mutableListOf<DocEntry>()

                for (child in children) {
                    if (child.name.startsWith(".")) continue
                    if (child.isDirectory) subFolders += child else files += child
                }

                val hasMapsSubfolder = subFolders.any { it.name.trim().lowercase() in auxiliaryFolderNames }
                val syncFolder = subFolders.firstOrNull { it.name.trim().lowercase() == BookMediaFileEntity.SYNC_FOLDER_NAME }
                val nonAuxSubFolders = subFolders.filterNot {
                    val name = it.name.trim().lowercase()
                    name in auxiliaryFolderNames || name == BookMediaFileEntity.SYNC_FOLDER_NAME
                }

                val builtCandidates = buildBooksFromFolder(
                    treeUriStr = folder.treeUri,
                    folderDocId = folderDocId,
                    folderName = folderName,
                    files = files,
                    ancestors = ancestors,
                    hasMapsSubfolder = hasMapsSubfolder,
                    hasNonAuxSubFolders = nonAuxSubFolders.isNotEmpty(),
                    isTreeRoot = isTreeRoot,
                    existingBooks = existingBooks,
                    defaultPlaybackSpeed = defaultPlaybackSpeed,
                    nowEpochMs = nowEpochMs
                )
                // Sync/ read-along artefacts belong to the book(s) of this folder.
                val syncDocs = if (syncFolder != null && builtCandidates.isNotEmpty()) {
                    queryChildDocumentsStrict(treeUri, syncFolder.documentId).orEmpty()
                        .filter { !it.isDirectory && BookMediaFileEntity.syncRoleFor(it.name) != null }
                        .sortedBy { it.name.lowercase() }
                } else {
                    emptyList()
                }
                val candidates = if (syncDocs.isEmpty()) builtCandidates else builtCandidates.map { candidate ->
                    candidate.copy(
                        mediaFiles = candidate.mediaFiles + syncDocs.mapIndexed { idx, doc ->
                            BookMediaFileEntity(
                                fileId = LocalMediaIds.toLocalFileId(doc.uriString),
                                bookId = candidate.book.bookId,
                                fileName = doc.name,
                                role = BookMediaFileEntity.syncRoleFor(doc.name)!!,
                                editionLabel = BookMetadataParser.stripExtension(doc.name),
                                sizeBytes = doc.sizeBytes,
                                sortOrder = idx
                            )
                        }
                    )
                }

                for (candidate in candidates) {
                    if (seenBookIds.add(candidate.book.bookId)) {
                        results += candidate
                        onProgress(ScanProgress(foldersVisited, results.size, candidate.book.title))
                    }
                }

                val parsedSelf = BookMetadataParser.parseFolderName(folderName)
                val nextAncestors = if (isTreeRoot) {
                    emptyList()
                } else {
                    ancestors + AncestorInfo(
                        cleanTitle = parsedSelf.cleanTitle,
                        author = parsedSelf.author,
                        sortKey = parsedSelf.sortKey
                    )
                }

                for (sub in nonAuxSubFolders) {
                    walk(
                        folderDocId = sub.documentId,
                        folderName = sub.name,
                        ancestors = nextAncestors,
                        isTreeRoot = false
                    )
                }
            }

            walk(
                folderDocId = rootDocId,
                folderName = folder.displayName,
                ancestors = emptyList(),
                isTreeRoot = true
            )

            if (folderHadErrors) {
                unreachableRootTreeUris += folder.treeUri
                unreachableRootNames += folder.displayName
            } else {
                reachableRootTreeUris += folder.treeUri
            }
        }

        val sorted = results.sortedWith(
            compareBy<ScannedBookResult>(
                { it.book.seriesSortKey },
                { it.book.bookSortKey },
                { it.book.title.lowercase() }
            )
        )
        return LocalScanOutcome(
            books = sorted,
            reachableRootTreeUris = reachableRootTreeUris,
            unreachableRootTreeUris = unreachableRootTreeUris,
            unreachableRootNames = unreachableRootNames
        )
    }

    private fun queryChildDocumentsStrict(treeUri: Uri, parentDocId: String): List<DocEntry>? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        return try {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val out = mutableListOf<DocEntry>()
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else null
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    if (docId.isNullOrBlank() || name.isNullOrBlank()) continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    out += DocEntry(
                        documentId = docId,
                        name = name,
                        mimeType = mime,
                        sizeBytes = size.coerceAtLeast(0L),
                        uriString = docUri.toString()
                    )
                }
                out
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun buildBooksFromFolder(
        treeUriStr: String,
        folderDocId: String,
        folderName: String,
        files: List<DocEntry>,
        ancestors: List<AncestorInfo>,
        hasMapsSubfolder: Boolean,
        hasNonAuxSubFolders: Boolean,
        isTreeRoot: Boolean,
        existingBooks: Map<String, BookEntity>,
        defaultPlaybackSpeed: Float,
        nowEpochMs: Long
    ): List<ScannedBookResult> {
        val epubs = files.filter { ext(it.name) == "epub" }
        val m4bs = files.filter { ext(it.name) == "m4b" }
        val audioTracks = files.filter { ext(it.name) in audioTrackExtensions }
        if (epubs.isEmpty() && m4bs.isEmpty() && audioTracks.isEmpty()) return emptyList()

        val txts = files.filter { ext(it.name) == "txt" }
        val covers = files.filter { ext(it.name) in imageExtensions }

        val distinctBookStems = (epubs + m4bs)
            .map { BookMetadataParser.parseMediaFileName(it.name).baseTitle.lowercase() }
            .distinct()

        // Split into per-title books when multiple distinct books are dropped flat inside one directory
        val splitLooseBooks = distinctBookStems.size > 1 || (isTreeRoot && hasNonAuxSubFolders && distinctBookStems.isNotEmpty())
        if (!splitLooseBooks) {
            val bookId = LocalMediaIds.toLocalBookId(treeUriStr, folderDocId)
            val parsedFolder = BookMetadataParser.parseFolderName(folderName)
            val inheritedAuthor = parsedFolder.author ?: ancestors.lastOrNull { !it.author.isNullOrBlank() }?.author
            return listOfNotNull(
                buildSingleBook(
                    bookId = bookId,
                    rawTitle = parsedFolder.cleanTitle,
                    rawFolderName = folderName,
                    author = inheritedAuthor,
                    year = parsedFolder.year,
                    bookSortKey = parsedFolder.sortKey,
                    ancestors = ancestors,
                    hasMapsSubfolder = hasMapsSubfolder,
                    epubs = epubs,
                    m4bs = m4bs,
                    audioTracks = audioTracks,
                    txts = txts,
                    covers = covers,
                    existingBook = existingBooks[bookId],
                    defaultPlaybackSpeed = defaultPlaybackSpeed,
                    nowEpochMs = nowEpochMs
                )
            )
        }

        val grouped = mutableMapOf<String, MutableList<DocEntry>>()
        val orderedKeys = mutableListOf<String>()
        for (doc in (epubs + m4bs)) {
            val stemKey = BookMetadataParser.parseMediaFileName(doc.name).baseTitle.lowercase()
            if (stemKey !in grouped) orderedKeys += stemKey
            grouped.getOrPut(stemKey) { mutableListOf() }.add(doc)
        }
        // Only treat loose audioTracks as standalone when no epub/m4b matched the folder
        if (epubs.isEmpty() && m4bs.isEmpty() && audioTracks.isNotEmpty()) {
            for (doc in audioTracks) {
                val stemKey = BookMetadataParser.parseMediaFileName(doc.name).baseTitle.lowercase()
                if (stemKey !in grouped) orderedKeys += stemKey
                grouped.getOrPut(stemKey) { mutableListOf() }.add(doc)
            }
        }

        val inheritedAuthor = ancestors.lastOrNull { !it.author.isNullOrBlank() }?.author
        val seriesContext = if (isTreeRoot) ancestors else {
            val parsedFolder = BookMetadataParser.parseFolderName(folderName)
            ancestors + AncestorInfo(parsedFolder.cleanTitle, parsedFolder.author, parsedFolder.sortKey)
        }

        return orderedKeys.mapNotNull { stemKey ->
            val groupDocs = grouped[stemKey].orEmpty()
            val sampleMeta = BookMetadataParser.parseMediaFileName(groupDocs.first().name, inheritedAuthor)
            val bookId = LocalMediaIds.toLocalBookId(treeUriStr, "$folderDocId::$stemKey")
            val matchCovers = covers.filter {
                BookMetadataParser.stripExtension(it.name).contains(sampleMeta.baseTitle, ignoreCase = true)
            }
            val matchTxts = txts.filter {
                BookMetadataParser.stripExtension(it.name).contains(sampleMeta.baseTitle, ignoreCase = true)
            }
            buildSingleBook(
                bookId = bookId,
                rawTitle = sampleMeta.baseTitle,
                rawFolderName = groupDocs.first().name,
                author = inheritedAuthor ?: BookMetadataParser.parseFolderName(sampleMeta.baseTitle).author,
                year = null,
                bookSortKey = sampleMeta.baseTitle.lowercase(),
                ancestors = seriesContext,
                hasMapsSubfolder = false,
                epubs = groupDocs.filter { ext(it.name) == "epub" },
                m4bs = groupDocs.filter { ext(it.name) == "m4b" },
                audioTracks = groupDocs.filter { ext(it.name) in audioTrackExtensions },
                txts = matchTxts,
                covers = matchCovers,
                existingBook = existingBooks[bookId],
                defaultPlaybackSpeed = defaultPlaybackSpeed,
                nowEpochMs = nowEpochMs
            )
        }
    }

    private fun buildSingleBook(
        bookId: String,
        rawTitle: String,
        rawFolderName: String,
        author: String?,
        year: String?,
        bookSortKey: String,
        ancestors: List<AncestorInfo>,
        hasMapsSubfolder: Boolean,
        epubs: List<DocEntry>,
        m4bs: List<DocEntry>,
        audioTracks: List<DocEntry>,
        txts: List<DocEntry>,
        covers: List<DocEntry>,
        existingBook: BookEntity?,
        defaultPlaybackSpeed: Float,
        nowEpochMs: Long
    ): ScannedBookResult? {
        if (epubs.isEmpty() && m4bs.isEmpty() && audioTracks.isEmpty()) return null

        val seriesPath = ancestors.joinToString(" / ") { it.cleanTitle }
        val seriesSortKey = ancestors.joinToString("/") { it.sortKey }
        val mediaFiles = mutableListOf<BookMediaFileEntity>()

        val sortedEpubs = epubs.sortedWith(
            compareBy<DocEntry>(
                { it.name.contains("annotated", ignoreCase = true) },
                { it.name.contains("illustrated", ignoreCase = true) },
                { it.name.length },
                { it.name.lowercase() }
            )
        )
        sortedEpubs.forEachIndexed { idx, epub ->
            val meta = BookMetadataParser.parseMediaFileName(epub.name, author)
            mediaFiles += BookMediaFileEntity(
                fileId = LocalMediaIds.toLocalFileId(epub.uriString),
                bookId = bookId,
                fileName = epub.name,
                role = BookMediaFileEntity.ROLE_EPUB,
                editionLabel = meta.editionLabel,
                sizeBytes = epub.sizeBytes,
                sortOrder = idx
            )
        }

        val sortedM4bs = m4bs.sortedBy { it.name.lowercase() }
        val sortedTracks = audioTracks.sortedBy { naturalSortKey(it.name) }
        val audioType: String

        if (sortedM4bs.isNotEmpty()) {
            audioType = BookEntity.AUDIO_TYPE_SINGLE_M4B
            sortedM4bs.forEachIndexed { idx, m4b ->
                val meta = BookMetadataParser.parseMediaFileName(m4b.name, author)
                val pairedTxt = findBestCompanion(m4b, meta.baseTitle, txts)
                val pairedCover = findBestCompanion(m4b, meta.baseTitle, covers)
                mediaFiles += BookMediaFileEntity(
                    fileId = LocalMediaIds.toLocalFileId(m4b.uriString),
                    bookId = bookId,
                    fileName = m4b.name,
                    role = BookMediaFileEntity.ROLE_M4B,
                    editionLabel = meta.editionLabel,
                    sizeBytes = m4b.sizeBytes,
                    pairedChapterTxtFileId = pairedTxt?.let { LocalMediaIds.toLocalFileId(it.uriString) },
                    pairedCoverFileId = pairedCover?.let { LocalMediaIds.toLocalFileId(it.uriString) },
                    pairedCoverThumbnailLink = pairedCover?.uriString,
                    sortOrder = idx
                )
            }
        } else if (sortedTracks.isNotEmpty()) {
            audioType = BookEntity.AUDIO_TYPE_MULTI_FILE
            sortedTracks.forEachIndexed { idx, track ->
                val meta = BookMetadataParser.parseMediaFileName(track.name, author)
                mediaFiles += BookMediaFileEntity(
                    fileId = LocalMediaIds.toLocalFileId(track.uriString),
                    bookId = bookId,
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

        txts.forEachIndexed { idx, txt ->
            mediaFiles += BookMediaFileEntity(
                fileId = LocalMediaIds.toLocalFileId(txt.uriString),
                bookId = bookId,
                fileName = txt.name,
                role = BookMediaFileEntity.ROLE_CHAPTER_TXT,
                editionLabel = BookMetadataParser.stripExtension(txt.name),
                sizeBytes = txt.sizeBytes,
                sortOrder = idx
            )
        }

        val sortedCovers = covers.sortedWith(
            compareBy<DocEntry>(
                { it.name.contains("[", ignoreCase = true) },
                { it.name.length },
                { it.name.lowercase() }
            )
        )
        sortedCovers.forEachIndexed { idx, img ->
            mediaFiles += BookMediaFileEntity(
                fileId = LocalMediaIds.toLocalFileId(img.uriString),
                bookId = bookId,
                fileName = img.name,
                role = BookMediaFileEntity.ROLE_COVER,
                editionLabel = BookMetadataParser.stripExtension(img.name),
                sizeBytes = img.sizeBytes,
                pairedCoverThumbnailLink = img.uriString,
                sortOrder = idx
            )
        }

        val epubIds = mediaFiles.filter { it.role == BookMediaFileEntity.ROLE_EPUB }.map { it.fileId }.toSet()
        val selectedEpubId = existingBook?.selectedEpubFileId?.takeIf { it in epubIds }
            ?: mediaFiles.firstOrNull { it.role == BookMediaFileEntity.ROLE_EPUB }?.fileId

        val selectedAudioKey = when (audioType) {
            BookEntity.AUDIO_TYPE_SINGLE_M4B -> {
                val m4bIds = mediaFiles.filter { it.role == BookMediaFileEntity.ROLE_M4B }.map { it.fileId }.toSet()
                existingBook?.selectedAudioKey?.takeIf { it in m4bIds }
                    ?: mediaFiles.firstOrNull { it.role == BookMediaFileEntity.ROLE_M4B }?.fileId
            }
            BookEntity.AUDIO_TYPE_MULTI_FILE -> LibraryScanner.MULTI_FILE_AUDIO_KEY
            else -> null
        }

        val selectedM4bEntity = mediaFiles.firstOrNull {
            it.role == BookMediaFileEntity.ROLE_M4B && it.fileId == selectedAudioKey
        }
        val defaultCover = sortedCovers.firstOrNull()
        var coverId = selectedM4bEntity?.pairedCoverFileId
            ?: defaultCover?.let { LocalMediaIds.toLocalFileId(it.uriString) }
        var coverLink = selectedM4bEntity?.pairedCoverThumbnailLink ?: defaultCover?.uriString

        // Fallback to extracting embedded artwork directly from the local audio media file
        val knownAuthor = author ?: existingBook?.author
        val audioSourceForCover = selectedM4bEntity?.fileId
            ?: mediaFiles.firstOrNull { it.role == BookMediaFileEntity.ROLE_AUDIO_TRACK }?.fileId
        var embeddedAuthor: String? = null
        if (!audioSourceForCover.isNullOrBlank()) {
            val cachedFile = File(coversDir, LocalMediaIds.mediaCoverCacheFileName(bookId, selectedAudioKey.orEmpty()))
            if (cachedFile.exists() && cachedFile.length() > 12L) {
                if (coverLink.isNullOrBlank()) coverLink = cachedFile.toURI().toString()
            } else if (coverLink.isNullOrBlank() || knownAuthor.isNullOrBlank()) {
                val retriever = MediaMetadataRetriever()
                runCatching {
                    retriever.setDataSource(context, Uri.parse(LocalMediaIds.extractLocalUri(audioSourceForCover)))
                    if (knownAuthor.isNullOrBlank()) {
                        embeddedAuthor = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                            ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                    }
                    if (coverLink.isNullOrBlank()) {
                        val pic = retriever.embeddedPicture
                        if (CoverArtUtils.looksLikeValidImage(pic)) {
                            coversDir.mkdirs()
                            cachedFile.writeBytes(pic!!)
                            coverLink = cachedFile.toURI().toString()
                        }
                    }
                }
                runCatching { retriever.release() }
            }
        }

        val preservedLocalEpub = if (existingBook != null && existingBook.selectedEpubFileId == selectedEpubId) {
            existingBook.epubLocalPath
        } else {
            null
        }

        val book = BookEntity(
            bookId = bookId,
            title = rawTitle,
            rawFolderName = rawFolderName,
            author = knownAuthor ?: embeddedAuthor,
            year = year,
            seriesPath = seriesPath,
            seriesSortKey = seriesSortKey,
            bookSortKey = bookSortKey,
            coverDriveFileId = coverId,
            coverThumbnailLink = coverLink,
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
        m4b: DocEntry,
        baseTitle: String,
        candidates: List<DocEntry>
    ): DocEntry? {
        if (candidates.isEmpty()) return null
        val m4bStem = BookMetadataParser.stripExtension(m4b.name)
        candidates.firstOrNull {
            BookMetadataParser.stripExtension(it.name).equals(m4bStem, ignoreCase = true)
        }?.let { return it }
        candidates.firstOrNull { candidate ->
            val cStem = BookMetadataParser.stripExtension(candidate.name)
            !cStem.contains('[') && !cStem.contains('(') && cStem.equals(baseTitle, ignoreCase = true)
        }?.let { return it }
        candidates.firstOrNull { candidate ->
            !BookMetadataParser.stripExtension(candidate.name).contains('[')
        }?.let { return it }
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

    private fun naturalSortKey(name: String): String =
        Regex("""\d+""").replace(name.lowercase()) { it.value.padStart(6, '0') }
}
