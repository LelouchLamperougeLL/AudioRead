package com.audioread.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekHistoryTrackerTest {

    @Test
    fun ignoresTinySeeksAndRecordsSignificantJumpsLifo() {
        val tracker = SeekHistoryTracker(maxEntries = 3, minJumpDeltaMs = 3_000L)

        // Too small (< 3s)
        assertFalse(tracker.recordBeforeJump(0, 10_000L, "Ch 1", 0, 12_000L, "Tiny"))
        assertTrue(tracker.entries().isEmpty())

        // Significant jump
        assertTrue(tracker.recordBeforeJump(0, 10_000L, "Ch 1", 0, 40_000L, "Skip forward"))
        // Deduplicated within 2s of top
        assertFalse(tracker.recordBeforeJump(0, 11_000L, "Ch 1", 0, 50_000L, "Skip again"))

        assertTrue(tracker.recordBeforeJump(0, 40_000L, "Ch 2", 0, 120_000L, "Scrub"))
        assertTrue(tracker.recordBeforeJump(0, 120_000L, "Ch 3", 1, 0L, "Next chapter"))
        assertTrue(tracker.recordBeforeJump(1, 50_000L, "Ch 4", 1, 90_000L, "Skip forward"))

        // Capped at maxEntries = 3
        val all = tracker.entries()
        assertEquals(3, all.size)
        assertEquals("Ch 4", all[0].chapterTitle)
        assertEquals(50_000L, all[0].positionMs)

        val popped = tracker.popLatest()
        assertEquals("Ch 4", popped?.chapterTitle)
        assertEquals(2, tracker.entries().size)

        tracker.clear()
        assertNull(tracker.popLatest())
    }
}
