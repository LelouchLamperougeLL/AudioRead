package com.audioread.app.reader

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReaderAssetIntegrityTest {

    private fun resolveAssetFile(relativePath: String): File {
        val candidates = listOf(
            File("src/main/assets/$relativePath"),
            File("app/src/main/assets/$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate asset $relativePath from working dir ${File(".").absolutePath}")
    }

    @Test
    fun `bridge js imports foliate view and overlayer and exposes annotation host methods`() {
        val bridgeJs = resolveAssetFile("reader/bridge.js").readText()
        assertTrue(
            "reader/bridge.js must import '../foliate/view.js' so <foliate-view> defines view.open()",
            bridgeJs.contains("import '../foliate/view.js'")
        )
        assertTrue(
            "reader/bridge.js must import Overlayer from '../foliate/overlayer.js'",
            bridgeJs.contains("import { Overlayer } from '../foliate/overlayer.js'")
        )
        assertTrue(
            "reader/bridge.js should guard customElements definition for foliate-view",
            bridgeJs.contains("whenDefined('foliate-view')")
        )
        listOf("setAnnotations", "addHighlight", "removeHighlight", "clearSelection").forEach { method ->
            assertTrue(
                "reader/bridge.js AudioReadHost should expose $method",
                bridgeJs.contains(method)
            )
        }
    }

    @Test
    fun `index html loads bridge js as module and view js registers foliate-view`() {
        val indexHtml = resolveAssetFile("reader/index.html").readText()
        val viewJs = resolveAssetFile("foliate/view.js").readText()

        assertTrue(
            "reader/index.html must load ./bridge.js with type=\"module\"",
            indexHtml.contains("""type="module"""") && indexHtml.contains("""./bridge.js""")
        )
        assertTrue(
            "foliate/view.js must define custom element 'foliate-view'",
            viewJs.contains("customElements.define('foliate-view'")
        )
    }
}
