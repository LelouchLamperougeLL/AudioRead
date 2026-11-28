package com.audioread.app.playback

import com.audioread.app.data.db.AudioChapterEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChapterNavigationTest {

    private fun m4bChapters(): List<AudioChapterEntity> = listOf(
        AudioChapterEntity(1, "b", "k", 0, "Prologue", trackIndex = 0, startMs = 0L, endMs = 60_000L),
        AudioChapterEntity(2, "b", "k", 1, "Chapter 1", trackIndex = 0, startMs = 60_000L, endMs = 180_000L),
        AudioChapterEntity(3, "b", "k", 2, "Chapter 2", trackIndex = 0, startMs = 180_000L, endMs = 300_000L)
    )

    private fun multiTrackChapters(): List<AudioChapterEntity> = listOf(
        AudioChapterEntity(1, "b", "multi_file", 0, "Track 1", trackIndex = 0, startMs = 0L, endMs = 0L),
        AudioChapterEntity(2, "b", "multi_file", 1, "Track 2", trackIndex = 1, startMs = 0L, endMs = 0L),
        AudioChapterEntity(3, "b", "multi_file", 2, "Track 3", trackIndex = 2, startMs = 0L, endMs = 0L)
    )

    @Test
    fun `resolveChapterNavigationTarget handles single-file chapter restart, previous, and next`() {
        val chapters = m4bChapters()

        // More than 5s into Chapter 1 -> restarts Chapter 1
        assertEquals(0 to 60_000L, resolveChapterNavigationTarget(chapters, 0, 68_000L, isNext = false))
        // Within first 5s of Chapter 1 -> goes to Prologue
        assertEquals(0 to 0L, resolveChapterNavigationTarget(chapters, 0, 63_000L, isNext = false))
        // Next from Chapter 1 -> Chapter 2
        assertEquals(0 to 180_000L, resolveChapterNavigationTarget(chapters, 0, 90_000L, isNext = true))
        // Next at final chapter -> null
        assertNull(resolveChapterNavigationTarget(chapters, 0, 200_000L, isNext = true))
    }

    @Test
    fun `resolveChapterNavigationTarget crosses track boundaries on multi-file books`() {
        val tracks = multiTrackChapters()

        assertEquals(0 to 0L, resolveChapterNavigationTarget(tracks, 1, 2_000L, isNext = false))
        assertEquals(1 to 0L, resolveChapterNavigationTarget(tracks, 1, 15_000L, isNext = false))
        assertEquals(2 to 0L, resolveChapterNavigationTarget(tracks, 1, 15_000L, isNext = true))
    }

    @Test
    fun `computeCurrentChapterRemainingMs computes dynamic end dynamically`() {
        val chapters = m4bChapters()
        assertEquals(90_000L, computeCurrentChapterRemainingMs(chapters, 0, 90_000L, 300_000L))

        // When chapter endMs is missing (0), uses next chapter startMs
        val noEndChapters = listOf(
            AudioChapterEntity(1, "b", "k", 0, "Ch 1", trackIndex = 0, startMs = 0L, endMs = 0L),
            AudioChapterEntity(2, "b", "k", 1, "Ch 2", trackIndex = 0, startMs = 120_000L, endMs = 0L)
        )
        assertEquals(100_000L, computeCurrentChapterRemainingMs(noEndChapters, 0, 20_000L, 250_000L))
        // On last chapter without endMs, uses track duration
        assertEquals(100_000L, computeCurrentChapterRemainingMs(noEndChapters, 0, 150_000L, 250_000L))
    }
}
