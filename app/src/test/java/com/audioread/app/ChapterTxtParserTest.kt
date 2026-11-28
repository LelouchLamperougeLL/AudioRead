package com.audioread.app.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterTxtParserTest {

    @Test
    fun `parses real library chapter format with milliseconds and BOM`() {
        val raw = """
            |${'\uFEFF'}00:00:00.000 Opening Credits
            |00:00:12.886 Dedication
            |00:00:20.264 Chapter 1: The Earliest History
            |00:43:11.415 Chapter 2: Newboy
            |01:41:33.193 Chapter 3: Covenant
        """.trimMargin()

        val chapters = ChapterTxtParser.parse(raw, totalDurationMs = 7_200_000L)
        assertEquals(5, chapters.size)

        assertEquals("Opening Credits", chapters[0].title)
        assertEquals(0L, chapters[0].startMs)
        assertEquals(12_886L, chapters[0].endMs)

        assertEquals("Dedication", chapters[1].title)
        assertEquals(12_886L, chapters[1].startMs)
        assertEquals(20_264L, chapters[1].endMs)

        assertEquals("Chapter 1: The Earliest History", chapters[2].title)
        assertEquals(20_264L, chapters[2].startMs)

        assertEquals("Chapter 3: Covenant", chapters[4].title)
        assertEquals(((1 * 3600 + 41 * 60 + 33) * 1000L) + 193L, chapters[4].startMs)
        assertEquals(7_200_000L, chapters[4].endMs)
    }

    @Test
    fun `handles partial millisecond digits and ignores blank or malformed lines`() {
        val raw = """
            |
            |not a timestamp line
            |00:01:01.9 Chapter 1
            |00:00:34.5 Short Track
            |01:00:00 Exact Hour
        """.trimMargin()

        val chapters = ChapterTxtParser.parse(raw)
        assertEquals(3, chapters.size)

        assertEquals("Short Track", chapters[0].title)
        assertEquals(34_500L, chapters[0].startMs)
        assertEquals("Chapter 1", chapters[1].title)
        assertEquals(61_900L, chapters[1].startMs)
    }

    @Test
    fun `sorts timestamps chronologically and parses short MM SS format`() {
        val raw = """
            |00:01:01.9 Chapter 1
            |00:45.5 Intro
            |01:00:00 Exact Hour
        """.trimMargin()

        val chapters = ChapterTxtParser.parse(raw)
        assertEquals(3, chapters.size)
        assertEquals("Intro", chapters[0].title)
        assertEquals(45_500L, chapters[0].startMs)
        assertEquals("Chapter 1", chapters[1].title)
        assertEquals(61_900L, chapters[1].startMs)
        assertEquals("Exact Hour", chapters[2].title)
        assertEquals(3_600_000L, chapters[2].startMs)
        assertEquals(0L, chapters[2].endMs)
    }

    @Test
    fun `returns empty list when input has no valid lines`() {
        assertTrue(ChapterTxtParser.parse("hello\nworld").isEmpty())
    }
}
