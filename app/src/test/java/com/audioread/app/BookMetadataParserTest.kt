package com.audioread.app.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookMetadataParserTest {

    @Test
    fun `parses author year and title from real vault folder names`() {
        val orwell = BookMetadataParser.parseFolderName("[George Orwell; 1949] 1984")
        assertEquals("George Orwell", orwell.author)
        assertEquals("1949", orwell.year)
        assertEquals("1984", orwell.cleanTitle)

        val hobbSeries = BookMetadataParser.parseFolderName("[Robin Hobb; 1995-2017] The Realm of the Elderlings")
        assertEquals("Robin Hobb", hobbSeries.author)
        assertEquals("1995-2017", hobbSeries.year)
        assertEquals("The Realm of the Elderlings", hobbSeries.cleanTitle)

        val liuSeries = BookMetadataParser.parseFolderName(
            "[Cixin Liu; 2006-2010] Remembrance of Earth's Past (Chinese꞉ 地球往事; Dìqiú Wǎngshì)"
        )
        assertEquals("Cixin Liu", liuSeries.author)
        assertEquals("2006-2010", liuSeries.year)
        assertTrue(liuSeries.cleanTitle.startsWith("Remembrance of Earth's Past"))
    }

    @Test
    fun `parses year-only and bracketless folder names with natural sorting`() {
        val farseerBook = BookMetadataParser.parseFolderName("[1995] Assassin's Apprentice")
        assertNull(farseerBook.author)
        assertEquals("1995", farseerBook.year)
        assertEquals("Assassin's Apprentice", farseerBook.cleanTitle)

        val arc2 = BookMetadataParser.parseFolderName("ARC 2")
        val arc10 = BookMetadataParser.parseFolderName("ARC 10")
        assertNull(arc2.author)
        assertNull(arc2.year)
        assertTrue(arc2.sortKey < arc10.sortKey)
    }

    @Test
    fun `parses narrator and edition labels from filenames`() {
        val m4bBray = BookMetadataParser.parseMediaFileName("The Martian [R.C. Bray].m4b", "Andy Weir")
        assertEquals("The Martian", m4bBray.baseTitle)
        assertEquals("R.C. Bray", m4bBray.editionLabel)

        val m4bSfx = BookMetadataParser.parseMediaFileName(
            "Ready Player One (SFX Enhanced) [Wil Wheaton].m4b",
            "Ernest Cline"
        )
        assertEquals("Ready Player One", m4bSfx.baseTitle)
        assertEquals("SFX Enhanced · Wil Wheaton", m4bSfx.editionLabel)

        val epubStd = BookMetadataParser.parseMediaFileName(
            "Pride and Prejudice [Jane Austen].epub",
            "Jane Austen"
        )
        assertEquals("Jane Austen", epubStd.editionLabel)

        val epubAnnotated = BookMetadataParser.parseMediaFileName(
            "The Annotated Pride and Prejudice [Jane Austen; David M. Shapard].epub",
            "Jane Austen"
        )
        assertEquals("Jane Austen; David M. Shapard", epubAnnotated.editionLabel)
    }
}
