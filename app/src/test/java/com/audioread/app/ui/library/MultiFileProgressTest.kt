package com.audioread.app.ui.library

import com.audioread.app.data.db.BookEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MultiFileProgressTest {

    private fun multiFileBook(
        trackIndex: Int,
        posMs: Long,
        trackDurMs: Long,
        speed: Float = 1.0f,
        lastOpened: Long = 1_000L
    ) = BookEntity(
        bookId = "mf_1",
        title = "Multi Track Book",
        rawFolderName = "Multi Track Book",
        selectedAudioKey = "multi_file",
        audioType = BookEntity.AUDIO_TYPE_MULTI_FILE,
        lastAudioTrackIndex = trackIndex,
        lastAudioPositionMs = posMs,
        audioDurationMs = trackDurMs,
        playbackSpeed = speed,
        lastOpenedEpochMs = lastOpened
    )

    @Test
    fun `finishing Track 1 of multi-track book yields In Progress instead of Finished`() {
        val summaryWithSizesOnly = MultiFileAudioSummary(
            tracks = List(10) { idx ->
                MultiFileTrackInfo(
                    trackIndex = idx,
                    durationMs = if (idx == 0) 600_000L else 0L,
                    sizeBytes = 10_000_000L
                )
            }
        )
        val bookAtEndOfTrack1 = multiFileBook(trackIndex = 0, posMs = 600_000L, trackDurMs = 600_000L)

        val frac = computeBookProgressFraction(bookAtEndOfTrack1, summaryWithSizesOnly)
        assertEquals(0.10f, frac, 0.005f)
        assertEquals(BookReadingStatus.IN_PROGRESS, classifyBookStatus(bookAtEndOfTrack1, summaryWithSizesOnly))
        // Remaining time stays hidden (null) until all track durations are populated
        assertNull(computeRemainingAudioMs(bookAtEndOfTrack1, speedAdjusted = false, summaryWithSizesOnly))
    }

    @Test
    fun `computes exact duration-weighted progress and speed-adjusted remaining time when all durations known`() {
        val summaryWithDurations = MultiFileAudioSummary(
            tracks = listOf(
                MultiFileTrackInfo(trackIndex = 0, durationMs = 1_000_000L, sizeBytes = 5_000L),
                MultiFileTrackInfo(trackIndex = 1, durationMs = 2_000_000L, sizeBytes = 10_000L),
                MultiFileTrackInfo(trackIndex = 2, durationMs = 1_000_000L, sizeBytes = 5_000L)
            )
        )
        val book = multiFileBook(
            trackIndex = 1,
            posMs = 1_000_000L, // 1M past + 1M inside = 2M / 4M = 0.50
            trackDurMs = 2_000_000L,
            speed = 2.0f
        )

        assertEquals(0.50f, computeBookProgressFraction(book, summaryWithDurations), 0.001f)
        assertEquals(BookReadingStatus.IN_PROGRESS, classifyBookStatus(book, summaryWithDurations))
        assertEquals(2_000_000L, computeRemainingAudioMs(book, speedAdjusted = false, summaryWithDurations))
        assertEquals(1_000_000L, computeRemainingAudioMs(book, speedAdjusted = true, summaryWithDurations))

        val finishedBook = multiFileBook(trackIndex = 2, posMs = 960_000L, trackDurMs = 1_000_000L)
        assertEquals(BookReadingStatus.COMPLETED, classifyBookStatus(finishedBook, summaryWithDurations))
    }

    @Test
    fun `uniform fallback works even with zero sizes and zero durations`() {
        val uniformSummary = MultiFileAudioSummary(
            tracks = List(4) { idx -> MultiFileTrackInfo(trackIndex = idx, durationMs = 0L, sizeBytes = 0L) }
        )
        val bookAtTrack2 = multiFileBook(trackIndex = 2, posMs = 0L, trackDurMs = 0L)
        assertEquals(0.50f, computeBookProgressFraction(bookAtTrack2, uniformSummary), 0.001f)
        assertEquals(BookReadingStatus.IN_PROGRESS, classifyBookStatus(bookAtTrack2, uniformSummary))
    }

    @Test
    fun `resolveMultiFileSeekTarget maps EPUB reading percentage across multi-file tracks`() {
        val summaryWithDurations = MultiFileAudioSummary(
            tracks = listOf(
                MultiFileTrackInfo(trackIndex = 0, durationMs = 1_000_000L),
                MultiFileTrackInfo(trackIndex = 1, durationMs = 2_000_000L),
                MultiFileTrackInfo(trackIndex = 2, durationMs = 1_000_000L)
            )
        )
        val target = resolveMultiFileSeekTarget(0.5f, summaryWithDurations)
        assertEquals(1 to 1_000_000L, target)

        val sizeOnlySummary = MultiFileAudioSummary(
            tracks = listOf(
                MultiFileTrackInfo(trackIndex = 0, durationMs = 0L, sizeBytes = 100L),
                MultiFileTrackInfo(trackIndex = 1, durationMs = 0L, sizeBytes = 100L),
                MultiFileTrackInfo(trackIndex = 2, durationMs = 0L, sizeBytes = 200L)
            )
        )
        val sizeTarget = resolveMultiFileSeekTarget(0.75f, sizeOnlySummary)
        assertEquals(2 to 0L, sizeTarget)
    }
}
