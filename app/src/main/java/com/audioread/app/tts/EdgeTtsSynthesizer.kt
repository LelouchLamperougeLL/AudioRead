package com.audioread.app.tts

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * Microsoft Edge "Read aloud" TTS (free, no key). [client] must be a client WITHOUT any auth
 * interceptors. [cacheFile] (e.g. filesDir/tts/edge_voices.json) persists the voice list.
 */
internal class EdgeTtsSynthesizer(
    private val client: OkHttpClient,
    private val cacheFile: File?,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val wssUrlFor: (connectionId: String, gec: String) -> String = EdgeTtsProtocol::wssUrl,
    private val voiceListUrlFor: (gec: String) -> String = EdgeTtsProtocol::voiceListUrl
) : TtsSynthesizer {

    override val engine: TtsEngineId = TtsEngineId.EDGE
    override val fileExtension: String = "mp3"

    private val clockSkewSeconds = AtomicLong(0)
    private val sessions = Semaphore(MAX_CONCURRENT_SESSIONS)
    private val voiceMutex = Mutex()

    @Volatile private var memVoices: List<TtsVoice>? = null
    @Volatile private var memVoicesAt: Long = 0

    override suspend fun isAvailable(): Boolean = true

    override suspend fun voices(forceRefresh: Boolean): List<TtsVoice> = voiceMutex.withLock {
        val now = nowMillis()
        if (!forceRefresh) {
            memVoices?.let { if (now - memVoicesAt < CACHE_TTL_MS) return@withLock it }
            readDiskCache(maxAgeMs = CACHE_TTL_MS)?.let { (voices, at) ->
                memVoices = voices; memVoicesAt = at
                return@withLock voices
            }
        }
        try {
            val body = fetchVoiceListJson()
            val voices = EdgeTtsProtocol.parseVoiceList(body)
            if (voices.isEmpty()) throw TtsException("Edge TTS returned an empty voice list")
            memVoices = voices; memVoicesAt = now
            writeDiskCache(body)
            voices
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Network down: fall back to any stale copy rather than failing.
            memVoices ?: readDiskCache(maxAgeMs = Long.MAX_VALUE)?.first
                ?: throw (e as? TtsException ?: TtsException("Could not load Edge voices: ${e.message}", e))
        }
    }

    override suspend fun synthesize(text: String, voice: TtsVoice, outFile: File) {
        val clean = EdgeTtsProtocol.removeIncompatibleCharacters(text).trim()
        if (clean.isEmpty()) throw TtsException("Nothing to speak")
        val audio = ByteArrayOutputStream()
        for (chunk in EdgeTtsProtocol.splitText(clean)) {
            audio.write(synthesizeChunk(chunk, voice.id))
        }
        withContext(Dispatchers.IO) { writeAtomically(outFile, audio.toByteArray()) }
    }

    private suspend fun synthesizeChunk(text: String, voiceId: String): ByteArray {
        var retried = false
        while (true) {
            try {
                return sessions.withPermit { runSession(text, voiceId) }
            } catch (e: HandshakeForbidden) {
                if (retried) throw TtsException("Edge TTS rejected the request (HTTP 403)")
                retried = true
                adjustClockSkew(e.serverDateMillis)
            }
        }
    }

    private suspend fun runSession(text: String, voiceId: String): ByteArray {
        val done = CompletableDeferred<ByteArray>()
        val audio = ByteArrayOutputStream()
        val gec = EdgeTtsProtocol.secMsGec(unixSeconds())
        val request = Request.Builder()
            .url(wssUrlFor(EdgeTtsProtocol.newId(), gec))
            .header("User-Agent", EdgeTtsProtocol.USER_AGENT)
            .header("Accept-Language", EdgeTtsProtocol.ACCEPT_LANGUAGE)
            .header("Pragma", "no-cache")
            .header("Cache-Control", "no-cache")
            .header("Origin", EdgeTtsProtocol.ORIGIN)
            .header("Cookie", "muid=${EdgeTtsProtocol.muid()};")
            .build()

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val ts = EdgeTtsProtocol.dateToString(nowMillis())
                val ssml = EdgeTtsProtocol.buildSsml(
                    EdgeTtsProtocol.voiceNameForSsml(voiceId),
                    EdgeTtsProtocol.escapeXml(text)
                )
                webSocket.send(EdgeTtsProtocol.speechConfigMessage(ts))
                webSocket.send(EdgeTtsProtocol.ssmlMessage(EdgeTtsProtocol.newId(), ts, ssml))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (EdgeTtsProtocol.textFramePath(text) == "turn.end") {
                    val bytes = synchronized(audio) { audio.toByteArray() }
                    if (bytes.isEmpty()) {
                        done.completeExceptionally(TtsException("Edge TTS returned no audio"))
                    } else {
                        done.complete(bytes)
                    }
                    webSocket.close(1000, null)
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val frame = EdgeTtsProtocol.parseBinaryFrame(bytes.toByteArray())
                if (frame == null) {
                    done.completeExceptionally(TtsException("Edge TTS sent a malformed audio frame"))
                    webSocket.cancel()
                    return
                }
                if (frame.path == "audio" && frame.body.isNotEmpty()) {
                    synchronized(audio) { audio.write(frame.body) }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                done.completeExceptionally(
                    TtsException("Edge TTS closed the connection before finishing ($code $reason)")
                )
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                done.completeExceptionally(
                    TtsException("Edge TTS closed the connection before finishing ($code $reason)")
                )
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val code = response?.code
                if (code == 403) {
                    done.completeExceptionally(HandshakeForbidden(response.headers.getDate("Date")?.time))
                } else {
                    val status = if (code != null) " (HTTP $code)" else ""
                    done.completeExceptionally(TtsException("Edge TTS connection failed$status: ${t.message}", t))
                }
                response?.close()
            }
        }

        val ws = client.newWebSocket(request, listener)
        var success = false
        try {
            val result = withTimeoutOrNull(SESSION_TIMEOUT_MS) { done.await() }
                ?: throw TtsException("Edge TTS timed out")
            success = true
            return result
        } finally {
            if (!success) ws.cancel()
        }
    }

    private suspend fun fetchVoiceListJson(): String {
        var retried = false
        while (true) {
            val request = Request.Builder()
                .url(voiceListUrlFor(EdgeTtsProtocol.secMsGec(unixSeconds())))
                .header("User-Agent", EdgeTtsProtocol.USER_AGENT)
                .header("Accept", "*/*")
                .header("Accept-Language", EdgeTtsProtocol.ACCEPT_LANGUAGE)
                .header("Sec-CH-UA", EdgeTtsProtocol.SEC_CH_UA)
                .header("Sec-CH-UA-Mobile", "?0")
                .header("Sec-Fetch-Site", "none")
                .header("Sec-Fetch-Mode", "cors")
                .header("Sec-Fetch-Dest", "empty")
                .header("Pragma", "no-cache")
                .header("Cache-Control", "no-cache")
                .build()
            val response = try {
                client.newCall(request).await()
            } catch (e: java.io.IOException) {
                throw TtsException("Could not load Edge voices: ${e.message}", e)
            }
            val outcome: String? = response.use { resp ->
                when {
                    resp.code == 403 && !retried -> {
                        adjustClockSkew(resp.headers.getDate("Date")?.time)
                        null
                    }
                    !resp.isSuccessful -> throw TtsException("Edge voice list failed (HTTP ${resp.code})")
                    else -> withContext(Dispatchers.IO) { resp.body?.string() }
                        ?: throw TtsException("Edge voice list was empty")
                }
            }
            if (outcome != null) return outcome
            retried = true
        }
    }

    private fun unixSeconds(): Long = nowMillis() / 1000 + clockSkewSeconds.get()

    /** Mirrors edge-tts DRM.handle_client_response_error: skew += server - (client + skew). */
    private fun adjustClockSkew(serverDateMillis: Long?) {
        if (serverDateMillis == null) return
        clockSkewSeconds.addAndGet(serverDateMillis / 1000 - unixSeconds())
    }

    private suspend fun readDiskCache(maxAgeMs: Long): Pair<List<TtsVoice>, Long>? {
        val file = cacheFile ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                if (!file.isFile) return@runCatching null
                val at = file.lastModified()
                if (nowMillis() - at >= maxAgeMs) return@runCatching null
                EdgeTtsProtocol.parseVoiceList(file.readText()).takeIf { it.isNotEmpty() }?.let { it to at }
            }.getOrNull()
        }
    }

    private suspend fun writeDiskCache(body: String) {
        val file = cacheFile ?: return
        withContext(Dispatchers.IO) {
            runCatching { writeAtomically(file, body.toByteArray(Charsets.UTF_8)) }
        }
    }

    private class HandshakeForbidden(val serverDateMillis: Long?) : Exception("HTTP 403")

    companion object {
        const val CACHE_TTL_MS = 7L * 24 * 60 * 60 * 1000
        const val SESSION_TIMEOUT_MS = 30_000L
        const val MAX_CONCURRENT_SESSIONS = 2
    }
}
