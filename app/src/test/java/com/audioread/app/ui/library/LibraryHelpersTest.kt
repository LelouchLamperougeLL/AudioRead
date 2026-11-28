package com.audioread.app.ui.library

import com.audioread.app.data.db.BookEntity
import com.audioread.app.data.prefs.LibraryGroupBy
import com.audioread.app.data.prefs.LibrarySortBy
import com.audioread.app.ui.common.formatRemainingCompact
import com.audioread.app.ui.common.formatRemainingHuman
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryHelpersTest {

    private fun sampleBook(
        id: String,
        title: String,
        author: String? = null,
        series: String = "",
        audioPos: Long = 0L,
        audioDur: Long = 0L,
        epubFrac: Float = 0f,
        speed: Float = 1.0f,
        lastOpened: Long = 0L
    ) = BookEntity(
        bookId = id,
        title = title,
        rawFolderName = title,
        author = author,
        seriesPath = series,
        selectedAudioKey = if (audioDur > 0L) "audio_$id" else null,
        lastAudioPositionMs = audioPos,
        audioDurationMs = audioDur,
        lastEpubFraction = epubFrac,
        playbackSpeed = speed,
        lastOpenedEpochMs = lastOpened
    )

    @Test
    fun computesProgressAndSpeedAdjustedRemainingTime() {
        val book = sampleBook(
            id = "1",
            title = "The Poet Empress",
            audioPos = 3_600_000L, // 1h in
            audioDur = 7_200_000L, // 2h total
            speed = 2.0f,
            lastOpened = 100L
        )
        assertEquals(0.5f, computeBookProgressFraction(book), 0.001f)
        assertEquals(3_600_000L, computeRemainingAudioMs(book, speedAdjusted = false))
        assertEquals(1_800_000L, computeRemainingAudioMs(book, speedAdjusted = true))
        assertEquals("30:00", formatRemainingCompact(1_800_000L))
        assertEquals("6:17:27", formatRemainingCompact((6 * 3600L + 17 * 60L + 27L) * 1000L))
        assertEquals("00:05", formatRemainingCompact(5_000L))
        assertEquals("30 m left", formatRemainingHuman(1_800_000L))

        val epubOnly = sampleBook(id = "2", title = "No Audio", epubFrac = 0.77f)
        assertEquals(0.77f, computeBookProgressFraction(epubOnly), 0.001f)
        assertNull(computeRemainingAudioMs(epubOnly, speedAdjusted = true))
    }

    @Test
    fun groupsByAuthorStatusAndFlatCleanly() {
        val b1 = sampleBook("1", "Book A", author = "Zed", audioPos = 100L, audioDur = 200L, lastOpened = 10L)
        val b2 = sampleBook("2", "Book B", author = "Amy", epubFrac = 0.99f, lastOpened = 20L)
        val b3 = sampleBook("3", "Book C", author = null)

        val byAuthor = buildLibrarySections(
            books = listOf(b1, b2, b3),
            groupBy = LibraryGroupBy.AUTHORS,
            sortBy = LibrarySortBy.NAME,
            thenBy = LibrarySortBy.LAST_USED
        )
        assertEquals(listOf("Amy", "Zed", "Unknown Author"), byAuthor.map { it.title })

        val byStatus = buildLibrarySections(
            books = listOf(b1, b2, b3),
            groupBy = LibraryGroupBy.STATUS,
            sortBy = LibrarySortBy.NAME,
            thenBy = LibrarySortBy.NAME
        )
        assertEquals(listOf("In Progress", "Not Started", "Finished"), byStatus.map { it.title })
    }

    @Test
    fun resolvesResponsiveGridColumns() {
        assertEquals(3, resolveGridColumnCount(3, 393))
        assertEquals(2, resolveGridColumnCount(0, 393))
        assertEquals(3, resolveGridColumnCount(0, 600))
        assertEquals(4, resolveGridColumnCount(0, 760))
    }
}
