package com.audioread.app.ui.reader

import com.audioread.app.data.db.AudioChapterEntity
import com.audioread.app.data.db.ChapterLinkEntity
import com.audioread.app.data.db.HighlightEntity
import com.audioread.app.data.parser.EpubTocItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HighlightHelpersTest {

    @Test
    fun `computeSelectionToolbarOffset places pill above middle selection and flips near top edge`() {
        val midRect = ReaderSelectionRect(
            leftFraction = 0.2f,
            topFraction = 0.5f,
            rightFraction = 0.8f,
            bottomFraction = 0.55f
        )
        val (midX, midY) = computeSelectionToolbarOffset(
            selectionRect = midRect,
            containerWidthPx = 1080,
            containerHeightPx = 2200,
            toolbarWidthPx = 600,
            toolbarHeightPx = 200,
            marginPx = 24,
            gapPx = 20
        )
        // Expected above selection: 0.5 * 2200 - 200 - 20 = 880; horizontally centered: 540 - 300 = 240
        assertEquals(240, midX)
        assertEquals(880, midY)

        val topEdgeRect = ReaderSelectionRect(
            leftFraction = 0.0f,
            topFraction = 0.02f,
            rightFraction = 0.2f,
            bottomFraction = 0.06f
        )
        val (topX, topY) = computeSelectionToolbarOffset(
            selectionRect = topEdgeRect,
            containerWidthPx = 1080,
            containerHeightPx = 2200,
            toolbarWidthPx = 600,
            toolbarHeightPx = 200,
            marginPx = 24,
            gapPx = 20
        )
        // Above would be negative -> flips below bottom (0.06 * 2200 + 20 = 152), x clamped to marginPx
        assertEquals(24, topX)
        assertEquals(152, topY)
    }

    @Test
    fun `formatQuoteForShare formats typographic quotation with and without author`() {
        assertEquals(
            "“Grace? Are you there?”\n— Project Hail Mary, Andy Weir",
            formatQuoteForShare("  Grace? Are you there?  ", "Project Hail Mary", "Andy Weir")
        )
        assertEquals(
            "“It is a truth universally acknowledged.”\n— Pride and Prejudice",
            formatQuoteForShare("It is a truth universally acknowledged.", "Pride and Prejudice", null)
        )
    }

    @Test
    fun `formatHighlightsAsMarkdown groups by chapter with blockquotes and notes`() {
        val items = listOf(
            HighlightEntity(
                id = 1,
                bookId = "b1",
                cfi = "c1",
                text = "First line\nSecond line",
                note = "Important insight",
                color = HighlightEntity.COLOR_YELLOW,
                style = HighlightEntity.STYLE_SOLID,
                chapterLabel = "Chapter 1",
                createdAt = 100L,
                updatedAt = 100L
            ),
            HighlightEntity(
                id = 2,
                bookId = "b1",
                cfi = "c2",
                text = "Another quote",
                note = null,
                color = HighlightEntity.COLOR_BLUE,
                style = HighlightEntity.STYLE_UNDERLINE,
                chapterLabel = null,
                createdAt = 200L,
                updatedAt = 200L
            )
        )

        val md = formatHighlightsAsMarkdown("Dune", "Frank Herbert", items)
        assertTrue(md.startsWith("# Dune\n*Frank Herbert*"))
        assertTrue(md.contains("## Chapter 1"))
        assertTrue(md.contains("- **[Yellow]**\n  > First line\n> Second line\n  Note: Important insight"))
        assertTrue(md.contains("## Book Highlights"))
        assertTrue(md.contains("- **[Blue]**\n  > Another quote"))
    }

    @Test
    fun `interpolateAudioTargetForSelection interpolates paired chapter position`() {
        val toc = listOf(
            EpubTocItem(label = "Chapter 1", href = "ch1.xhtml", sectionFraction = 0.0f),
            EpubTocItem(label = "Chapter 2", href = "ch2.xhtml", sectionFraction = 0.5f)
        )
        val links = listOf(
            ChapterLinkEntity(
                bookId = "b1",
                audioKey = "a1",
                epubChapterHref = "ch1.xhtml",
                epubChapterTitle = "Chapter 1",
                audioChapterIndex = 0,
                audioChapterTitle = "Ch 1",
                audioTrackIndex = 0,
                audioStartMs = 0L,
                audioEndMs = 100_000L
            ),
            ChapterLinkEntity(
                bookId = "b1",
                audioKey = "a1",
                epubChapterHref = "ch2.xhtml",
                epubChapterTitle = "Chapter 2",
                audioChapterIndex = 1,
                audioChapterTitle = "Ch 2",
                audioTrackIndex = 0,
                audioStartMs = 100_000L,
                audioEndMs = 300_000L
            )
        )
        val chapters = listOf(
            AudioChapterEntity(bookId = "b1", audioKey = "a1", chapterIndex = 0, title = "Ch 1", trackIndex = 0, startMs = 0L, endMs = 100_000L),
            AudioChapterEntity(bookId = "b1", audioKey = "a1", chapterIndex = 1, title = "Ch 2", trackIndex = 0, startMs = 100_000L, endMs = 300_000L)
        )

        val target = interpolateAudioTargetForSelection(
            currentEpubFraction = 0.25f,
            toc = toc,
            currentHref = "ch1.xhtml",
            links = links,
            audioChapters = chapters,
            totalAudioDurationMs = 300_000L
        )
        assertNotNull(target)
        assertEquals(0, target!!.first)
        assertEquals(50_000L, target.second)

        assertNull(
            interpolateAudioTargetForSelection(
                currentEpubFraction = 0.5f,
                toc = emptyList(),
                currentHref = "",
                links = emptyList(),
                audioChapters = emptyList(),
                totalAudioDurationMs = 0L
            )
        )
    }
}
