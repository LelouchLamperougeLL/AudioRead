package com.audioread.app.tts

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class EdgeTtsSynthesizerTest {

    @get:Rule val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private val client = OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build()
    private val voice = TtsVoice(TtsEngineId.EDGE, "en-US-AriaNeural", "Aria", "en-US", "English (United States)", VoiceGender.FEMALE)

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.shutdown() }

    private fun synth(cache: java.io.File? = null) = EdgeTtsSynthesizer(
        client = client,
        cacheFile = cache,
        wssUrlFor = { id, gec -> server.url("/edge/v1?ConnectionId=$id&Sec-MS-GEC=$gec").toString() },
        voiceListUrlFor = { gec -> server.url("/voices/list?Sec-MS-GEC=$gec").toString() }
    )

    private fun audioFrame(bytes: ByteArray): okio.ByteString {
        val header = "X-RequestId:1\r\nContent-Type:audio/mpeg\r\nPath:audio\r\n".toByteArray()
        return (byteArrayOf((header.size shr 8).toByte(), (header.size and 0xFF).toByte()) + header + bytes).toByteString()
    }

    private fun fakeEdge(received: MutableList<String>, sendTurnEnd: Boolean = true) =
        MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                received += text
                if (text.contains("Path:ssml")) {
                    webSocket.send("Path:turn.start\r\n\r\n{}")
                    webSocket.send(audioFrame(byteArrayOf(1, 2, 3)))
                    webSocket.send(audioFrame(byteArrayOf(4, 5)))
                    if (sendTurnEnd) webSocket.send("X-RequestId:1\r\nPath:turn.end\r\n\r\n{}")
                    else webSocket.close(1011, "boom")
                }
            }

            override fun onOpen(webSocket: WebSocket, response: Response) = Unit

            // Complete the close handshake like the real server, so MockWebServer can shut down.
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }
        })

    @Test
    fun `synthesize collects audio frames until turn end`() = runBlocking {
        val received = CopyOnWriteArrayList<String>()
        server.enqueue(fakeEdge(received))
        val out = tmp.root.resolve("s1.mp3")
        synth().synthesize("Hello & <world>", voice, out)

        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), out.readBytes())
        assertTrue(received[0].contains("Path:speech.config"))
        assertTrue(received[1].contains("Path:ssml"))
        assertTrue(received[1].contains("Hello &amp; &lt;world&gt;"))
        assertTrue(received[1].contains("(en-US, AriaNeural)"))
        val req = server.takeRequest()
        assertEquals("chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold", req.getHeader("Origin"))
        assertTrue(req.getHeader("Cookie")!!.matches(Regex("muid=[0-9A-F]{32};")))
        assertEquals(null, req.getHeader("Authorization"))
        assertFalse(tmp.root.listFiles()!!.any { it.name.endsWith(".part") })
    }

    @Test
    fun `retries once after 403 handshake`() = runBlocking {
        val received = CopyOnWriteArrayList<String>()
        server.enqueue(MockResponse().setResponseCode(403).addHeader("Date", "Wed, 01 Jan 2031 00:00:00 GMT"))
        server.enqueue(fakeEdge(received))
        val out = tmp.root.resolve("s2.mp3")
        synth().synthesize("Hi", voice, out)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), out.readBytes())
        val first = server.takeRequest().requestUrl!!.queryParameter("Sec-MS-GEC")
        val second = server.takeRequest().requestUrl!!.queryParameter("Sec-MS-GEC")
        // Clock skew towards 2031 changes the token.
        assertEquals(EdgeTtsProtocol.secMsGec(1_924_992_000L), second)
        assertTrue(first != second)
    }

    @Test
    fun `close before turn end fails and leaves no file`() = runBlocking {
        server.enqueue(fakeEdge(CopyOnWriteArrayList(), sendTurnEnd = false))
        val out = tmp.root.resolve("s3.mp3")
        try {
            synth().synthesize("Hi", voice, out)
            fail("expected TtsException")
        } catch (e: TtsException) {
            // expected
        }
        assertFalse(out.exists())
    }

    @Test
    fun `voice list is cached on disk and reused`() = runBlocking {
        val body = """[{"ShortName":"en-GB-LibbyNeural","Gender":"Female","Locale":"en-GB"}]"""
        server.enqueue(MockResponse().setBody(body))
        val cache = tmp.root.resolve("tts/edge_voices.json")
        val first = synth(cache).voices()
        assertEquals("Libby", first.single().displayName)
        assertTrue(cache.isFile)
        // A fresh instance reads from disk without hitting the network.
        val second = synth(cache).voices()
        assertEquals(first, second)
        assertEquals(1, server.requestCount)
        // forceRefresh hits the network; on failure falls back to the stale copy.
        server.enqueue(MockResponse().setResponseCode(500))
        assertEquals(first, synth(cache).voices(forceRefresh = true))
        assertEquals(2, server.requestCount)
    }
}
