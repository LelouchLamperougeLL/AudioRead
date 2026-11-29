package com.audioread.app.data.sync

import android.util.Log
import com.audioread.app.data.db.BookEntity
import com.audioread.app.data.db.BookMediaFileEntity
import com.audioread.app.data.repository.LibraryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** A narration the voice picker can offer for the open EPUB edition. */
data class NarrationOption(
    val narrator: String,
    /** The m4b file id to select as the book's audio, or null for a multi-file audiobook. */
    val audioKey: String?,
    val isSelected: Boolean,
)

/**
 * Finds and loads the sentence alignment (Sync/manifest.json + .gnp + .marked.epub) for a
 * book's selected EPUB edition and selected narration.
 */
class SyncRepository(private val libraryRepository: LibraryRepository) {

    private val mutex = Mutex()
    private var cachedKey: String? = null
    private var cached: NarrationSync? = null

    /** Narrations aligned to the selected EPUB edition (empty when the book has no sync files). */
    suspend fun narrationOptions(book: BookEntity, mediaFiles: List<BookMediaFileEntity>): List<NarrationOption> =
        withContext(Dispatchers.IO) {
            val epub = selectedEpub(book, mediaFiles) ?: return@withContext emptyList()
            val manifest = loadManifest(mediaFiles)
            val m4bs = mediaFiles.filter { it.role == BookMediaFileEntity.ROLE_M4B }
            if (manifest != null) {
                manifest.alignments
                    .filter { it.originalEpub.equals(epub.fileName, ignoreCase = true) }
                    .filter { gnpFileFor(mediaFiles, it.syncFile) != null }
                    .mapNotNull { alignment ->
                        if (alignment.audioKind == "single-file") {
                            val m4b = m4bs.firstOrNull { it.fileName.equals(baseName(alignment.audioPath), ignoreCase = true) }
                                ?: return@mapNotNull null
                            NarrationOption(alignment.narrator.ifBlank { narratorLabel(m4b.fileName) }, m4b.fileId, m4b.fileId == book.selectedAudioKey)
                        } else if (book.audioType == BookEntity.AUDIO_TYPE_MULTI_FILE) {
                            NarrationOption(alignment.narrator.ifBlank { "Narration" }, null, true)
                        } else {
                            null
                        }
                    }
                    .distinctBy { it.audioKey ?: it.narrator }
            } else {
                val stem = epub.fileName.substringBeforeLast('.')
                val gnps = mediaFiles.filter {
                    it.role == BookMediaFileEntity.ROLE_SYNC_GNP && it.fileName.startsWith("${stem}__[", ignoreCase = true)
                }
                m4bs.filter { m4b ->
                    val label = narratorLabel(m4b.fileName)
                    gnps.any { it.fileName.contains("__[$label]", ignoreCase = true) }
                }.map { NarrationOption(narratorLabel(it.fileName), it.fileId, it.fileId == book.selectedAudioKey) }
            }
        }

    /**
     * The alignment for the book's selected EPUB + selected audio, or null when there is none.
     * Throws only on cancellation; download/parse failures are logged and reported as null.
     */
    suspend fun loadNarrationSync(
        book: BookEntity,
        mediaFiles: List<BookMediaFileEntity>,
        onProgress: (String) -> Unit = {},
    ): NarrationSync? = mutex.withLock {
        val key = "${book.bookId}|${book.selectedEpubFileId}|${book.selectedAudioKey}|" +
            mediaFiles.filter { it.role.startsWith("SYNC_") }.joinToString(",") { it.fileId }
        if (key == cachedKey) return@withLock cached
        cached?.close()
        cached = null
        cachedKey = null
        val loaded = try {
            withContext(Dispatchers.IO) { load(book, mediaFiles, onProgress) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "Read-along sync unavailable for ${book.title}", e)
            null
        }
        cached = loaded
        cachedKey = key
        loaded
    }

    private suspend fun load(
        book: BookEntity,
        mediaFiles: List<BookMediaFileEntity>,
        onProgress: (String) -> Unit,
    ): NarrationSync? {
        if (mediaFiles.none { it.role == BookMediaFileEntity.ROLE_SYNC_GNP }) return null
        val epub = selectedEpub(book, mediaFiles) ?: return null
        val tracks: List<BookMediaFileEntity> = when (book.audioType) {
            BookEntity.AUDIO_TYPE_SINGLE_M4B -> listOfNotNull(
                mediaFiles.firstOrNull { it.role == BookMediaFileEntity.ROLE_M4B && it.fileId == book.selectedAudioKey }
                    ?: mediaFiles.firstOrNull { it.role == BookMediaFileEntity.ROLE_M4B }
            )
            BookEntity.AUDIO_TYPE_MULTI_FILE -> mediaFiles
                .filter { it.role == BookMediaFileEntity.ROLE_AUDIO_TRACK }
                .sortedBy { it.sortOrder }
            else -> emptyList()
        }
        if (tracks.isEmpty()) return null

        val manifest = loadManifest(mediaFiles)
        val epubStem = epub.fileName.substringBeforeLast('.')
        var narrator = narratorLabel(tracks.first().fileName)
        var gnpFile: BookMediaFileEntity? = null
        var markedName = "$epubStem.marked.epub"

        if (manifest != null) {
            val forEpub = manifest.alignments.filter { it.originalEpub.equals(epub.fileName, ignoreCase = true) }
            val alignment = if (book.audioType == BookEntity.AUDIO_TYPE_SINGLE_M4B) {
                forEpub.firstOrNull { baseName(it.audioPath).equals(tracks.first().fileName, ignoreCase = true) }
            } else {
                forEpub.firstOrNull { it.audioKind != "single-file" }
            }
            if (alignment != null) {
                gnpFile = gnpFileFor(mediaFiles, alignment.syncFile)
                if (alignment.markedEpub.isNotBlank()) markedName = baseName(alignment.markedEpub)
                if (alignment.narrator.isNotBlank()) narrator = alignment.narrator
            }
        }
        if (gnpFile == null) {
            // No (usable) manifest: fall back to the align-library naming scheme.
            val label = narratorLabel(tracks.first().fileName)
            gnpFile = mediaFiles.firstOrNull {
                it.role == BookMediaFileEntity.ROLE_SYNC_GNP &&
                    it.fileName.startsWith("${epubStem}__[", ignoreCase = true) &&
                    (book.audioType != BookEntity.AUDIO_TYPE_SINGLE_M4B || it.fileName.contains("[$label]", ignoreCase = true))
            }
        }
        val gnp = gnpFile ?: return null

        onProgress("Loading sentence sync…")
        val clips = libraryRepository.ensureSyncFileCached(gnp).inputStream().buffered().use(GnpParser::parse)
        if (clips.isEmpty()) {
            Log.w(TAG, "${gnp.fileName} holds no timed sentences")
            return null
        }

        // The sentence texts live only in the marked EPUB; without it nothing can be highlighted,
        // so report the sync as unavailable instead of "ready" with an empty panel.
        val marked = mediaFiles.firstOrNull {
            it.role == BookMediaFileEntity.ROLE_SYNC_EPUB && it.fileName.equals(markedName, ignoreCase = true)
        } ?: run {
            Log.w(TAG, "Sync/$markedName is missing for ${book.title}")
            return null
        }
        val markedFile: File = libraryRepository.ensureSyncFileCached(marked) { read, total ->
            if (total > 0L) onProgress("Downloading read-along text ${(read * 100 / total).toInt()}%")
        }
        val sync = NarrationSync.build(
            narrator = narrator,
            clips = clips,
            trackFileNames = tracks.map { it.fileName },
            markedEpub = markedFile,
        )
        return sync.takeUnless { it.isEmpty }
    }

    private suspend fun loadManifest(mediaFiles: List<BookMediaFileEntity>): SyncLibraryManifest? {
        val file = mediaFiles.firstOrNull { it.role == BookMediaFileEntity.ROLE_SYNC_MANIFEST } ?: return null
        return runCatching {
            SyncManifestParser.parse(libraryRepository.ensureSyncFileCached(file).readText())
        }.onFailure { if (it is CancellationException) throw it }.getOrNull()
    }

    private fun selectedEpub(book: BookEntity, mediaFiles: List<BookMediaFileEntity>): BookMediaFileEntity? =
        mediaFiles.firstOrNull { it.role == BookMediaFileEntity.ROLE_EPUB && it.fileId == book.selectedEpubFileId }

    private fun gnpFileFor(mediaFiles: List<BookMediaFileEntity>, syncFile: String): BookMediaFileEntity? {
        val name = baseName(syncFile)
        return mediaFiles.firstOrNull { it.role == BookMediaFileEntity.ROLE_SYNC_GNP && it.fileName.equals(name, ignoreCase = true) }
    }

    companion object {
        private const val TAG = "SyncRepository"

        internal fun baseName(path: String): String = path.replace('\\', '/').substringAfterLast('/')

        /** "Pride and Prejudice [Rosamund Pike].m4b" -> "Rosamund Pike". */
        internal fun narratorLabel(fileName: String): String {
            val stem = fileName.substringBeforeLast('.')
            return Regex("""\[([^\]]+)]""").findAll(stem).lastOrNull()?.groupValues?.get(1)?.trim() ?: stem
        }
    }
}
