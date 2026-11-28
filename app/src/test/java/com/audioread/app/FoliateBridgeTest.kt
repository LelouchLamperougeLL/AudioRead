package com.audioread.app.reader

import com.audioread.app.data.parser.EpubTocItem
import org.junit.Assert.assertEquals
import org.junit.Test

class FoliateBridgeTest {

    @Test
    fun `every JavascriptInterface callback invokes its target lambda exactly once without recursion`() {
        var bridgeReadyCount = 0
        var bookReadyCount = 0
        var centerTapCount = 0
        val errors = mutableListOf<String>()
        val loadedTocs = mutableListOf<List<EpubTocItem>>()
        val relocations = mutableListOf<RelocatePayload>()
        val loadedMetadata = mutableListOf<EpubBookMetadata>()
        var autoScrollStopCount = 0
        val footnotes = mutableListOf<FootnotePayload>()
        val selections = mutableListOf<com.audioread.app.ui.reader.ReaderSelection>()
        var selectionClearedCount = 0
        val tappedAnnotations = mutableListOf<String>()

        val bridge = FoliateBridge(
            onBridgeReadyCallback = { bridgeReadyCount++ },
            onBookReadyCallback = { bookReadyCount++ },
            onTocLoadedCallback = { loadedTocs += it },
            onRelocateCallback = { relocations += it },
            onCenterTapCallback = { centerTapCount++ },
            onErrorCallback = { errors += it },
            dispatchToMain = { block -> block() },
            onBookMetadataCallback = { loadedMetadata += it },
            onAutoScrollStoppedCallback = { autoScrollStopCount++ },
            onFootnoteClickedCallback = { footnotes += it },
            onTextSelectedCallback = { selections += it },
            onSelectionClearedCallback = { selectionClearedCount++ },
            onAnnotationTappedCallback = { tappedAnnotations += it }
        )

        bridge.onBridgeInitialized()
        bridge.onBookReady()
        bridge.onCenterTap()
        bridge.onError("Sample error")
        bridge.onTocLoaded(
            """[{"label":"Chapter 1","href":"ch1.xhtml","depth":0,"parentContext":"","sectionFraction":0.12}]"""
        )
        bridge.onRelocate(
            """{"cfi":"epubcfi(/6/4!/4/2:0)","fraction":0.25,"tocHref":"ch1.xhtml","tocLabel":"Chapter 1","pageCurrent":10,"pageTotal":40}"""
        )
        bridge.onBookMetadata(
            """{"title":"Project Hail Mary","author":"Andy Weir","publisher":"Ballantine","language":"en","published":"2021","description":"Ryland Grace wakes up alone."}"""
        )
        bridge.onAutoScrollStopped()
        bridge.onFootnoteClicked(
            """{"label":"4","text":"A chaise is a light two-wheeled carriage.","href":"notes.xhtml#fn4"}"""
        )
        bridge.onFootnoteClicked("""not valid json""")

        assertEquals(1, bridgeReadyCount)
        assertEquals(1, bookReadyCount)
        assertEquals(1, centerTapCount)
        assertEquals(listOf("Sample error"), errors)

        assertEquals(1, loadedTocs.size)
        assertEquals("Chapter 1", loadedTocs[0][0].label)
        assertEquals("ch1.xhtml", loadedTocs[0][0].href)
        assertEquals(0.12f, loadedTocs[0][0].sectionFraction, 0.0001f)

        assertEquals(1, relocations.size)
        assertEquals("epubcfi(/6/4!/4/2:0)", relocations[0].cfi)
        assertEquals(0.25f, relocations[0].fraction, 0.0001f)
        assertEquals("Chapter 1", relocations[0].tocLabel)
        assertEquals(10, relocations[0].pageCurrent)
        assertEquals(40, relocations[0].pageTotal)

        assertEquals(1, loadedMetadata.size)
        assertEquals("Project Hail Mary", loadedMetadata[0].title)
        assertEquals("Andy Weir", loadedMetadata[0].author)
        assertEquals("Ballantine", loadedMetadata[0].publisher)
        assertEquals(1, autoScrollStopCount)

        assertEquals(1, footnotes.size)
        assertEquals("4", footnotes[0].label)
        assertEquals("A chaise is a light two-wheeled carriage.", footnotes[0].text)
        assertEquals("notes.xhtml#fn4", footnotes[0].href)

        bridge.onTextSelected(
            """{"cfi":"epubcfi(/6/4!/4/8:2,/4/8:18)","text":"Grace? Are you there?","contextSentence":"Grace? Are you there?","sectionIndex":2,"rect":{"leftFraction":0.1,"topFraction":0.3,"rightFraction":0.7,"bottomFraction":0.36}}"""
        )
        bridge.onTextSelected("""{"cfi":"","text":"ignored"}""")
        bridge.onTextSelected("""invalid json""")
        bridge.onSelectionCleared()
        bridge.onAnnotationTapped("epubcfi(/6/4!/4/8:2,/4/8:18)")
        bridge.onAnnotationTapped("")

        assertEquals(1, selections.size)
        assertEquals("epubcfi(/6/4!/4/8:2,/4/8:18)", selections[0].cfi)
        assertEquals("Grace? Are you there?", selections[0].text)
        assertEquals(2, selections[0].sectionIndex)
        assertEquals(1, selectionClearedCount)
        assertEquals(listOf("epubcfi(/6/4!/4/8:2,/4/8:18)"), tappedAnnotations)
    }
}
