package com.audioread.app.tts

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeTtsProtocolTest {

    @Test
    fun `secMsGec input is rounded windows file time plus client token`() {
        val winSeconds = 1_732_000_123L + 11_644_473_600L
        val rounded = winSeconds - (winSeconds % 300)
        val ticks = java.math.BigInteger.valueOf(rounded).multiply(java.math.BigInteger.valueOf(10_000_000L))
        assertEquals(
            ticks.toString() + "6A5AA1D4EAFF4E9FB37E23D68491D6F4",
            String(EdgeTtsProtocol.gecInput(1_732_000_123L), Charsets.US_ASCII)
        )
    }

    @Test
    fun `secMsGec v2 has cs64 and digest parts`() {
        val gec = EdgeTtsProtocol.secMsGec(1_732_000_123L)
        val parts = gec.split('-')
        assertEquals(2, parts.size)
        assertEquals(16, parts[0].length)
        assertEquals(64, parts[1].length)
        assertTrue(gec.replace("-", "").all { it in '0'..'9' || it in 'A'..'F' })
    }

    @Test
    fun `secMsGec v2 regression vectors`() {
        // Produced by this implementation on 2026-11-29, when the live Edge service accepted its
        // tokens (HTTP 101 + MP3 audio). A change here means the token algorithm changed.
        assertEquals(
            "903F0DA934398301-3B93DB32CB9F28F1CB942D6BD41C529E86EE4A2DFD4903A7EDF5978303E8C2E0",
            EdgeTtsProtocol.secMsGec(1_795_957_000L)
        )
        assertEquals(
            "2CD23A2CA0B2595A-F3C846C370E05F9CC83ACC5F995C5F5D87A4D0F14CE8936A0F902E64099E38A2",
            EdgeTtsProtocol.secMsGec(1_700_000_000L)
        )
        assertEquals(
            "BA405D1577B8E0CE-61F01E88539977A1A1E969572D82EECFA45FB1E5DEBD122D6ACBAF0054F959E5",
            EdgeTtsProtocol.secMsGec(1_234_567_890L)
        )
    }

    @Test
    fun `secMsGec rounds down to 300 second windows`() {
        // 11644473600 is a multiple of 300, so windows align with unix multiples of 300.
        val start = 1_732_000_200L
        assertEquals(0L, (start + EdgeTtsProtocol.WIN_EPOCH_SECONDS) % 300)
        val g = EdgeTtsProtocol.secMsGec(start)
        assertEquals(g, EdgeTtsProtocol.secMsGec(start + 1))
        assertEquals(g, EdgeTtsProtocol.secMsGec(start + 299))
        assertNotEquals(g, EdgeTtsProtocol.secMsGec(start + 300))
        assertNotEquals(g, EdgeTtsProtocol.secMsGec(start - 1))
    }

    @Test
    fun `urls carry token gec and version`() {
        val wss = EdgeTtsProtocol.wssUrl("abc", "GEC")
        assertEquals(
            "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1" +
                "?TrustedClientToken=6A5AA1D4EAFF4E9FB37E23D68491D6F4&ConnectionId=abc" +
                "&Sec-MS-GEC=GEC&Sec-MS-GEC-Version=2-143.0.3650.75",
            wss
        )
        assertTrue(EdgeTtsProtocol.voiceListUrl("GEC").startsWith(
            "https://speech.platform.bing.com/consumer/speech/synthesize/readaloud/voices/list" +
                "?trustedclienttoken=6A5AA1D4EAFF4E9FB37E23D68491D6F4&Sec-MS-GEC=GEC"
        ))
        assertTrue(EdgeTtsProtocol.USER_AGENT.contains("Edg/143.0.0.0"))
        assertEquals(32, EdgeTtsProtocol.muid().length)
        assertEquals(32, EdgeTtsProtocol.newId().length)
    }

    @Test
    fun `binary frame parsing splits header and audio`() {
        val header = "X-RequestId:1\r\nContent-Type:audio/mpeg\r\nPath:audio\r\n".toByteArray()
        val audio = byteArrayOf(1, 2, 3, 4, 5)
        val frame = byteArrayOf((header.size shr 8).toByte(), (header.size and 0xFF).toByte()) + header + audio
        val parsed = EdgeTtsProtocol.parseBinaryFrame(frame)!!
        assertEquals("audio", parsed.path)
        assertEquals("audio/mpeg", parsed.headers["Content-Type"])
        assertArrayEquals(audio, parsed.body)
    }

    @Test
    fun `binary frame with long header uses big endian length`() {
        val header = ("Path:audio\r\nX-Pad:" + "a".repeat(300)).toByteArray()
        assertTrue(header.size > 255)
        val frame = byteArrayOf((header.size shr 8).toByte(), (header.size and 0xFF).toByte()) + header + byteArrayOf(9)
        val parsed = EdgeTtsProtocol.parseBinaryFrame(frame)!!
        assertEquals("audio", parsed.path)
        assertArrayEquals(byteArrayOf(9), parsed.body)
    }

    @Test
    fun `malformed binary frames return null`() {
        assertNull(EdgeTtsProtocol.parseBinaryFrame(byteArrayOf(0)))
        assertNull(EdgeTtsProtocol.parseBinaryFrame(byteArrayOf(0, 10, 65)))
    }

    @Test
    fun `text frame path detection`() {
        val msg = "X-RequestId:abc\r\nContent-Type:application/json; charset=utf-8\r\nPath:turn.end\r\n\r\n{}"
        assertEquals("turn.end", EdgeTtsProtocol.textFramePath(msg))
        assertEquals("turn.start", EdgeTtsProtocol.textFramePath("Path:turn.start\r\n\r\n{\"Path\":\"x\"}"))
    }

    @Test
    fun `ssml escapes special characters and strips control chars`() {
        val raw = "Tom & \"Jerry\" <b>'hi'</b>\u0001\u000Bok"
        val cleaned = EdgeTtsProtocol.removeIncompatibleCharacters(raw)
        assertEquals("Tom & \"Jerry\" <b>'hi'</b>  ok", cleaned)
        val escaped = EdgeTtsProtocol.escapeXml(cleaned)
        assertEquals("Tom &amp; &quot;Jerry&quot; &lt;b&gt;&apos;hi&apos;&lt;/b&gt;  ok", escaped)
        val ssml = EdgeTtsProtocol.buildSsml("en-US-AriaNeural", escaped)
        assertEquals(
            "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='en-US'>" +
                "<voice name='en-US-AriaNeural'><prosody pitch='+0Hz' rate='+0%' volume='+0%'>" +
                escaped + "</prosody></voice></speak>",
            ssml
        )
        // Valid surrogate pairs (emoji) survive; lone surrogates are replaced.
        assertEquals("a😀b c", EdgeTtsProtocol.removeIncompatibleCharacters("a😀b\uD83Dc"))
    }

    @Test
    fun `messages follow edge-tts framing`() {
        val ts = EdgeTtsProtocol.dateToString(0L)
        assertEquals("Thu Jan 01 1970 00:00:00 GMT+0000 (Coordinated Universal Time)", ts)
        val cfg = EdgeTtsProtocol.speechConfigMessage(ts)
        assertTrue(cfg.startsWith("X-Timestamp:$ts\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n"))
        assertTrue(cfg.endsWith("\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}\r\n"))
        val ssml = EdgeTtsProtocol.ssmlMessage("rid", ts, "<speak/>")
        assertEquals(
            "X-RequestId:rid\r\nContent-Type:application/ssml+xml\r\nX-Timestamp:${ts}Z\r\nPath:ssml\r\n\r\n<speak/>",
            ssml
        )
    }

    @Test
    fun `voice name conversion mirrors edge-tts`() {
        assertEquals(
            "Microsoft Server Speech Text to Speech Voice (en-US, AriaNeural)",
            EdgeTtsProtocol.voiceNameForSsml("en-US-AriaNeural")
        )
        assertEquals(
            "Microsoft Server Speech Text to Speech Voice (zh-CN-liaoning, XiaobeiNeural)",
            EdgeTtsProtocol.voiceNameForSsml("zh-CN-liaoning-XiaobeiNeural")
        )
        assertEquals("custom", EdgeTtsProtocol.voiceNameForSsml("custom"))
    }

    @Test
    fun `splitText keeps short text and splits long text under the byte limit`() {
        assertEquals(listOf("Hello world."), EdgeTtsProtocol.splitText("Hello world."))
        val long = (1..400).joinToString(" ") { "word&$it" }
        val chunks = EdgeTtsProtocol.splitText(long, 200)
        assertTrue(chunks.size > 1)
        chunks.forEach { assertTrue(EdgeTtsProtocol.escapeXml(it).toByteArray().size <= 200) }
        assertEquals(long, chunks.joinToString(" "))
    }

    @Test
    fun `voice list json maps to TtsVoice`() {
        val json = """
            [
              {"Name":"Microsoft Server Speech Text to Speech Voice (en-US, AndrewMultilingualNeural)",
               "ShortName":"en-US-AndrewMultilingualNeural","Gender":"Male","Locale":"en-US",
               "FriendlyName":"Microsoft Andrew Online","VoiceTag":{"ContentCategories":["Conversation"]}},
              {"Name":"x","ShortName":"en-GB-LibbyNeural","Gender":"Female","Locale":"en-GB",
               "FriendlyName":"Microsoft Libby Online","VoiceTag":{}},
              {"Name":"x","ShortName":"en-US-AriaNeural","Gender":"Female","Locale":"en-US","FriendlyName":"Aria"},
              {"Name":"x","ShortName":"zh-CN-liaoning-XiaobeiNeural","Gender":"Female","Locale":"zh-CN-liaoning"},
              {"Name":"no short name"}
            ]
        """.trimIndent()
        val voices = EdgeTtsProtocol.parseVoiceList(json)
        assertEquals(listOf("en-GB-LibbyNeural", "en-US-AndrewMultilingualNeural", "en-US-AriaNeural", "zh-CN-liaoning-XiaobeiNeural"), voices.map { it.id })

        val libby = voices[0]
        assertEquals("Libby", libby.displayName)
        assertEquals("English (United Kingdom)", libby.localeLabel)
        assertEquals(VoiceGender.FEMALE, libby.gender)
        assertNull(libby.detail)
        assertEquals("EDGE:en-GB-LibbyNeural", libby.key)

        val andrew = voices[1]
        assertEquals("Andrew", andrew.displayName)
        assertEquals("Multilingual", andrew.detail)
        assertEquals(VoiceGender.MALE, andrew.gender)
        assertEquals("en-US", andrew.locale)
        assertEquals("English (United States)", andrew.localeLabel)
        assertEquals(TtsEngineId.EDGE, andrew.engine)

        assertEquals("Xiaobei", voices[3].displayName)
    }
}
