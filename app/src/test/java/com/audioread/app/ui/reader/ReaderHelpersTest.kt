package com.audioread.app.ui.reader

import com.audioread.app.data.parser.EpubTocItem
import com.audioread.app.data.prefs.ReaderTheme
import com.audioread.app.data.prefs.UserPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderHelpersTest {

    @Test
    fun `resolveEffectiveReaderTheme honors manual or auto day night preference`() {
        val manual = UserPreferences(
            readerTheme = ReaderTheme.NORD,
            readerAutoDayNight = false,
            readerDayTheme = ReaderTheme.LIGHT,
            readerNightTheme = ReaderTheme.AMOLED
        )
        assertEquals(ReaderTheme.NORD, resolveEffectiveReaderTheme(manual, systemInDark = false))
        assertEquals(ReaderTheme.NORD, resolveEffectiveReaderTheme(manual, systemInDark = true))

        val auto = manual.copy(readerAutoDayNight = true)
        assertEquals(ReaderTheme.LIGHT, resolveEffectiveReaderTheme(auto, systemInDark = false))
        assertEquals(ReaderTheme.AMOLED, resolveEffectiveReaderTheme(auto, systemInDark = true))
    }

    @Test
    fun `isBenignWebViewError filters ResizeObserver loop noise only`() {
        assertTrue(isBenignWebViewError("ResizeObserver loop completed with undelivered notifications."))
        assertTrue(isBenignWebViewError("resizeobserver loop limit exceeded"))
        assertFalse(isBenignWebViewError(null))
        assertFalse(isBenignWebViewError(""))
        assertFalse(isBenignWebViewError("Failed to parse OPF container"))
    }

    @Test
    fun `estimateTocPageNumber maps fractions to clamped 1-based pages`() {
        assertEquals(1, estimateTocPageNumber(0f, 400))
        assertEquals(201, estimateTocPageNumber(0.5f, 400))
        assertEquals(400, estimateTocPageNumber(1.0f, 400))
        assertEquals(0, estimateTocPageNumber(-1f, 400))
        assertEquals(0, estimateTocPageNumber(Float.NaN, 400))
        assertEquals(0, estimateTocPageNumber(0.5f, 0))
    }

    @Test
    fun `findActiveTocIndex matches exact href, base file href, or preceding fraction`() {
        val toc = listOf(
            EpubTocItem("Frontmatter", "text/cover.xhtml", sectionFraction = 0.0f),
            EpubTocItem("Chapter 1", "text/ch1.xhtml#start", sectionFraction = 0.08f),
            EpubTocItem("Chapter 2", "text/ch2.xhtml", sectionFraction = 0.35f),
            EpubTocItem("Chapter 3", "text/ch3.xhtml", sectionFraction = 0.72f)
        )

        assertEquals(1, findActiveTocIndex(toc, "text/ch1.xhtml#start", 0.1f))
        assertEquals(1, findActiveTocIndex(toc, "text/ch1.xhtml#p42", 0.2f))
        assertEquals(2, findActiveTocIndex(toc, "text/unlisted_interlude.xhtml", 0.50f))
        assertEquals(-1, findActiveTocIndex(emptyList(), "text/ch1.xhtml", 0.2f))
    }

    @Test
    fun `reader themes provide 6 light and 6 dark presets preserving legacy ids`() {
        assertEquals(12, ReaderTheme.entries.size)
        assertEquals(6, ReaderTheme.lightThemes().size)
        assertEquals(6, ReaderTheme.darkThemes().size)
        assertEquals(ReaderTheme.LIGHT, ReaderTheme.fromId("light"))
        assertEquals(ReaderTheme.SEPIA, ReaderTheme.fromId("sepia"))
        assertEquals(ReaderTheme.DARK, ReaderTheme.fromId("dark"))
        assertEquals(ReaderTheme.AMOLED, ReaderTheme.fromId("amoled"))
    }
}
