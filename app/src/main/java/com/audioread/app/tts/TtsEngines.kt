package com.audioread.app.tts

import android.content.Context
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Entry point for the TTS engine layer. Owns a dedicated OkHttpClient with NO interceptors:
 * the app's shared client injects a Google OAuth token, which must never reach Microsoft or a
 * third-party TTS server.
 */
class TtsEngines(context: Context, openAiConfig: suspend () -> OpenAiTtsConfig) {

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    val edge: TtsSynthesizer = EdgeTtsSynthesizer(
        client = httpClient,
        cacheFile = File(File(context.applicationContext.filesDir, "tts"), "edge_voices.json")
    )
    val android: TtsSynthesizer = AndroidTtsSynthesizer(context)
    val openAi: TtsSynthesizer = OpenAiTtsSynthesizer(httpClient, openAiConfig)

    /** Order: EDGE, ANDROID, OPENAI. */
    val all: List<TtsSynthesizer> = listOf(edge, android, openAi)

    fun forEngine(id: TtsEngineId): TtsSynthesizer = when (id) {
        TtsEngineId.EDGE -> edge
        TtsEngineId.ANDROID -> android
        TtsEngineId.OPENAI -> openAi
    }

    fun release() {
        all.forEach { runCatching { it.release() } }
        httpClient.dispatcher.cancelAll()
    }
}
