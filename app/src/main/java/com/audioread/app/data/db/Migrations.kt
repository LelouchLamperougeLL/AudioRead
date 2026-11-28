package com.audioread.app.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Upgrades schema v1 -> v2:
 * 1. Rebuilds `book_media_files` to use composite primary key (`bookId`, `fileId`).
 * 2. Adds `highlights`, `bookmarks`, and `vocabulary` with NO ForeignKey CASCADE from `books`.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `book_media_files_new` (
                `fileId` TEXT NOT NULL,
                `bookId` TEXT NOT NULL,
                `fileName` TEXT NOT NULL,
                `role` TEXT NOT NULL,
                `editionLabel` TEXT NOT NULL,
                `sizeBytes` INTEGER NOT NULL,
                `pairedChapterTxtFileId` TEXT,
                `pairedCoverFileId` TEXT,
                `pairedCoverThumbnailLink` TEXT,
                `sortOrder` INTEGER NOT NULL,
                PRIMARY KEY(`bookId`, `fileId`),
                FOREIGN KEY(`bookId`) REFERENCES `books`(`bookId`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT OR IGNORE INTO `book_media_files_new` (
                `fileId`, `bookId`, `fileName`, `role`, `editionLabel`,
                `sizeBytes`, `pairedChapterTxtFileId`, `pairedCoverFileId`,
                `pairedCoverThumbnailLink`, `sortOrder`
            )
            SELECT
                `fileId`, `bookId`, `fileName`, `role`, `editionLabel`,
                `sizeBytes`, `pairedChapterTxtFileId`, `pairedCoverFileId`,
                `pairedCoverThumbnailLink`, `sortOrder`
            FROM `book_media_files`
            WHERE `bookId` IN (SELECT `bookId` FROM `books`)
            """.trimIndent()
        )
        db.execSQL("DROP TABLE `book_media_files`")
        db.execSQL("ALTER TABLE `book_media_files_new` RENAME TO `book_media_files`")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_book_media_files_bookId` ON `book_media_files` (`bookId`)"
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `highlights` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `bookId` TEXT NOT NULL,
                `epubFileId` TEXT,
                `cfi` TEXT NOT NULL,
                `text` TEXT NOT NULL,
                `note` TEXT,
                `style` TEXT NOT NULL,
                `color` TEXT NOT NULL,
                `chapterLabel` TEXT,
                `progressFraction` REAL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_highlights_bookId` ON `highlights` (`bookId`)")
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_highlights_bookId_cfi` ON `highlights` (`bookId`, `cfi`)"
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `bookmarks` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `bookId` TEXT NOT NULL,
                `kind` TEXT NOT NULL,
                `epubFileId` TEXT,
                `cfi` TEXT,
                `progressFraction` REAL,
                `audioKey` TEXT,
                `trackIndex` INTEGER,
                `positionMs` INTEGER,
                `label` TEXT,
                `note` TEXT,
                `createdAt` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_bookmarks_bookId` ON `bookmarks` (`bookId`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `vocabulary` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `word` TEXT NOT NULL,
                `language` TEXT NOT NULL,
                `definitionJson` TEXT,
                `phonetic` TEXT,
                `contextSentence` TEXT,
                `bookId` TEXT,
                `cfi` TEXT,
                `createdAt` INTEGER NOT NULL,
                `reviewCount` INTEGER NOT NULL,
                `lastReviewedAt` INTEGER,
                `nextReviewAt` INTEGER,
                `mastered` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_vocabulary_word_language` ON `vocabulary` (`word`, `language`)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_vocabulary_bookId` ON `vocabulary` (`bookId`)")
    }
}

val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2)
