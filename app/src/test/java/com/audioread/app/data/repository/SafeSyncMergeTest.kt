package com.audioread.app.data.repository

import com.audioread.app.data.db.BookEntity
import com.audioread.app.data.drive.LibraryScanner
import com.audioread.app.data.local.LocalMediaIds
import com.audioread.app.data.prefs.LocalLibraryFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeSyncMergeTest {

    @Test
    fun `mergeScannedBookMetadata preserves valid user selections and falls back when removed`() {
        val existing = BookEntity(
            bookId = "b1",
            title = "Old Title",
            rawFolderName = "Book",
            author = "Embedded Author",
            selectedEpubFileId = "epub_custom",
            selectedAudioKey = "m4b_bray",
            audioType = BookEntity.AUDIO_TYPE_SINGLE_M4B
        )
        val scannedWithSameEditions = BookEntity(
            bookId = "b1",
            title = "New Title",
            rawFolderName = "Book",
            author = null,
            selectedEpubFileId = "epub_default",
            selectedAudioKey = "m4b_wheaton",
            audioType = BookEntity.AUDIO_TYPE_SINGLE_M4B
        )

        val mergedKeep = mergeScannedBookMetadata(
            existing = existing,
            scanned = scannedWithSameEditions,
            validEpubIds = setOf("epub_default", "epub_custom"),
            validAudioKeys = setOf("m4b_wheaton", "m4b_bray")
        )
        assertEquals("New Title", mergedKeep.title)
        assertEquals("Embedded Author", mergedKeep.author)
        assertEquals("epub_custom", mergedKeep.selectedEpubFileId)
        assertEquals("m4b_bray", mergedKeep.selectedAudioKey)
        assertEquals(BookEntity.AUDIO_TYPE_SINGLE_M4B, mergedKeep.audioType)

        val scannedSwitchedToMulti = scannedWithSameEditions.copy(
            selectedAudioKey = LibraryScanner.MULTI_FILE_AUDIO_KEY,
            audioType = BookEntity.AUDIO_TYPE_MULTI_FILE
        )
        val mergedFallback = mergeScannedBookMetadata(
            existing = existing,
            scanned = scannedSwitchedToMulti,
            validEpubIds = setOf("epub_default"),
            validAudioKeys = setOf(LibraryScanner.MULTI_FILE_AUDIO_KEY)
        )
        assertEquals("epub_default", mergedFallback.selectedEpubFileId)
        assertEquals(LibraryScanner.MULTI_FILE_AUDIO_KEY, mergedFallback.selectedAudioKey)
        assertEquals(BookEntity.AUDIO_TYPE_MULTI_FILE, mergedFallback.audioType)
    }

    @Test
    fun `isLocalBookSafeToPrune protects books in unreachable folders while pruning deleted books in healthy or removed folders`() {
        val healthyTree = "content://com.android.externalstorage.documents/tree/primary%3ABooks"
        val unreachableTree = "content://com.android.externalstorage.documents/tree/usb%3AAudio"
        val removedTree = "content://com.android.externalstorage.documents/tree/primary%3AOld"

        val configured = listOf(
            LocalLibraryFolder(healthyTree, "Books"),
            LocalLibraryFolder(unreachableTree, "USB")
        )

        val unreachableFile = LocalMediaIds.toLocalFileId("$unreachableTree/document/123")
        val healthyFile = LocalMediaIds.toLocalFileId("$healthyTree/document/456")
        val removedFile = LocalMediaIds.toLocalFileId("$removedTree/document/789")

        assertFalse(
            isLocalBookSafeToPrune(
                mediaFileIds = listOf(unreachableFile),
                configuredFolders = configured,
                reachableRootTreeUris = setOf(healthyTree),
                unreachableRootTreeUris = setOf(unreachableTree)
            )
        )
        assertTrue(
            isLocalBookSafeToPrune(
                mediaFileIds = listOf(healthyFile),
                configuredFolders = configured,
                reachableRootTreeUris = setOf(healthyTree),
                unreachableRootTreeUris = setOf(unreachableTree)
            )
        )
        assertTrue(
            isLocalBookSafeToPrune(
                mediaFileIds = listOf(removedFile),
                configuredFolders = configured,
                reachableRootTreeUris = setOf(healthyTree),
                unreachableRootTreeUris = setOf(unreachableTree)
            )
        )
        assertFalse(
            isLocalBookSafeToPrune(
                mediaFileIds = emptyList(),
                configuredFolders = configured,
                reachableRootTreeUris = setOf(healthyTree),
                unreachableRootTreeUris = setOf(unreachableTree)
            )
        )
    }
}
