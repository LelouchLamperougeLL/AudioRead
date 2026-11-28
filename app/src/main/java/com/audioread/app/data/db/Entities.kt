package com.audioread.app.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val bookId: String,
    val title: String,
    val rawFolderName: String,
    val author: String? = null,
    val year: String? = null,
    val seriesPath: String = "",
    val seriesSortKey: String = "",
    val bookSortKey: String = "",
    val coverDriveFileId: String? = null,
    val coverThumbnailLink: String? = null,
    val hasMapsSubfolder: Boolean = false,
    val selectedEpubFileId: String? = null,
    val selectedAudioKey: String? = null,
    val audioType: String = AUDIO_TYPE_SINGLE_M4B,
    val epubLocalPath: String? = null,
    val lastEpubCfi: String? = null,
    val lastEpubFraction: Float = 0f,
    val lastEpubChapterLabel: String? = null,
    val lastAudioTrackIndex: Int = 0,
    val lastAudioPositionMs: Long = 0L,
    val audioDurationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val lastOpenedEpochMs: Long = 0L,
    val syncedEpochMs: Long = 0L
) {
    companion object {
        const val AUDIO_TYPE_SINGLE_M4B = "M4B_SINGLE"
        const val AUDIO_TYPE_MULTI_FILE = "MULTI_FILE"
        const val AUDIO_TYPE_NONE = "NONE"
    }
}

@Entity(
    tableName = "book_media_files",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["bookId"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("bookId")]
)
data class BookMediaFileEntity(
    @PrimaryKey val fileId: String,
    val bookId: String,
    val fileName: String,
    val role: String,
    val editionLabel: String,
    val sizeBytes: Long = 0L,
    val pairedChapterTxtFileId: String? = null,
    val pairedCoverFileId: String? = null,
    val pairedCoverThumbnailLink: String? = null,
    val sortOrder: Int = 0
) {
    companion object {
        const val ROLE_EPUB = "EPUB"
        const val ROLE_M4B = "M4B"
        const val ROLE_AUDIO_TRACK = "AUDIO_TRACK"
        const val ROLE_CHAPTER_TXT = "CHAPTER_TXT"
        const val ROLE_COVER = "COVER"
    }
}

@Entity(
    tableName = "audio_chapters",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["bookId"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("bookId"), Index(value = ["bookId", "audioKey"])]
)
data class AudioChapterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val audioKey: String,
    val chapterIndex: Int,
    val title: String,
    val trackIndex: Int,
    val startMs: Long,
    val endMs: Long
)

@Entity(
    tableName = "chapter_links",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["bookId"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("bookId"), Index(value = ["bookId", "audioKey"])]
)
data class ChapterLinkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val audioKey: String,
    val epubChapterHref: String,
    val epubChapterTitle: String,
    val audioChapterIndex: Int,
    val audioChapterTitle: String,
    val audioTrackIndex: Int,
    val audioStartMs: Long,
    val audioEndMs: Long,
    val isManualOverride: Boolean = false
)
