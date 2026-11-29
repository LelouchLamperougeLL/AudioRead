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
    primaryKeys = ["bookId", "fileId"],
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
    val fileId: String,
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

        // Files from the book's "Sync" subfolder (written by align-library.mjs / Storyteller)
        const val ROLE_SYNC_MANIFEST = "SYNC_MANIFEST"
        const val ROLE_SYNC_GNP = "SYNC_GNP"
        const val ROLE_SYNC_EPUB = "SYNC_EPUB"

        const val SYNC_FOLDER_NAME = "sync"

        /** Maps a file inside a book's Sync/ folder to its role, or null when it is not a sync artefact. */
        fun syncRoleFor(fileName: String): String? {
            val lower = fileName.trim().lowercase()
            return when {
                lower == "manifest.json" -> ROLE_SYNC_MANIFEST
                lower.endsWith(".gnp") -> ROLE_SYNC_GNP
                lower.endsWith(".marked.epub") -> ROLE_SYNC_EPUB
                else -> null
            }
        }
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

/**
 * User-authored EPUB highlight & optional note.
 * Intentionally has NO ForeignKey CASCADE from `books` so background rescans never delete notes.
 */
@Entity(
    tableName = "highlights",
    indices = [
        Index("bookId"),
        Index(value = ["bookId", "cfi"], unique = true)
    ]
)
data class HighlightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val epubFileId: String? = null,
    val cfi: String,
    val text: String,
    val note: String? = null,
    val style: String = STYLE_SOLID,
    val color: String = COLOR_YELLOW,
    val chapterLabel: String? = null,
    val progressFraction: Float? = null,
    val createdAt: Long,
    val updatedAt: Long
) {
    companion object {
        const val STYLE_SOLID = "SOLID"
        const val STYLE_UNDERLINE = "UNDERLINE"
        const val STYLE_WAVY = "WAVY"

        const val COLOR_YELLOW = "YELLOW"
        const val COLOR_GREEN = "GREEN"
        const val COLOR_BLUE = "BLUE"
        const val COLOR_PINK = "PINK"
        const val COLOR_PURPLE = "PURPLE"
    }
}

/**
 * User-authored EPUB or Audio bookmark.
 * Intentionally has NO ForeignKey CASCADE from `books`.
 */
@Entity(
    tableName = "bookmarks",
    indices = [Index("bookId")]
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val kind: String,
    val epubFileId: String? = null,
    val cfi: String? = null,
    val progressFraction: Float? = null,
    val audioKey: String? = null,
    val trackIndex: Int? = null,
    val positionMs: Long? = null,
    val label: String? = null,
    val note: String? = null,
    val createdAt: Long
) {
    companion object {
        const val KIND_EPUB = "EPUB"
        const val KIND_AUDIO = "AUDIO"
    }
}

/**
 * Saved dictionary lookup & spaced-repetition card.
 * Intentionally has NO ForeignKey CASCADE from `books`.
 */
@Entity(
    tableName = "vocabulary",
    indices = [
        Index(value = ["word", "language"], unique = true),
        Index("bookId")
    ]
)
data class VocabularyEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val word: String,
    val language: String,
    val definitionJson: String? = null,
    val phonetic: String? = null,
    val contextSentence: String? = null,
    val bookId: String? = null,
    val cfi: String? = null,
    val createdAt: Long,
    val reviewCount: Int = 0,
    val lastReviewedAt: Long? = null,
    val nextReviewAt: Long? = null,
    val mastered: Boolean = false
)
