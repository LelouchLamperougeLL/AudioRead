package com.audioread.app.tts

import java.io.File

enum class TtsEngineId(val label: String) {
    EDGE("Edge TTS"),
    ANDROID("Device voices"),
    OPENAI("OpenAI-compatible")
}

enum class VoiceGender { FEMALE, MALE, UNKNOWN }

data class TtsVoice(
    val engine: TtsEngineId,
    /** Edge: ShortName e.g. "en-US-AriaNeural"; Android: Voice.name; OpenAI: voice name. */
    val id: String,
    /** Human name e.g. "Aria", "Andrew", "Libby". */
    val displayName: String,
    /** BCP-47 e.g. "en-US"; "" if unknown. */
    val locale: String,
    /** e.g. "English (United States)"; "Multilingual" when unknown (OpenAI-compatible). */
    val localeLabel: String,
    val gender: VoiceGender,
    /** Optional suffix e.g. "Multilingual" (Edge), "Offline"/"Online" (Android). */
    val detail: String? = null
) {
    val key: String get() = "${engine.name}:$id"
}

class TtsException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class OpenAiTtsConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val voices: String
) {
    val isConfigured: Boolean get() = baseUrl.isNotBlank()
}

interface TtsSynthesizer {
    val engine: TtsEngineId

    /** "mp3" for Edge/OpenAI, "wav" for Android. */
    val fileExtension: String

    /** Android: engine initialised; OpenAI: config.isConfigured; Edge: true. */
    suspend fun isAvailable(): Boolean

    suspend fun voices(forceRefresh: Boolean = false): List<TtsVoice>

    /**
     * Synthesize [text] with [voice] at normal rate into [outFile] (overwrite; written to a temp
     * file then renamed so a partial file never exists at outFile). Main-safe.
     * Throws [TtsException] on failure.
     */
    suspend fun synthesize(text: String, voice: TtsVoice, outFile: File)

    fun release() {}
}
