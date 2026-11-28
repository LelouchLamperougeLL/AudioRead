package com.audioread.app.data.drive

import com.audioread.app.data.db.BookEntity
import com.audioread.app.data.db.BookMediaFileEntity
import com.audioread.app.data.parser.ByteRangeReader
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LibraryScannerTest {

    private class FakeDriveApi(
        private val metadata: Map<String, DriveFile>,
        private val children: Map<String, List<DriveFile>>
    ) : DriveApi {
        override suspend fun listChildren(folderId: String): List<DriveFile> = children[folderId].orEmpty()
        override suspend fun listRootFolders(): List<DriveFile> = emptyList()
        override suspend fun listSharedWithMeFolders(): List<DriveFile> = emptyList()
        override suspend fun getFileMetadata(fileId: String): DriveFile =
            metadata[fileId] ?: error("Missing metadata for $fileId")
        override suspend fun downloadText(fileId: String): String = ""
        override suspend fun downloadFile(fileId: String, destFile: File, onProgress: (Long, Long) -> Unit) {}
        override fun mediaStreamUrl(fileId: String): String = "https://example.com/$fileId"
        override fun createRangeReader(fileId: String): ByteRangeReader = ByteRangeReader { _, _ -> ByteArray(0) }
    }

    private fun folder(id: String, name: String) =
        DriveFile(id = id, name = name, mimeType = DriveFile.MIME_FOLDER)

    private fun shortcut(id: String, name: String, targetId: String) = DriveFile(
        id = id,
        name = name,
        mimeType = DriveFile.MIME_SHORTCUT,
        shortcutDetails = ShortcutDetails(targetId = targetId, targetMimeType = DriveFile.MIME_FOLDER)
    )

    private fun file(id: String, name: String, size: Long = 1000L, thumb: String? = null) = DriveFile(
        id = id,
        name = name,
        mimeType = "application/octet-stream",
        size = size.toString(),
        thumbnailLink = thumb
    )

    @Test
    fun `scans 3-level nested series, skips auxiliary folders, pairs multi-editions, and preserves progress`() = runTest {
        val shortcutId = "shortcut_root"
        val realRootId = "audiobooks_root"

        val metadata = mapOf(
            shortcutId to shortcut(shortcutId, "Audiobooks", realRootId),
            realRootId to folder(realRootId, "Audiobooks")
        )

        val children = mapOf(
            realRootId to listOf(
                folder("elderlings", "[Robin Hobb; 1995-2017] The Realm of the Elderlings"),
                folder("martian", "[Andy Weir; 2011] The Martian"),
                folder("multifile", "[Custom] Multi Track Book")
            ),
            "elderlings" to listOf(
                folder("farseer", "[1995-1997] The Farseer Trilogy")
            ),
            "farseer" to listOf(
                folder("maps_dir", "Maps & Illustrations"),
                folder("apprentice", "[1995] Assassin's Apprentice")
            ),
            "maps_dir" to listOf(
                file("map_img", "001 Six Duchies.jpg")
            ),
            "apprentice" to listOf(
                file("app_epub", "Assassin's Apprentice [Robin Hobb].epub", 15_000_000),
                file("app_m4b", "Assassin's Apprentice [Joe Eyre].m4b", 900_000_000),
                file("app_txt", "Assassin's Apprentice.txt", 1200),
                file("app_png", "Assassin's Apprentice.png", 4_000_000, thumb = "https://thumb/app")
            ),
            "martian" to listOf(
                file("martian_epub", "The Martian [Andy Weir].epub", 2_200_000),
                file("martian_bray_m4b", "The Martian [R.C. Bray].m4b", 954_000_000),
                file("martian_bray_txt", "The Martian [R.C. Bray].txt", 4988),
                file("martian_wheaton_m4b", "The Martian [Wil Wheaton].m4b", 633_000_000),
                file("martian_bare_txt", "The Martian.txt", 5160),
                file("martian_png", "The Martian.png", 5_200_000, thumb = "https://thumb/martian")
            ),
            "multifile" to listOf(
                file("mf_epub", "Book.epub"),
                file("mf_10", "10_Chapter_10.mp3"),
                file("mf_02", "02_Chapter_2.mp3")
            )
        )

        val existingMartian = BookEntity(
            bookId = "martian",
            title = "The Martian",
            rawFolderName = "[Andy Weir; 2011] The Martian",
            selectedEpubFileId = "martian_epub",
            selectedAudioKey = "martian_wheaton_m4b",
            epubLocalPath = "/data/epubs/martian_epub.epub",
            lastEpubCfi = "epubcfi(/6/8!/4/2:10)",
            lastEpubFraction = 0.42f,
            lastAudioPositionMs = 1_234_567L,
            playbackSpeed = 1.5f,
            lastOpenedEpochMs = 999_999L
        )

        val scanner = LibraryScanner(FakeDriveApi(metadata, children))
        val results = scanner.scanLibrary(
            rootFolderId = shortcutId,
            existingBooks = mapOf("martian" to existingMartian),
            nowEpochMs = 5_000_000L
        )

        // Maps & Illustrations must NOT be scanned as a book
        assertEquals(3, results.size)
        assertFalse(results.any { it.book.bookId == "maps_dir" })

        val apprentice = results.first { it.book.bookId == "apprentice" }
        assertEquals("Assassin's Apprentice", apprentice.book.title)
        assertEquals("Robin Hobb", apprentice.book.author) // inherited from grandparent series
        assertEquals("The Realm of the Elderlings / The Farseer Trilogy", apprentice.book.seriesPath)
        assertEquals("https://thumb/app", apprentice.book.coverThumbnailLink)

        val martian = results.first { it.book.bookId == "martian" }
        // Preserved user state
        assertEquals("epubcfi(/6/8!/4/2:10)", martian.book.lastEpubCfi)
        assertEquals(1_234_567L, martian.book.lastAudioPositionMs)
        assertEquals(1.5f, martian.book.playbackSpeed, 0.001f)
        assertEquals("martian_wheaton_m4b", martian.book.selectedAudioKey)
        assertEquals("/data/epubs/martian_epub.epub", martian.book.epubLocalPath)

        // Exact-stem vs bare txt pairing
        val brayM4b = martian.mediaFiles.first { it.fileId == "martian_bray_m4b" }
        assertEquals("martian_bray_txt", brayM4b.pairedChapterTxtFileId)
        assertEquals("martian_png", brayM4b.pairedCoverFileId)

        val wheatonM4b = martian.mediaFiles.first { it.fileId == "martian_wheaton_m4b" }
        assertEquals("martian_bare_txt", wheatonM4b.pairedChapterTxtFileId)
        assertEquals("martian_png", wheatonM4b.pairedCoverFileId)

        val multi = results.first { it.book.bookId == "multifile" }
        assertEquals(BookEntity.AUDIO_TYPE_MULTI_FILE, multi.book.audioType)
        val tracks = multi.mediaFiles.filter { it.role == BookMediaFileEntity.ROLE_AUDIO_TRACK }
            .sortedBy { it.sortOrder }
        assertEquals(listOf("mf_02", "mf_10"), tracks.map { it.fileId })
        assertNotNull(multi.book.selectedAudioKey)
    }

    @Test
    fun `partial folder error sets hadErrors while keeping healthy books and applies default speed only to new books`() = runTest {
        val rootId = "root"
        val metadata = mapOf(rootId to folder(rootId, "Audiobooks"))
        val children = mapOf(
            rootId to listOf(
                folder("good_book", "[Author One] Healthy Book"),
                folder("bad_folder", "Broken Subfolder"),
                folder("existing_book", "[Author Two] Old Book")
            ),
            "good_book" to listOf(file("g_epub", "Healthy.epub", 1_000_000L)),
            "existing_book" to listOf(file("e_epub", "Old.epub", 1_000_000L))
        )

        val apiWithOneFailure = object : DriveApi {
            override suspend fun listChildren(folderId: String): List<DriveFile> {
                if (folderId == "bad_folder") throw DriveApiException(403, "Forbidden")
                return children[folderId].orEmpty()
            }
            override suspend fun listRootFolders(): List<DriveFile> = emptyList()
            override suspend fun listSharedWithMeFolders(): List<DriveFile> = emptyList()
            override suspend fun getFileMetadata(fileId: String): DriveFile =
                metadata[fileId] ?: folder(fileId, "Library")
            override suspend fun downloadText(fileId: String): String = ""
            override suspend fun downloadFile(fileId: String, destFile: File, onProgress: (Long, Long) -> Unit) {}
            override fun mediaStreamUrl(fileId: String): String = "https://example.com/$fileId"
            override fun createRangeReader(fileId: String): ByteRangeReader = ByteRangeReader { _, _ -> ByteArray(0) }
        }

        val existingOld = BookEntity(
            bookId = "existing_book",
            title = "Old Book",
            rawFolderName = "[Author Two] Old Book",
            playbackSpeed = 1.75f
        )

        val scanner = LibraryScanner(apiWithOneFailure)
        val outcome = scanner.scanLibraryDetailed(
            rootFolderId = rootId,
            existingBooks = mapOf("existing_book" to existingOld),
            defaultPlaybackSpeed = 1.35f
        )

        assertTrue(outcome.hadErrors)
        assertEquals(setOf("bad_folder"), outcome.failedFolderIds)
        assertEquals(2, outcome.books.size)

        val newlyAdded = outcome.books.first { it.book.bookId == "good_book" }
        assertEquals(1.35f, newlyAdded.book.playbackSpeed, 0.001f)

        val preserved = outcome.books.first { it.book.bookId == "existing_book" }
        assertEquals(1.75f, preserved.book.playbackSpeed, 0.001f)
    }
}
