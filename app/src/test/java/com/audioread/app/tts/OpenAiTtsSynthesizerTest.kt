package com.audioread.app.tts

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OpenAiTtsSynthesizerTest {

    @get:Rule val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private val client = OkHttpClient()

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.shutdown() }

    private fun baseUrl(trailingSlash: Boolean = false) =
        server.url("/v1").toString().trimEnd('/') + if (trailingSlash) "/" else ""

    private fun synth(cfg: OpenAiTtsConfig) = OpenAiTtsSynthesizer(client) { cfg }

    private val bella = OpenAiTtsParsing.voiceFor("af_bella")

    @Test
    fun `synthesize posts json with auth and writes file`() = runBlocking {
        val audio = byteArrayOf(0x49, 0x44, 0x33, 7, 8, 9)
        server.enqueue(MockResponse().setBody(Buffer().write(audio)).addHeader("Content-Type", "audio/mpeg"))
        val out = tmp.root.resolve("a.mp3")
        synth(OpenAiTtsConfig(baseUrl(trailingSlash = true), "sk-test", "", "")).synthesize("Hello \"there\"", bella, out)

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/v1/audio/speech", req.path)
        assertEquals("Bearer sk-test", req.getHeader("Authorization"))
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals("tts-1", body["model"]!!.jsonPrimitive.content)
        assertEquals("Hello \"there\"", body["input"]!!.jsonPrimitive.content)
        assertEquals("af_bella", body["voice"]!!.jsonPrimitive.content)
        assertEquals("mp3", body["response_format"]!!.jsonPrimitive.content)
        assertArrayEquals(audio, out.readBytes())
        assertFalse(tmp.root.listFiles()!!.any { it.name.endsWith(".part") })
    }

    @Test
    fun `no auth header when api key blank and custom model kept`() = runBlocking {
        server.enqueue(MockResponse().setBody("mp3data"))
        val out = tmp.root.resolve("b.mp3")
        synth(OpenAiTtsConfig(baseUrl(), "  ", "kokoro", "")).synthesize("Hi", bella, out)
        val req = server.takeRequest()
        assertNull(req.getHeader("Authorization"))
        assertEquals("/v1/audio/speech", req.path)
        assertTrue(req.body.readUtf8().contains("\"model\":\"kokoro\""))
        assertEquals("mp3data", out.readText())
    }

    @Test
    fun `base url without v1 is used as is`() = runBlocking {
        server.enqueue(MockResponse().setBody("x"))
        val base = server.url("/").toString().trimEnd('/')
        synth(OpenAiTtsConfig(base, "", "", "")).synthesize("Hi", bella, tmp.root.resolve("c.mp3"))
        assertEquals("/audio/speech", server.takeRequest().path)
    }

    @Test
    fun `non 2xx throws with status and body and leaves no file`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{\"error\":\"bad key\"}" + "x".repeat(500)))
        val out = tmp.root.resolve("d.mp3")
        try {
            synth(OpenAiTtsConfig(baseUrl(), "k", "", "")).synthesize("Hi", bella, out)
            fail("expected TtsException")
        } catch (e: TtsException) {
            assertTrue(e.message!!.contains("401"))
            assertTrue(e.message!!.contains("bad key"))
            assertTrue(e.message!!.length < 300)
        }
        assertFalse(out.exists())
    }

    @Test
    fun `availability follows config`() = runBlocking {
        assertFalse(synth(OpenAiTtsConfig("", "", "", "")).isAvailable())
        assertTrue(synth(OpenAiTtsConfig(baseUrl(), "", "", "")).isAvailable())
    }

    @Test
    fun `voices from config string skip the network`() = runBlocking {
        val voices = synth(OpenAiTtsConfig(baseUrl(), "", "", "af_bella, bm_george\nnova,af_bella")).voices()
        assertEquals(listOf("af_bella", "bm_george", "nova"), voices.map { it.id })
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `voices fetched from kokoro endpoint`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"voices":["af_bella","bm_george"]}"""))
        val voices = synth(OpenAiTtsConfig(baseUrl(), "k", "", "")).voices()
        val req = server.takeRequest()
        assertEquals("/v1/audio/voices", req.path)
        assertEquals("Bearer k", req.getHeader("Authorization"))
        assertEquals(listOf("Bella", "George"), voices.map { it.displayName })
    }

    @Test
    fun `voices fall back to openai defaults when endpoint missing`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        val voices = synth(OpenAiTtsConfig(baseUrl(), "", "", "")).voices()
        assertEquals(OpenAiTtsParsing.OPENAI_DEFAULT_VOICES, voices.map { it.id })
        assertEquals("Alloy", voices.first().displayName)
        assertEquals("Multilingual", voices.first().localeLabel)
        assertEquals(VoiceGender.UNKNOWN, voices.first().gender)
    }

    @Test
    fun `parse voice ids accepts all response shapes`() {
        assertEquals(listOf("af_bella", "am_adam"), OpenAiTtsParsing.parseVoiceIds("""{"voices":["af_bella","am_adam"]}"""))
        assertEquals(listOf("alloy", "nova"), OpenAiTtsParsing.parseVoiceIds("""["alloy","nova"]"""))
        assertEquals(
            listOf("v1", "v2", "v3"),
            OpenAiTtsParsing.parseVoiceIds("""[{"id":"v1","name":"Voice 1"},{"voice_id":"v2"},{"name":"v3"},{"other":1}]""")
        )
        assertEquals(listOf("x"), OpenAiTtsParsing.parseVoiceIds("""{"voices":[{"name":"x"}]}"""))
        assertNull(OpenAiTtsParsing.parseVoiceIds("not json"))
        assertNull(OpenAiTtsParsing.parseVoiceIds("""{"foo":1}"""))
    }

    @Test
    fun `kokoro ids map gender locale and name`() {
        val bella = OpenAiTtsParsing.voiceFor("af_bella")
        assertEquals("Bella", bella.displayName)
        assertEquals(VoiceGender.FEMALE, bella.gender)
        assertEquals("en-US", bella.locale)
        assertEquals("English (United States)", bella.localeLabel)

        val george = OpenAiTtsParsing.voiceFor("bm_george")
        assertEquals("George", george.displayName)
        assertEquals(VoiceGender.MALE, george.gender)
        assertEquals("en-GB", george.locale)
        assertEquals("English (United Kingdom)", george.localeLabel)

        val nova = OpenAiTtsParsing.voiceFor("nova")
        assertEquals("Nova", nova.displayName)
        assertEquals("", nova.locale)
        assertEquals("Multilingual", nova.localeLabel)
        assertEquals(VoiceGender.UNKNOWN, nova.gender)
        assertEquals("OPENAI:nova", nova.key)
    }

    @Test
    fun `base url normalization`() {
        assertEquals("http://192.168.1.20:8880/v1/audio/speech",
            OpenAiTtsParsing.endpoint(OpenAiTtsParsing.normalizeBaseUrl("http://192.168.1.20:8880/v1/")!!, "audio/speech").toString())
        assertEquals("https://api.openai.com/v1/audio/speech",
            OpenAiTtsParsing.endpoint(OpenAiTtsParsing.normalizeBaseUrl("https://api.openai.com/v1")!!, "audio/speech").toString())
        assertEquals("http://10.0.0.2:8880/audio/speech",
            OpenAiTtsParsing.endpoint(OpenAiTtsParsing.normalizeBaseUrl("10.0.0.2:8880")!!, "audio/speech").toString())
        assertNull(OpenAiTtsParsing.normalizeBaseUrl("   "))
    }
}
