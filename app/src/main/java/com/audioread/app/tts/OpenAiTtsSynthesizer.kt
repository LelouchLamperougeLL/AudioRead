package com.audioread.app.tts

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * Any server implementing POST {baseUrl}/audio/speech (OpenAI, self-hosted Kokoro-FastAPI, ...).
 * [config] is read on every call so settings changes apply immediately.
 */
internal class OpenAiTtsSynthesizer(
    private val client: OkHttpClient,
    private val config: suspend () -> OpenAiTtsConfig
) : TtsSynthesizer {

    override val engine: TtsEngineId = TtsEngineId.OPENAI
    override val fileExtension: String = "mp3"

    private val voiceMutex = Mutex()
    @Volatile private var cachedKey: String? = null
    @Volatile private var cachedVoices: List<TtsVoice>? = null

    override suspend fun isAvailable(): Boolean = config().isConfigured

    override suspend fun voices(forceRefresh: Boolean): List<TtsVoice> {
        val cfg = config()
        if (!cfg.isConfigured) return emptyList()
        if (cfg.voices.isNotBlank()) return OpenAiTtsParsing.voicesFromIds(OpenAiTtsParsing.splitVoiceList(cfg.voices))
        val cacheKey = "${cfg.baseUrl}|${cfg.apiKey.hashCode()}"
        return voiceMutex.withLock {
            if (!forceRefresh && cacheKey == cachedKey) cachedVoices?.let { return@withLock it }
            val ids = fetchServerVoiceIds(cfg)
            val voices = OpenAiTtsParsing.voicesFromIds(ids ?: OpenAiTtsParsing.OPENAI_DEFAULT_VOICES)
            // Only cache a real server answer; retry the server next time after a fallback.
            if (ids != null) {
                cachedKey = cacheKey; cachedVoices = voices
            }
            voices
        }
    }

    private suspend fun fetchServerVoiceIds(cfg: OpenAiTtsConfig): List<String>? {
        val base = OpenAiTtsParsing.normalizeBaseUrl(cfg.baseUrl) ?: return null
        val url = OpenAiTtsParsing.endpoint(base, "audio/voices")
        val request = Request.Builder().url(url).get().applyAuth(cfg).build()
        return try {
            client.newCall(request).await().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = withContext(Dispatchers.IO) { resp.body?.string() } ?: return@use null
                OpenAiTtsParsing.parseVoiceIds(body)?.takeIf { it.isNotEmpty() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun synthesize(text: String, voice: TtsVoice, outFile: File) {
        val cfg = config()
        if (!cfg.isConfigured) throw TtsException("OpenAI-compatible TTS is not configured")
        val base = OpenAiTtsParsing.normalizeBaseUrl(cfg.baseUrl)
            ?: throw TtsException("Invalid OpenAI-compatible base URL: ${cfg.baseUrl}")
        val input = text.trim()
        if (input.isEmpty()) throw TtsException("Nothing to speak")
        val body = OpenAiTtsParsing.speechRequestJson(cfg.model, input, voice.id)
        val request = Request.Builder()
            .url(OpenAiTtsParsing.endpoint(base, "audio/speech"))
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "audio/mpeg")
            .applyAuth(cfg)
            .build()
        val response = try {
            client.newCall(request).await()
        } catch (e: IOException) {
            throw TtsException("OpenAI-compatible TTS request failed: ${e.message}", e)
        }
        response.use { resp ->
            withContext(Dispatchers.IO) {
                if (!resp.isSuccessful) {
                    val err = runCatching { resp.body?.string().orEmpty() }.getOrDefault("").take(200)
                    throw TtsException("OpenAI-compatible TTS failed (HTTP ${resp.code}): $err")
                }
                val source = resp.body ?: throw TtsException("OpenAI-compatible TTS returned no audio")
                val tmp = tempFileFor(outFile)
                try {
                    val written = tmp.outputStream().use { out -> source.byteStream().copyTo(out) }
                    if (written <= 0L) throw TtsException("OpenAI-compatible TTS returned no audio")
                } catch (e: IOException) {
                    tmp.delete()
                    throw TtsException("OpenAI-compatible TTS download failed: ${e.message}", e)
                } catch (e: Throwable) {
                    tmp.delete()
                    throw e
                }
                commitTempFile(tmp, outFile)
            }
        }
    }

    private fun Request.Builder.applyAuth(cfg: OpenAiTtsConfig): Request.Builder = apply {
        if (cfg.apiKey.isNotBlank()) header("Authorization", "Bearer ${cfg.apiKey.trim()}")
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

/** Pure parsing helpers for the OpenAI-compatible engine (unit-testable). */
internal object OpenAiTtsParsing {
    val OPENAI_DEFAULT_VOICES = listOf(
        "alloy", "ash", "ballad", "coral", "echo", "fable", "nova", "onyx", "sage", "shimmer", "verse"
    )
    const val MULTILINGUAL = "Multilingual"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val KOKORO_ID = Regex("^([a-z])([fm])_([A-Za-z0-9_]+)$")

    /** Kokoro language prefix -> BCP-47 locale. */
    private val KOKORO_LOCALES = mapOf(
        'a' to "en-US", 'b' to "en-GB", 'e' to "es-ES", 'f' to "fr-FR", 'h' to "hi-IN",
        'i' to "it-IT", 'j' to "ja-JP", 'p' to "pt-BR", 'z' to "zh-CN"
    )

    /** Trims trailing "/"; adds "http://" when the scheme is missing. Never appends "/v1". */
    fun normalizeBaseUrl(raw: String): HttpUrl? {
        var s = raw.trim().trimEnd('/')
        if (s.isEmpty()) return null
        if (!s.contains("://")) s = "http://$s"
        return s.toHttpUrlOrNull()
    }

    fun endpoint(base: HttpUrl, path: String): HttpUrl {
        val b = base.newBuilder()
        // Drop a trailing empty segment so "/v1/" + "audio/speech" doesn't become "/v1//audio/speech".
        val segs = base.pathSegments
        if (segs.isNotEmpty() && segs.last().isEmpty()) b.removePathSegment(segs.size - 1)
        path.split('/').forEach { b.addPathSegment(it) }
        return b.build()
    }

    fun speechRequestJson(model: String, input: String, voice: String): String =
        buildJsonObject {
            put("model", model.trim().ifBlank { "tts-1" })
            put("input", input)
            put("voice", voice)
            put("response_format", "mp3")
        }.toString()

    fun splitVoiceList(raw: String): List<String> =
        raw.split(',', '\n', '\r').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /**
     * Accepts {"voices":[...]}, {"data":[...]}, or a bare array; items may be strings or objects
     * with "id" / "voice_id" / "name". Returns null when the body is not a recognised shape.
     */
    fun parseVoiceIds(body: String): List<String>? {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return null
        val array: JsonArray = when (root) {
            is JsonArray -> root
            is JsonObject -> (root["voices"] as? JsonArray) ?: (root["data"] as? JsonArray) ?: return null
            else -> return null
        }
        return array.mapNotNull { itemId(it) }.distinct()
    }

    private fun itemId(el: JsonElement): String? = when (el) {
        is JsonPrimitive -> el.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
        is JsonObject -> listOf("id", "voice_id", "name").firstNotNullOfOrNull { key ->
            (el[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
        }
        else -> null
    }

    fun voicesFromIds(ids: List<String>): List<TtsVoice> = ids.distinct().map { voiceFor(it) }

    fun voiceFor(id: String): TtsVoice {
        val m = KOKORO_ID.matchEntire(id)
        if (m != null) {
            val locale = KOKORO_LOCALES[m.groupValues[1][0]] ?: ""
            val gender = if (m.groupValues[2] == "f") VoiceGender.FEMALE else VoiceGender.MALE
            val name = m.groupValues[3].split('_').filter { it.isNotEmpty() }
                .joinToString(" ") { capitalize(it) }
            return TtsVoice(
                engine = TtsEngineId.OPENAI,
                id = id,
                displayName = name.ifBlank { id },
                locale = locale,
                localeLabel = if (locale.isEmpty()) MULTILINGUAL else localeLabelFor(locale),
                gender = gender
            )
        }
        return TtsVoice(
            engine = TtsEngineId.OPENAI,
            id = id,
            displayName = capitalize(id),
            locale = "",
            localeLabel = MULTILINGUAL,
            gender = VoiceGender.UNKNOWN
        )
    }

    private fun capitalize(s: String): String =
        s.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
}
