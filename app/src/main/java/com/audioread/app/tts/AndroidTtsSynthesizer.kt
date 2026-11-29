package com.audioread.app.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Device TTS via android.speech.tts.TextToSpeech (default engine). One shared instance, created
 * lazily; every call that touches it is serialized by [mutex].
 */
internal class AndroidTtsSynthesizer(context: Context) : TtsSynthesizer {

    override val engine: TtsEngineId = TtsEngineId.ANDROID
    override val fileExtension: String = "wav"

    private val appContext = context.applicationContext
    private val mutex = Mutex()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var lastInitFailureAt: Long = 0
    @Volatile private var released = false

    override suspend fun isAvailable(): Boolean = mutex.withLock { ensureEngine() != null }

    override suspend fun voices(forceRefresh: Boolean): List<TtsVoice> = mutex.withLock {
        val t = ensureEngine() ?: return@withLock emptyList()
        val raw = withContext(Dispatchers.IO) { runCatching { t.voices }.getOrNull() }.orEmpty()
        val infos = raw.filter { v ->
            v.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
        }.map { v ->
            AndroidVoiceNaming.Info(
                name = v.name,
                localeTag = v.locale?.toLanguageTag().orEmpty(),
                online = v.isNetworkConnectionRequired
            )
        }
        AndroidVoiceNaming.toVoices(infos)
    }

    override suspend fun synthesize(text: String, voice: TtsVoice, outFile: File) {
        val input = AndroidVoiceNaming.truncateAtWordBoundary(text.trim(), maxInputLength())
        if (input.isEmpty()) throw TtsException("Nothing to speak")
        mutex.withLock {
            val t = ensureEngine() ?: throw TtsException("Device text-to-speech is not available")
            withContext(Dispatchers.IO) {
                val target: Voice = runCatching { t.voices }.getOrNull()
                    ?.firstOrNull { it.name == voice.id }
                    ?: throw TtsException("Device voice not found: ${voice.id}")
                if (t.setVoice(target) != TextToSpeech.SUCCESS) {
                    throw TtsException("Could not select device voice ${voice.id}")
                }
                t.setSpeechRate(1.0f)
                t.setPitch(1.0f)

                val tmp = tempFileFor(outFile)
                val utteranceId = "ar-" + UUID.randomUUID().toString()
                val done = CompletableDeferred<Unit>()
                pending[utteranceId] = done
                try {
                    val queued = t.synthesizeToFile(input, Bundle(), tmp, utteranceId)
                    if (queued != TextToSpeech.SUCCESS) throw TtsException("Device TTS rejected the request")
                    withTimeoutOrNull(SYNTH_TIMEOUT_MS) { done.await() }
                        ?: throw TtsException("Device TTS timed out")
                    if (!tmp.isFile || tmp.length() <= 44L) throw TtsException("Device TTS produced no audio")
                    commitTempFile(tmp, outFile)
                } catch (e: Throwable) {
                    if (!done.isCompleted) runCatching { t.stop() } // abandon the in-flight utterance
                    tmp.delete()
                    if (e is TtsException || e is kotlinx.coroutines.CancellationException) throw e
                    throw TtsException("Device TTS failed: ${e.message}", e)
                } finally {
                    pending.remove(utteranceId)
                }
            }
        }
    }

    override fun release() {
        released = true
        val t = tts
        tts = null
        pending.values.forEach { it.completeExceptionally(TtsException("Device TTS released")) }
        pending.clear()
        runCatching { t?.stop() }
        runCatching { t?.shutdown() }
    }

    private fun maxInputLength(): Int =
        runCatching { TextToSpeech.getMaxSpeechInputLength() }.getOrDefault(4000).coerceAtLeast(1)

    /** Must be called with [mutex] held. Returns null if the engine could not be initialised. */
    private suspend fun ensureEngine(): TextToSpeech? {
        if (released) return null
        tts?.let { return it }
        if (System.currentTimeMillis() - lastInitFailureAt < INIT_RETRY_BACKOFF_MS) return null
        val initDone = CompletableDeferred<Boolean>()
        val created = runCatching {
            withContext(Dispatchers.Main) {
                TextToSpeech(appContext) { status -> initDone.complete(status == TextToSpeech.SUCCESS) }
            }
        }.getOrNull()
        val ok = created != null && (withTimeoutOrNull(INIT_TIMEOUT_MS) { initDone.await() } ?: false)
        if (!ok) {
            runCatching { created?.shutdown() }
            lastInitFailureAt = System.currentTimeMillis()
            return null
        }
        created!!.setOnUtteranceProgressListener(listener)
        tts = created
        return created
    }

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) {
            utteranceId?.let { pending[it]?.complete(Unit) }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            fail(utteranceId, "Device TTS error")
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            fail(utteranceId, "Device TTS error (code $errorCode)")
        }

        override fun onStop(utteranceId: String?, interrupted: Boolean) {
            fail(utteranceId, "Device TTS stopped")
        }

        private fun fail(utteranceId: String?, message: String) {
            utteranceId?.let { pending[it]?.completeExceptionally(TtsException(message)) }
        }
    }

    private companion object {
        const val INIT_TIMEOUT_MS = 8_000L
        const val INIT_RETRY_BACKOFF_MS = 30_000L
        const val SYNTH_TIMEOUT_MS = 60_000L
    }
}

/** Pure naming helpers for device voices (unit-testable). */
internal object AndroidVoiceNaming {
    data class Info(val name: String, val localeTag: String, val online: Boolean)

    private val SUFFIXES = setOf("local", "network", "language", "embedded", "online", "offline")

    /**
     * "en-us-x-sfg-local" -> "SFG"; "en-US-language" -> "Default"; "en-us-x-iom-network" -> "IOM";
     * otherwise the name minus its locale prefix and engine suffixes, cleaned up.
     */
    fun shortName(name: String, localeTag: String): String {
        val parts = name.split('-', '_').filter { it.isNotEmpty() }
        val xIdx = parts.indexOfFirst { it.equals("x", ignoreCase = true) }
        if (xIdx >= 0 && xIdx + 1 < parts.size) {
            val code = parts.subList(xIdx + 1, parts.size)
                .filterNot { it.lowercase(Locale.ROOT) in SUFFIXES }
            if (code.isNotEmpty()) return code.joinToString(" ") { it.uppercase(Locale.ROOT) }
        }
        var rest = name
        if (localeTag.isNotEmpty()) {
            val candidates = listOf(localeTag, localeTag.replace('-', '_'))
            candidates.firstOrNull { rest.startsWith(it, ignoreCase = true) }?.let {
                rest = rest.substring(it.length).trimStart('-', '_', '#')
            }
        }
        val words = rest.split('-', '_', '#').filter { it.isNotEmpty() }
            .filterNot { it.lowercase(Locale.ROOT) in SUFFIXES }
        if (words.isEmpty()) return "Default"
        return words.joinToString(" ") { w ->
            if (w.length <= 4) w.uppercase(Locale.ROOT)
            else w.replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
    }

    /** Maps, de-duplicates (unique displayName per locale+detail) and sorts by locale then name. */
    fun toVoices(infos: List<Info>): List<TtsVoice> {
        val base = infos.distinctBy { it.name }.map { info ->
            TtsVoice(
                engine = TtsEngineId.ANDROID,
                id = info.name,
                displayName = shortName(info.name, info.localeTag),
                locale = info.localeTag,
                localeLabel = localeLabelFor(info.localeTag),
                gender = VoiceGender.UNKNOWN,
                detail = if (info.online) "Online" else "Offline"
            )
        }.sortedWith(compareBy({ it.locale.lowercase(Locale.ROOT) }, { it.displayName }, { it.detail }, { it.id }))
        val seen = HashMap<String, Int>()
        return base.map { v ->
            val k = "${v.locale}|${v.displayName}|${v.detail}"
            val n = (seen[k] ?: 0) + 1
            seen[k] = n
            if (n == 1) v else v.copy(displayName = "${v.displayName} $n")
        }
    }

    /** Truncates to at most [max] chars, preferring the last whitespace boundary. */
    fun truncateAtWordBoundary(text: String, max: Int): String {
        if (text.length <= max) return text
        val cut = text.substring(0, max)
        val ws = cut.indexOfLast { it.isWhitespace() }
        val result = if (ws > max / 2) cut.substring(0, ws) else cut
        // Don't leave a dangling high surrogate.
        return (if (result.isNotEmpty() && Character.isHighSurrogate(result.last())) result.dropLast(1) else result).trimEnd()
    }
}
