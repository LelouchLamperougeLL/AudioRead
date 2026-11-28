package com.audioread.app.playback

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

object AudioWaveformBus {
    const val BAR_COUNT = 28

    private val _levels = MutableStateFlow(FloatArray(BAR_COUNT))
    val levels: StateFlow<FloatArray> = _levels.asStateFlow()

    internal fun publish(bars: FloatArray) {
        _levels.value = bars.copyOf()
    }

    fun resetToIdle() {
        _levels.value = FloatArray(BAR_COUNT)
    }
}

/**
 * Pass-through PCM analyzer that computes smoothed speech-envelope levels across
 * [AudioWaveformBus.BAR_COUNT] bars for real-time audio visualizations without altering playback.
 */
@OptIn(UnstableApi::class)
class AudioWaveformProcessor : BaseAudioProcessor() {

    private var lastEmitMs = 0L
    private val smoothed = FloatArray(AudioWaveformBus.BAR_COUNT)
    private val rawWindows = FloatArray(AudioWaveformBus.BAR_COUNT)

    @Throws(UnhandledAudioFormatException::class)
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding == AudioFormat.NOT_SET.encoding) {
            return AudioFormat.NOT_SET
        }
        return if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT && inputAudioFormat.channelCount in 1..2) {
            inputAudioFormat
        } else {
            AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val ro = inputBuffer.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)
        val outBuffer = replaceOutputBuffer(remaining)
        outBuffer.put(inputBuffer)
        outBuffer.flip()

        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || remaining < 4) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastEmitMs < 40L) return
        lastEmitMs = now

        val sampleBytes = ro.remaining()
        val totalShorts = sampleBytes / 2
        val bars = AudioWaveformBus.BAR_COUNT
        val stepShorts = (totalShorts / bars).coerceAtLeast(1)

        var globalPeak = 0f
        for (i in 0 until bars) {
            val idx = i * stepShorts
            if (idx >= totalShorts) {
                rawWindows[i] = 0f
                continue
            }
            val end = min(totalShorts, idx + stepShorts)
            var sumSq = 0.0
            var count = 0
            var s = idx
            val stride = ((end - idx) / 8).coerceAtLeast(1)
            while (s < end) {
                val sample = ro.getShort(ro.position() + s * 2) / 32768f
                sumSq += (sample * sample).toDouble()
                count++
                s += stride
            }
            val rms = if (count > 0) sqrt(sumSq / count).toFloat() else 0f
            val lifted = sqrt((rms * 4.2f).coerceIn(0f, 1f))
            rawWindows[i] = lifted
            if (lifted > globalPeak) globalPeak = lifted
        }

        // Blend sub-windows with gentle temporal smoothing & center-weighted vocal contour
        val half = (bars - 1) / 2f
        for (i in 0 until bars) {
            val centerBias = 1f - 0.35f * (abs(i - half) / half)
            val neighbor = rawWindows[(i + 1).coerceAtMost(bars - 1)] * 0.2f +
                rawWindows[(i - 1).coerceAtLeast(0)] * 0.2f
            val target = (rawWindows[i] * 0.6f + neighbor).coerceAtLeast(globalPeak * 0.22f) * centerBias
            smoothed[i] = (smoothed[i] * 0.42f + target.coerceIn(0f, 1f) * 0.58f)
        }
        AudioWaveformBus.publish(smoothed)
    }

    override fun onFlush() {
        smoothed.fill(0f)
    }

    override fun onReset() {
        smoothed.fill(0f)
        AudioWaveformBus.resetToIdle()
    }
}
