package com.audioread.app.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseMigrationTest {

    private companion object {
        const val TEST_DB_NAME = "migration_test.db"
    }

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AudioReadDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migrate1To2_preservesBooksAndProgress_addsHighlightBookmarkVocabulary_withoutCascade() {
        helper.createDatabase(TEST_DB_NAME, 1).use { db ->
            seedV1Data(db)
        }

        helper.runMigrationsAndValidate(TEST_DB_NAME, 2, true, *ALL_MIGRATIONS).use { validatedDb ->
            validatedDb.query(
                "SELECT title, lastEpubCfi, lastEpubFraction, lastAudioTrackIndex, lastAudioPositionMs " +
                    "FROM books WHERE bookId = 'book_1'"
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Project Hail Mary", c.getString(0))
                assertEquals("epubcfi(/6/4!/4/2:10)", c.getString(1))
                assertEquals(0.42f, c.getFloat(2), 0.0001f)
                assertEquals(2, c.getInt(3))
                assertEquals(185_000L, c.getLong(4))
            }
        }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val roomDb = Room.databaseBuilder(context, AudioReadDatabase::class.java, TEST_DB_NAME)
            .addMigrations(*ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        try {
            runBlocking {
                val bookDao = roomDb.bookDao()
                val mediaDao = roomDb.bookMediaFileDao()
                val highlightDao = roomDb.highlightDao()
                val bookmarkDao = roomDb.bookmarkDao()
                val vocabDao = roomDb.vocabularyDao()

                // Verify migrated media/chapter/link rows survive
                val migratedBook = bookDao.getBookById("book_1")
                assertNotNull(migratedBook)
                assertEquals(1, mediaDao.getFilesForBook("book_1").size)
                assertEquals(1, roomDb.audioChapterDao().getChapters("book_1", "audio_1").size)
                assertEquals(1, roomDb.chapterLinkDao().getLinks("book_1", "audio_1").size)

                // Composite PK (bookId, fileId) allows same fileId across multiple books
                bookDao.insertBookIgnore(
                    BookEntity(
                        bookId = "book_2",
                        title = "The Martian",
                        rawFolderName = "The Martian",
                        lastEpubCfi = "epubcfi(/6/2!/4/2:0)",
                        lastEpubFraction = 0.15f
                    )
                )
                mediaDao.insertAll(
                    listOf(
                        BookMediaFileEntity(
                            fileId = "epub_shared_id",
                            bookId = "book_2",
                            fileName = "shared.epub",
                            role = BookMediaFileEntity.ROLE_EPUB,
                            editionLabel = "EPUB"
                        ),
                        BookMediaFileEntity(
                            fileId = "epub_shared_id",
                            bookId = "book_1",
                            fileName = "shared.epub",
                            role = BookMediaFileEntity.ROLE_EPUB,
                            editionLabel = "EPUB"
                        )
                    )
                )
                assertEquals(2, mediaDao.getAllMediaFilesOnce().count { it.fileId == "epub_shared_id" })

                // Seed highlights, bookmarks, vocabulary for book_1 and book_2
                val hId = highlightDao.upsert(
                    HighlightEntity(
                        bookId = "book_1",
                        epubFileId = "epub_1",
                        cfi = "epubcfi(/6/4!/4/10:4,/4/10:42)",
                        text = "I penetrated the outer hull.",
                        note = "Key scientific scene",
                        style = HighlightEntity.STYLE_SOLID,
                        color = HighlightEntity.COLOR_YELLOW,
                        chapterLabel = "Chapter 2",
                        progressFraction = 0.42f,
                        createdAt = 1_000L,
                        updatedAt = 1_000L
                    )
                )
                assertTrue(hId > 0L)

                bookmarkDao.insert(
                    BookmarkEntity(
                        bookId = "book_1",
                        kind = BookmarkEntity.KIND_EPUB,
                        epubFileId = "epub_1",
                        cfi = "epubcfi(/6/4!/4/2:10)",
                        progressFraction = 0.42f,
                        label = "Airlock check",
                        createdAt = 1_000L
                    )
                )
                vocabDao.upsert(
                    VocabularyEntity(
                        word = "ablate",
                        language = "en",
                        definitionJson = """{"meaning":"wear away"}""",
                        bookId = "book_1",
                        cfi = "epubcfi(/6/4!/4/10:4)",
                        createdAt = 1_000L
                    )
                )

                // Scan metadata update on book_2 (INSERT OR IGNORE + UPDATE) preserves progress and user data
                bookDao.insertBooksIgnore(
                    listOf(BookEntity(bookId = "book_2", title = "Overwritten?", rawFolderName = "Overwritten"))
                )
                bookDao.updateBookScanMetadata(
                    bookId = "book_2",
                    title = "The Martian (Updated)",
                    rawFolderName = "The Martian",
                    author = "Andy Weir",
                    year = "2014",
                    seriesPath = "",
                    seriesSortKey = "",
                    bookSortKey = "The Martian",
                    coverDriveFileId = null,
                    coverThumbnailLink = null,
                    hasMapsSubfolder = false,
                    selectedEpubFileId = "epub_shared_id",
                    selectedAudioKey = null,
                    audioType = BookEntity.AUDIO_TYPE_NONE,
                    syncedEpochMs = 2_000L
                )
                val updatedBook2 = bookDao.getBookById("book_2")!!
                assertEquals("The Martian (Updated)", updatedBook2.title)
                assertEquals(0.15f, updatedBook2.lastEpubFraction, 0.0001f)

                // Deleting book_1 MUST cascade media/chapters/links, MUST NOT delete highlights/bookmarks/vocabulary
                bookDao.deleteBooksByIds(listOf("book_1"))
                assertEquals(0, mediaDao.getFilesForBook("book_1").size)
                assertEquals(0, roomDb.audioChapterDao().getChapters("book_1", "audio_1").size)
                assertEquals(0, roomDb.chapterLinkDao().getLinks("book_1", "audio_1").size)

                assertEquals(1, highlightDao.getForBookOnce("book_1").size)
                assertEquals("Key scientific scene", highlightDao.getForBookOnce("book_1")[0].note)
                assertEquals(1, bookmarkDao.getForBookOnce("book_1").size)
                assertNotNull(vocabDao.getByWord("ablate", "en"))
            }
        } finally {
            roomDb.close()
        }
    }

    private fun seedV1Data(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            INSERT INTO `books` (
                `bookId`, `title`, `rawFolderName`, `author`, `year`, `seriesPath`,
                `seriesSortKey`, `bookSortKey`, `coverDriveFileId`, `coverThumbnailLink`,
                `hasMapsSubfolder`, `selectedEpubFileId`, `selectedAudioKey`, `audioType`,
                `epubLocalPath`, `lastEpubCfi`, `lastEpubFraction`, `lastEpubChapterLabel`,
                `lastAudioTrackIndex`, `lastAudioPositionMs`, `audioDurationMs`,
                `playbackSpeed`, `lastOpenedEpochMs`, `syncedEpochMs`
            ) VALUES (
                'book_1', 'Project Hail Mary', 'Project Hail Mary', 'Andy Weir', '2021', '',
                '', 'Project Hail Mary', NULL, NULL,
                0, 'epub_1', 'audio_1', 'M4B_SINGLE',
                NULL, 'epubcfi(/6/4!/4/2:10)', 0.42, 'Chapter 2',
                2, 185000, 58000000,
                1.25, 1700000000000, 1700000000000
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `book_media_files` (
                `fileId`, `bookId`, `fileName`, `role`, `editionLabel`,
                `sizeBytes`, `pairedChapterTxtFileId`, `pairedCoverFileId`,
                `pairedCoverThumbnailLink`, `sortOrder`
            ) VALUES (
                'epub_1', 'book_1', 'book.epub', 'EPUB', 'Standard EPUB',
                1048576, NULL, NULL, NULL, 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `audio_chapters` (
                `bookId`, `audioKey`, `chapterIndex`, `title`, `trackIndex`, `startMs`, `endMs`
            ) VALUES (
                'book_1', 'audio_1', 0, 'Chapter 1', 0, 0, 600000
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `chapter_links` (
                `bookId`, `audioKey`, `epubChapterHref`, `epubChapterTitle`,
                `audioChapterIndex`, `audioChapterTitle`, `audioTrackIndex`,
                `audioStartMs`, `audioEndMs`, `isManualOverride`
            ) VALUES (
                'book_1', 'audio_1', 'ch1.xhtml', 'Chapter 1',
                0, 'Chapter 1', 0, 0, 600000, 0
            )
            """.trimIndent()
        )
    }
}
