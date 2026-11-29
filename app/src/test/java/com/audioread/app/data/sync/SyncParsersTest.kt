package com.audioread.app.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SyncParsersTest {

    // Shapes taken from a real `stalign align --out-format gnp` package.
    private val manifest = """
        {"metadata":{"title":{"und":"Gratitude"},"conformsTo":["https://readium.org/webpub-manifest/profiles/guided-navigation"]},
         "links":[{"href":"manifest.json","type":"application/webpub+json","rel":["self"]}],
         "readingOrder":[
           {"href":"GND/c001.json","type":"application/guided-navigation+json","properties":{"references":[{"href":"OEBPS/c001.xhtml","type":"application/xhtml+xml"}]}},
           {"href":"GND/c002.json","type":"application/guided-navigation+json"}
         ]}
    """.trimIndent()

    private val gnd1 = """
        {"guided":[{"children":[
          {"audioref":"Audio/Gratitude%20%5BDan%20Woren%5D.m4b#t=153.76,161.1","role":["storyteller:matched"],"textref":"OEBPS/c001.xhtml#c001-s0"},
          {"audioref":"Audio/Gratitude%20%5BDan%20Woren%5D.m4b#t=161.1,168.9","textref":"OEBPS/c001.xhtml#c001-s1"}
        ]}]}
    """.trimIndent()

    private val gnd2 = """
        {"guided":[
          {"role":["chapter"],"textref":"OEBPS/c002.xhtml"},
          {"audioref":"Audio/Gratitude%20%5BDan%20Woren%5D.m4b#t=200,204.5","textref":"OEBPS/c002.xhtml#c002-s0"}
        ]}
    """.trimIndent()

    private fun zip(entries: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            entries.forEach { (name, text) ->
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray())
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun gnpParsesClipsInReadingOrderWithDecodedNames() {
        val bytes = zip(linkedMapOf("GND/c002.json" to gnd2, "manifest.json" to manifest, "GND/c001.json" to gnd1))
        val clips = GnpParser.parse(ByteArrayInputStream(bytes))
        assertEquals(3, clips.size)
        assertEquals("c001-s0", clips[0].fragment)
        assertEquals("OEBPS/c001.xhtml", clips[0].href)
        assertEquals("Gratitude [Dan Woren].m4b", clips[0].audioFile)
        assertEquals(153_760L, clips[0].startMs)
        assertEquals(161_100L, clips[0].endMs)
        assertEquals("c002-s0", clips[2].fragment)
        assertEquals(204_500L, clips[2].endMs)
    }

    @Test
    fun emptyGnpYieldsNoClips() {
        val empty = """{"metadata":{},"links":[],"readingOrder":[]}"""
        val clips = GnpParser.parse(ByteArrayInputStream(zip(mapOf("manifest.json" to empty))))
        assertTrue(clips.isEmpty())
    }

    @Test
    fun mediaFragmentFormats() {
        assertEquals(1.5 to 3.0, GnpParser.parseMediaFragment("t=1.5,3"))
        assertEquals(61.0 to 62.5, GnpParser.parseMediaFragment("t=npt:00:01:01,00:01:02.5"))
        assertNull(GnpParser.parseMediaFragment("t=5"))
        assertNull(GnpParser.parseMediaFragment("xywh=1,2,3,4"))
    }

    @Test
    fun markedSentencesKeepInlineTextAndDecodeEntities() {
        val xhtml = """
            <?xml version="1.0" encoding="utf-8"?>
            <!DOCTYPE html>
            <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
            <body>
              <h2><span id="Section0001.xhtml-s0" epub:type="storyteller:sentence-span">Chapter 1</span></h2>
              <!-- a comment <span id="x-s9">ignored</span> -->
              <p><span id="Section0001.xhtml-s7" epub:type="storyteller:sentence-span">"Do you not want to know who has taken it?" </span><span id="Section0001.xhtml-s8" epub:type="storyteller:sentence-span">cried his wife&#160;impatiently.</span></p>
              <p><span id="Section0001.xhtml-s9" epub:type="storyteller:sentence-span">"<i>You</i> want to tell me, &amp; I have <span class="x">no</span> objection."</span></p>
              <p><span class="other">Not a sentence.</span></p>
            </body></html>
        """.trimIndent()
        val sentences = MarkedSentenceExtractor.extract(xhtml)
        assertEquals(listOf("Section0001.xhtml-s0", "Section0001.xhtml-s7", "Section0001.xhtml-s8", "Section0001.xhtml-s9"), sentences.map { it.id })
        assertEquals("Chapter 1", sentences[0].text)
        assertEquals("\"Do you not want to know who has taken it?\"", sentences[1].text)
        assertEquals("cried his wife impatiently.", sentences[2].text)
        assertEquals("\"You want to tell me, & I have no objection.\"", sentences[3].text)
    }

    @Test
    fun markedSentencesSkipRubyAnnotationsLikeTheReader() {
        val xhtml = """<p><span id="c-s0" epub:type="storyteller:sentence-span"><ruby>漢<rt>かん</rt></ruby>字 is <b>kanji</b>.</span></p>"""
        val sentences = MarkedSentenceExtractor.extract(xhtml)
        assertEquals(1, sentences.size)
        assertEquals("漢字 is kanji.", sentences[0].text)
    }

    @Test
    fun manifestParsesAlignments() {
        val json = """
            {"version":1,"bookFolder":"[Jane Austen; 1813] Pride and Prejudice",
             "epubs":[{"original":"P.epub","marked":"Sync/P.marked.epub"}],
             "audiobooks":[{"narrator":"Rosamund Pike","path":"P [Rosamund Pike].m4b","kind":"single-file"}],
             "alignments":[{"originalEpub":"P.epub","markedEpub":"Sync/P.marked.epub","narrator":"Rosamund Pike",
               "audioPath":"P [Rosamund Pike].m4b","audioKind":"single-file","syncFile":"Sync/P__[Rosamund Pike].gnp"}]}
        """.trimIndent()
        val parsed = SyncManifestParser.parse(json)
        assertNotNull(parsed)
        assertEquals(1, parsed!!.alignments.size)
        assertEquals("Rosamund Pike", parsed.alignments[0].narrator)
        assertEquals("Sync/P__[Rosamund Pike].gnp", parsed.alignments[0].syncFile)
        assertNull(SyncManifestParser.parse("not json"))
    }

    @Test
    fun narrationSyncLooksUpSentencesByTrackAndPosition() {
        val clips = listOf(
            SyncClip("a.xhtml", "a-s0", "Book [N].m4b", 1_000, 4_000),
            SyncClip("a.xhtml", "a-s1", "Book [N].m4b", 4_000, 9_000),
            SyncClip("b.xhtml", "b-s0", "Book [N].m4b", 20_000, 25_000),
        )
        val sync = NarrationSync.build("N", clips, listOf("Book [N].m4b"), markedEpub = null)
        assertNull(sync.sentenceAt(0, 500))
        assertEquals("a-s0", sync.sentenceAt(0, 1_000)?.fragment)
        assertEquals("a-s1", sync.sentenceAt(0, 8_999)?.fragment)
        // A short pause after a sentence keeps it highlighted; a long gap does not.
        assertEquals("a-s1", sync.sentenceAt(0, 10_500)?.fragment)
        assertNull(sync.sentenceAt(0, 15_000))
        assertEquals("b-s0", sync.sentenceAt(0, 21_000)?.fragment)
        assertEquals("b-s0", sync.neighbour(sync.sentenceByFragment("a-s1")!!, 1)?.fragment)
        assertEquals("a-s0", sync.neighbour(sync.sentenceByFragment("a-s1")!!, -1)?.fragment)
    }

    @Test
    fun multiFileTracksResolveByName() {
        val clips = listOf(
            SyncClip("a.xhtml", "a-s0", "01 Opening.mp3", 0, 3_000),
            SyncClip("b.xhtml", "b-s0", "02 Middle.mp3", 500, 2_500),
            SyncClip("c.xhtml", "c-s0", "unknown.mp3", 0, 1_000),
        )
        val sync = NarrationSync.build("N", clips, listOf("01 Opening.mp3", "02 Middle.MP3"), markedEpub = null)
        assertEquals(2, sync.sentenceCount)
        assertEquals("a-s0", sync.sentenceAt(0, 1_000)?.fragment)
        assertEquals("b-s0", sync.sentenceAt(1, 1_000)?.fragment)
        assertEquals(1, sync.sentenceByFragment("b-s0")?.trackIndex)
        // Crossing from the last sentence of track 0 to the first of track 1.
        assertEquals("b-s0", sync.neighbour(sync.sentenceByFragment("a-s0")!!, 1)?.fragment)
    }

    @Test
    fun narratorLabelComesFromLastBracket() {
        assertEquals("Rosamund Pike", SyncRepository.narratorLabel("Pride and Prejudice [Rosamund Pike].m4b"))
        assertEquals("X.gnp", SyncRepository.baseName("Sync/X.gnp"))
    }
}
