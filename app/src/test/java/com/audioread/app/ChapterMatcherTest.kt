package com.audioread.app.data.parser

import com.audioread.app.data.db.AudioChapterEntity
import com.audioread.app.data.db.ChapterLinkEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterMatcherTest {

    private fun audio(idx: Int, title: String, startMs: Long = idx * 60_000L) = AudioChapterEntity(
        bookId = "book1",
        audioKey = "m4b1",
        chapterIndex = idx,
        title = title,
        trackIndex = 0,
        startMs = startMs,
        endMs = startMs + 60_000L
    )

    private fun toc(label: String, href: String, parent: String = "", depth: Int = 0) = EpubTocItem(
        label = label,
        href = href,
        depth = depth,
        parentContext = parent
    )

    @Test
    fun `disambiguates repeated chapter numbers across Parts monotonically like 1984`() {
        val audioChapters = listOf(
            audio(0, "Opening Credits"),
            audio(1, "Part I"),
            audio(2, "Chapter 1"),
            audio(3, "Chapter 2"),
            audio(4, "Part II"),
            audio(5, "Chapter 1"),
            audio(6, "Chapter 2"),
            audio(7, "End Credits")
        )

        val epubToc = listOf(
            toc("Part One", "part1.xhtml", depth = 0),
            toc("Chapter 1", "p1_ch1.xhtml", parent = "Part One", depth = 1),
            toc("Chapter 2", "p1_ch2.xhtml", parent = "Part One", depth = 1),
            toc("Part Two", "part2.xhtml", depth = 0),
            toc("Chapter 1", "p2_ch1.xhtml", parent = "Part Two", depth = 1),
            toc("Chapter 2", "p2_ch2.xhtml", parent = "Part Two", depth = 1)
        )

        val links = ChapterMatcher.matchChapters("book1", "m4b1", audioChapters, epubToc)

        // Credits must be skipped
        assertFalse(links.any { it.audioChapterTitle.contains("Credits") })

        val part1Ch1 = links.first { it.epubChapterHref == "p1_ch1.xhtml" }
        val part2Ch1 = links.first { it.epubChapterHref == "p2_ch1.xhtml" }
        assertEquals(2, part1Ch1.audioChapterIndex)
        assertEquals(5, part2Ch1.audioChapterIndex)

        val part2Ch2 = links.first { it.epubChapterHref == "p2_ch2.xhtml" }
        assertEquals(6, part2Ch2.audioChapterIndex)
    }

    @Test
    fun `matches roman numerals and spelled numbers to arabic chapters`() {
        val audioChapters = listOf(
            audio(0, "Chapter 1: Loomings"),
            audio(1, "Chapter 2: The Carpet-Bag"),
            audio(2, "Chapter 4: The Counterpane")
        )
        val epubToc = listOf(
            toc("Chapter I - Loomings", "c1.xhtml"),
            toc("Chapter Two: The Carpet-Bag", "c2.xhtml"),
            toc("Chapter IV", "c4.xhtml")
        )

        val links = ChapterMatcher.matchChapters("book1", "m4b1", audioChapters, epubToc)
        assertEquals(3, links.size)
        assertEquals("c1.xhtml", links[0].epubChapterHref)
        assertEquals("c2.xhtml", links[1].epubChapterHref)
        assertEquals("c4.xhtml", links[2].epubChapterHref)
    }

    @Test
    fun `preserves manual override links when recomputing auto matches`() {
        val audioChapters = listOf(
            audio(0, "Prologue", 10_000L),
            audio(1, "Chapter 1", 70_000L)
        )
        val epubToc = listOf(
            toc("Before the Fall", "c0.xhtml"),
            toc("Chapter 1", "c1.xhtml")
        )
        val manual = listOf(
            ChapterLinkEntity(
                bookId = "book1",
                audioKey = "m4b1",
                epubChapterHref = "c0.xhtml",
                epubChapterTitle = "Before the Fall",
                audioChapterIndex = 0,
                audioChapterTitle = "Prologue",
                audioTrackIndex = 0,
                audioStartMs = 10_000L,
                audioEndMs = 70_000L,
                isManualOverride = true
            )
        )

        val links = ChapterMatcher.matchChapters("book1", "m4b1", audioChapters, epubToc, manual)
        assertEquals(2, links.size)
        assertTrue(links.first { it.epubChapterHref == "c0.xhtml" }.isManualOverride)
        assertFalse(links.first { it.epubChapterHref == "c1.xhtml" }.isManualOverride)
    }
}
