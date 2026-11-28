package com.audioread.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class AudioTrackSizeRow(
    val bookId: String,
    val sortOrder: Int,
    val sizeBytes: Long
)

data class AudioTrackDurationRow(
    val bookId: String,
    val audioKey: String,
    val trackIndex: Int,
    val endMs: Long
)

@Dao
interface BookDao {

    @Query("SELECT * FROM books ORDER BY lastOpenedEpochMs DESC, seriesSortKey ASC, bookSortKey ASC, title ASC")
    fun observeAllBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE lastOpenedEpochMs > 0 ORDER BY lastOpenedEpochMs DESC LIMIT 1")
    fun observeMostRecentBook(): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE bookId = :bookId")
    fun observeBook(bookId: String): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE bookId = :bookId")
    suspend fun getBookById(bookId: String): BookEntity?

    @Query("SELECT * FROM books")
    suspend fun getAllBooksOnce(): List<BookEntity>

    @Query("SELECT COUNT(*) FROM books")
    suspend fun getBookCount(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBookIgnore(book: BookEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBooksIgnore(books: List<BookEntity>): List<Long>

    @Query(
        """
        UPDATE books SET
            title = :title,
            rawFolderName = :rawFolderName,
            author = :author,
            year = :year,
            seriesPath = :seriesPath,
            seriesSortKey = :seriesSortKey,
            bookSortKey = :bookSortKey,
            coverDriveFileId = :coverDriveFileId,
            coverThumbnailLink = :coverThumbnailLink,
            hasMapsSubfolder = :hasMapsSubfolder,
            selectedEpubFileId = :selectedEpubFileId,
            selectedAudioKey = :selectedAudioKey,
            audioType = :audioType,
            syncedEpochMs = :syncedEpochMs
        WHERE bookId = :bookId
        """
    )
    suspend fun updateBookScanMetadata(
        bookId: String,
        title: String,
        rawFolderName: String,
        author: String?,
        year: String?,
        seriesPath: String,
        seriesSortKey: String,
        bookSortKey: String,
        coverDriveFileId: String?,
        coverThumbnailLink: String?,
        hasMapsSubfolder: Boolean,
        selectedEpubFileId: String?,
        selectedAudioKey: String?,
        audioType: String,
        syncedEpochMs: Long
    )

    @Query("UPDATE books SET coverDriveFileId = :coverDriveFileId, coverThumbnailLink = :coverThumbnailLink WHERE bookId = :bookId")
    suspend fun updateBookCover(
        bookId: String,
        coverDriveFileId: String?,
        coverThumbnailLink: String?
    )

    @Query("DELETE FROM books WHERE bookId IN (:bookIds)")
    suspend fun deleteBooksByIds(bookIds: List<String>)

    @Query("DELETE FROM books")
    suspend fun deleteAllBooks()

    @Query(
        """
        UPDATE books SET
            epubLocalPath = :localPath,
            selectedEpubFileId = :epubFileId
        WHERE bookId = :bookId
        """
    )
    suspend fun updateSelectedEpubAndCache(bookId: String, epubFileId: String, localPath: String?)

    @Query("UPDATE books SET epubLocalPath = NULL")
    suspend fun clearAllEpubCachePaths()

    @Query("UPDATE books SET selectedAudioKey = :audioKey, lastAudioTrackIndex = 0, lastAudioPositionMs = 0 WHERE bookId = :bookId")
    suspend fun updateSelectedAudio(bookId: String, audioKey: String)

    @Query(
        """
        UPDATE books SET
            lastEpubCfi = :cfi,
            lastEpubFraction = :fraction,
            lastEpubChapterLabel = :chapterLabel,
            lastOpenedEpochMs = :openedEpochMs
        WHERE bookId = :bookId
        """
    )
    suspend fun updateReadingProgress(
        bookId: String,
        cfi: String,
        fraction: Float,
        chapterLabel: String?,
        openedEpochMs: Long
    )

    @Query(
        """
        UPDATE books SET
            lastAudioTrackIndex = :trackIndex,
            lastAudioPositionMs = :positionMs,
            audioDurationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE audioDurationMs END,
            playbackSpeed = :speed,
            lastOpenedEpochMs = :openedEpochMs
        WHERE bookId = :bookId
        """
    )
    suspend fun updateAudioProgress(
        bookId: String,
        trackIndex: Int,
        positionMs: Long,
        durationMs: Long,
        speed: Float,
        openedEpochMs: Long
    )

    @Query("UPDATE books SET playbackSpeed = :speed WHERE bookId = :bookId")
    suspend fun updatePlaybackSpeed(bookId: String, speed: Float)

    @Query("UPDATE books SET lastOpenedEpochMs = :openedEpochMs WHERE bookId = :bookId")
    suspend fun touchLastOpened(bookId: String, openedEpochMs: Long)
}

@Dao
interface BookMediaFileDao {

    @Query("SELECT * FROM book_media_files WHERE bookId = :bookId ORDER BY role, sortOrder, fileName")
    fun observeFilesForBook(bookId: String): Flow<List<BookMediaFileEntity>>

    @Query("SELECT * FROM book_media_files WHERE bookId = :bookId ORDER BY role, sortOrder, fileName")
    suspend fun getFilesForBook(bookId: String): List<BookMediaFileEntity>

    @Query("SELECT * FROM book_media_files WHERE fileId = :fileId LIMIT 1")
    suspend fun getFileById(fileId: String): BookMediaFileEntity?

    @Query("SELECT * FROM book_media_files")
    suspend fun getAllMediaFilesOnce(): List<BookMediaFileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(files: List<BookMediaFileEntity>)

    @Query("DELETE FROM book_media_files WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: String)

    @Query("SELECT bookId, sortOrder, sizeBytes FROM book_media_files WHERE role = 'AUDIO_TRACK' ORDER BY bookId ASC, sortOrder ASC")
    fun observeAllAudioTrackSizes(): Flow<List<AudioTrackSizeRow>>

    @Transaction
    suspend fun replaceForBook(bookId: String, files: List<BookMediaFileEntity>) {
        deleteForBook(bookId)
        if (files.isNotEmpty()) {
            insertAll(files)
        }
    }
}

@Dao
interface AudioChapterDao {

    @Query("SELECT * FROM audio_chapters WHERE bookId = :bookId AND audioKey = :audioKey ORDER BY chapterIndex ASC")
    fun observeChapters(bookId: String, audioKey: String): Flow<List<AudioChapterEntity>>

    @Query("SELECT * FROM audio_chapters WHERE bookId = :bookId AND audioKey = :audioKey ORDER BY chapterIndex ASC")
    suspend fun getChapters(bookId: String, audioKey: String): List<AudioChapterEntity>

    @Query("SELECT bookId, audioKey, trackIndex, endMs FROM audio_chapters WHERE startMs = 0")
    fun observeAllTrackZeroChapters(): Flow<List<AudioTrackDurationRow>>

    @Query("UPDATE audio_chapters SET endMs = :endMs WHERE bookId = :bookId AND audioKey = :audioKey AND trackIndex = :trackIndex AND startMs = 0")
    suspend fun updateTrackDuration(
        bookId: String,
        audioKey: String,
        trackIndex: Int,
        endMs: Long
    )

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(chapters: List<AudioChapterEntity>)

    @Query("DELETE FROM audio_chapters WHERE bookId = :bookId AND audioKey = :audioKey")
    suspend fun deleteForAudio(bookId: String, audioKey: String)

    @Transaction
    suspend fun replaceChapters(bookId: String, audioKey: String, chapters: List<AudioChapterEntity>) {
        deleteForAudio(bookId, audioKey)
        if (chapters.isNotEmpty()) {
            insertAll(chapters)
        }
    }
}

@Dao
interface ChapterLinkDao {

    @Query("SELECT * FROM chapter_links WHERE bookId = :bookId AND audioKey = :audioKey ORDER BY audioChapterIndex ASC")
    fun observeLinks(bookId: String, audioKey: String): Flow<List<ChapterLinkEntity>>

    @Query("SELECT * FROM chapter_links WHERE bookId = :bookId AND audioKey = :audioKey ORDER BY audioChapterIndex ASC")
    suspend fun getLinks(bookId: String, audioKey: String): List<ChapterLinkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(links: List<ChapterLinkEntity>)

    @Query("DELETE FROM chapter_links WHERE bookId = :bookId AND audioKey = :audioKey AND isManualOverride = 0")
    suspend fun deleteAutoLinks(bookId: String, audioKey: String)

    @Query("DELETE FROM chapter_links WHERE bookId = :bookId AND audioKey = :audioKey AND epubChapterHref = :epubHref")
    suspend fun deleteForEpubHref(bookId: String, audioKey: String, epubHref: String)

    @Transaction
    suspend fun replaceAutoLinksPreservingManual(
        bookId: String,
        audioKey: String,
        autoLinks: List<ChapterLinkEntity>
    ) {
        deleteAutoLinks(bookId, audioKey)
        if (autoLinks.isNotEmpty()) {
            insertAll(autoLinks)
        }
    }

    @Transaction
    suspend fun setManualLink(link: ChapterLinkEntity) {
        deleteForEpubHref(link.bookId, link.audioKey, link.epubChapterHref)
        insertAll(listOf(link.copy(isManualOverride = true)))
    }
}

@Dao
interface HighlightDao {
    @Query(
        "SELECT * FROM highlights WHERE bookId = :bookId " +
            "ORDER BY COALESCE(progressFraction, 0.0) ASC, createdAt ASC"
    )
    fun observeForBook(bookId: String): Flow<List<HighlightEntity>>

    @Query(
        "SELECT * FROM highlights WHERE bookId = :bookId " +
            "AND (epubFileId = :epubFileId OR epubFileId IS NULL) " +
            "ORDER BY COALESCE(progressFraction, 0.0) ASC, createdAt ASC"
    )
    fun observeForEdition(bookId: String, epubFileId: String): Flow<List<HighlightEntity>>

    @Query(
        "SELECT * FROM highlights WHERE bookId = :bookId " +
            "ORDER BY COALESCE(progressFraction, 0.0) ASC, createdAt ASC"
    )
    suspend fun getForBookOnce(bookId: String): List<HighlightEntity>

    @Query("SELECT * FROM highlights WHERE bookId = :bookId AND cfi = :cfi LIMIT 1")
    suspend fun getByCfi(bookId: String, cfi: String): HighlightEntity?

    @Query("SELECT * FROM highlights WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): HighlightEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(highlight: HighlightEntity): Long

    @Update
    suspend fun update(highlight: HighlightEntity)

    @Query("DELETE FROM highlights WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM highlights WHERE bookId = :bookId AND cfi = :cfi")
    suspend fun deleteByCfi(bookId: String, cfi: String)

    @Query("SELECT COUNT(*) FROM highlights WHERE bookId = :bookId")
    suspend fun countForBook(bookId: String): Int
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY createdAt DESC")
    fun observeForBook(bookId: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY createdAt DESC")
    suspend fun getForBookOnce(bookId: String): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: BookmarkEntity): Long

    @Update
    suspend fun update(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface VocabularyDao {
    @Query("SELECT * FROM vocabulary ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<VocabularyEntity>>

    @Query("SELECT * FROM vocabulary WHERE bookId = :bookId ORDER BY createdAt DESC")
    fun observeForBook(bookId: String): Flow<List<VocabularyEntity>>

    @Query(
        "SELECT * FROM vocabulary WHERE mastered = 0 " +
            "AND (nextReviewAt IS NULL OR nextReviewAt <= :nowMs) " +
            "ORDER BY COALESCE(nextReviewAt, createdAt) ASC"
    )
    fun observeDue(nowMs: Long): Flow<List<VocabularyEntity>>

    @Query("SELECT * FROM vocabulary WHERE word = :word AND language = :language LIMIT 1")
    suspend fun getByWord(word: String, language: String): VocabularyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: VocabularyEntity): Long

    @Update
    suspend fun update(entry: VocabularyEntity)

    @Query("DELETE FROM vocabulary WHERE id = :id")
    suspend fun deleteById(id: Long)
}
