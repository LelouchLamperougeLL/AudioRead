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

        val bridge = FoliateBridge(
            onBridgeReadyCallback = { bridgeReadyCount++ },
            onBookReadyCallback = { bookReadyCount++ },
            onTocLoadedCallback = { loadedTocs += it },
            onRelocateCallback = { relocations += it },
            onCenterTapCallback = { centerTapCount++ },
            onErrorCallback = { errors += it },
            dispatchToMain = { block -> block() }
        )

        bridge.onBridgeInitialized()
        bridge.onBookReady()
        bridge.onCenterTap()
        bridge.onError("Sample error")
        bridge.onTocLoaded(
            """[{"label":"Chapter 1","href":"ch1.xhtml","depth":0,"parentContext":""}]"""
        )
        bridge.onRelocate(
            """{"cfi":"epubcfi(/6/4!/4/2:0)","fraction":0.25,"tocHref":"ch1.xhtml","tocLabel":"Chapter 1","pageCurrent":10,"pageTotal":40}"""
        )

        assertEquals(1, bridgeReadyCount)
        assertEquals(1, bookReadyCount)
        assertEquals(1, centerTapCount)
        assertEquals(listOf("Sample error"), errors)

        assertEquals(1, loadedTocs.size)
        assertEquals("Chapter 1", loadedTocs[0][0].label)
        assertEquals("ch1.xhtml", loadedTocs[0][0].href)

        assertEquals(1, relocations.size)
        assertEquals("epubcfi(/6/4!/4/2:0)", relocations[0].cfi)
        assertEquals(0.25f, relocations[0].fraction, 0.0001f)
        assertEquals("Chapter 1", relocations[0].tocLabel)
        assertEquals(10, relocations[0].pageCurrent)
        assertEquals(40, relocations[0].pageTotal)
    }
}
