package com.audioread.app.ui.player

import com.audioread.app.data.db.AudioChapterEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPlayerHelpersTest {

    private fun chapter(index: Int, trackIndex: Int, startMs: Long): AudioChapterEntity {
        return AudioChapterEntity(
            id = index.toLong(),
            bookId = "book-1",
            audioKey = "main",
            chapterIndex = index,
            title = "Chapter ${index + 1}",
            trackIndex = trackIndex,
            startMs = startMs,
            endMs = startMs + 60_000L
        )
    }

    @Test
    fun `computeChapterDotFractions returns empty for non-positive duration or empty list`() {
        assertTrue(computeChapterDotFractions(emptyList(), 100_000L).isEmpty())
        assertTrue(computeChapterDotFractions(listOf(chapter(0, 0, 10_000L)), 0L).isEmpty())
    }

    @Test
    fun `computeChapterDotFractions filters by track, excludes edges, and spaces nearby dots`() {
        val chapters = listOf(
            chapter(0, trackIndex = 0, startMs = 0L),         // Filtered (edge 0%)
            chapter(1, trackIndex = 0, startMs = 100L),       // Filtered (< 0.5%)
            chapter(2, trackIndex = 1, startMs = 25_000L),    // Wrong trackIndex
            chapter(3, trackIndex = 0, startMs = 50_000L),    // 0.50
            chapter(4, trackIndex = 0, startMs = 20_000L),    // 0.20
            chapter(5, trackIndex = 0, startMs = 20_500L),    // 0.205 -> collapsed (< 0.014 apart)
            chapter(6, trackIndex = 0, startMs = 99_800L)     // Filtered (> 99.5%)
        )

        val dots = computeChapterDotFractions(
            chapters = chapters,
            totalDurationMs = 100_000L,
            currentTrackIndex = 0,
            minSpacingFraction = 0.014f
        )

        assertEquals(2, dots.size)
        assertEquals(0.20f, dots[0], 0.0001f)
        assertEquals(0.50f, dots[1], 0.0001f)
    }

    @Test
    fun `computeSkipIconGeometry defines unambiguous opposing open sectors and arrowheads`() {
        val rewind = computeSkipIconGeometry(isForward = false)
        assertEquals(-90f, rewind.startAngleDeg, 0.001f)
        assertEquals(275f, rewind.sweepAngleDeg, 0.001f)
        assertEquals(-1, rewind.arrowPointDirection)

        val forward = computeSkipIconGeometry(isForward = true)
        assertEquals(-90f, forward.startAngleDeg, 0.001f)
        assertEquals(-275f, forward.sweepAngleDeg, 0.001f)
        assertEquals(+1, forward.arrowPointDirection)
    }
}
