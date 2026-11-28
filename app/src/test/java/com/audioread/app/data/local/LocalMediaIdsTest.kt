package com.audioread.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMediaIdsTest {

    @Test
    fun `isLocalId distinguishes local identifiers from Drive identifiers`() {
        assertTrue(LocalMediaIds.isLocalId("local::file::content://foo"))
        assertTrue(LocalMediaIds.isLocalId("local::book::abc"))
        assertFalse(LocalMediaIds.isLocalId("1AbC_DriveFileId"))
        assertFalse(LocalMediaIds.isLocalId(null))
        assertFalse(LocalMediaIds.isLocalId(""))
    }

    @Test
    fun `toLocalFileId and extractLocalUri round-trip URIs accurately`() {
        val rawUri = "content://com.android.externalstorage.documents/tree/primary%3ABooks/document/primary%3ABooks%2FHail.epub"
        val fileId = LocalMediaIds.toLocalFileId(rawUri)
        assertTrue(LocalMediaIds.isLocalId(fileId))
        assertTrue(fileId.startsWith(LocalMediaIds.LOCAL_PREFIX))
        assertEquals(rawUri, LocalMediaIds.extractLocalUri(fileId))
    }

    @Test
    fun `toLocalBookId is deterministic and unique per tree and node key`() {
        val treeA = "content://tree/booksA"
        val treeB = "content://tree/booksB"
        val id1 = LocalMediaIds.toLocalBookId(treeA, "folder/Project Hail Mary")
        val id2 = LocalMediaIds.toLocalBookId(treeA, "folder/Project Hail Mary")
        val id3 = LocalMediaIds.toLocalBookId(treeB, "folder/Project Hail Mary")
        val id4 = LocalMediaIds.toLocalBookId(treeA, "folder/Dune")

        assertTrue(LocalMediaIds.isLocalId(id1))
        assertEquals(id1, id2)
        assertNotEquals(id1, id3)
        assertNotEquals(id1, id4)
    }

    @Test
    fun `cache file names are deterministic filesystem-safe strings`() {
        val epubA = LocalMediaIds.epubCacheFileName("local::file::content://a/book1.epub")
        val epubB = LocalMediaIds.epubCacheFileName("local::file::content://a/book2.epub")
        assertEquals(epubA, LocalMediaIds.epubCacheFileName("local::file::content://a/book1.epub"))
        assertNotEquals(epubA, epubB)
        assertFalse(epubA.contains("/"))
        assertFalse(epubA.contains(":"))

        val coverA = LocalMediaIds.mediaCoverCacheFileName("book-1", "audio-1")
        val coverB = LocalMediaIds.mediaCoverCacheFileName("book-1", "audio-2")
        assertEquals(coverA, LocalMediaIds.mediaCoverCacheFileName("book-1", "audio-1"))
        assertNotEquals(coverA, coverB)
        assertFalse(coverA.contains("/"))
    }
}
