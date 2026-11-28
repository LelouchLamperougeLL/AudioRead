package com.audioread.app.playback

import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.abs
import kotlin.math.roundToInt

class VoiceAudioEffectsEngine {

    private var boundSessionId: Int = 0
    private var latestConfig: VoiceAudioConfig = VoiceAudioConfig()

    private var dynamicsProcessing: DynamicsProcessing? = null
    private var fallbackEqualizer: Equalizer? = null
    private var fallbackLoudness: LoudnessEnhancer? = null

    fun attachToSession(audioSessionId: Int) {
        if (audioSessionId <= 0) return
        if (boundSessionId == audioSessionId && (dynamicsProcessing != null || fallbackEqualizer != null || fallbackLoudness != null)) {
            applyConfig(latestConfig)
            return
        }
        release()
        boundSessionId = audioSessionId
        createEffectsForSession(audioSessionId)
        applyConfig(latestConfig)
    }

    fun applyConfig(config: VoiceAudioConfig) {
        latestConfig = config
        if (boundSessionId <= 0) return

        val dp = dynamicsProcessing
        if (dp != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            applyDynamicsProcessing(dp, config)
            return
        }

        applyFallbackEffects(config)
    }

    private fun createEffectsForSession(sessionId: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val dp = runCatching { buildDynamicsProcessing(sessionId) }.getOrNull()
            if (dp != null) {
                dynamicsProcessing = dp
                return
            }
        }
        fallbackEqualizer = runCatching {
            Equalizer(0, sessionId)
        }.getOrNull()
        fallbackLoudness = runCatching {
            LoudnessEnhancer(sessionId)
        }.getOrNull()
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun buildDynamicsProcessing(sessionId: Int): DynamicsProcessing {
        val preEq = DynamicsProcessing.Eq(true, true, VoiceEqConfig.BAND_COUNT).apply {
            VoiceEqConfig.bands.forEachIndexed { idx, spec ->
                setBand(idx, DynamicsProcessing.EqBand(true, spec.cutoffFreqHz, 0f))
            }
        }
        val mbc = DynamicsProcessing.Mbc(true, false, 3).apply {
            setBand(
                0,
                DynamicsProcessing.MbcBand(true, 250f, 12f, 120f, 2.5f, -24f, 6f, -72f, 1.0f, 0f, 1.0f)
            )
            setBand(
                1,
                DynamicsProcessing.MbcBand(true, 4000f, 6f, 140f, 3.0f, -24f, 8f, -68f, 1.2f, 0f, 3.0f)
            )
            setBand(
                2,
                DynamicsProcessing.MbcBand(true, 20000f, 5f, 100f, 2.5f, -26f, 6f, -72f, 1.0f, 0f, 1.0f)
            )
        }
        val limiter = DynamicsProcessing.Limiter(
            /* inUse = */ true,
            /* enabled = */ true,
            /* linkGroup = */ 0,
            /* attackTime = */ 1.5f,
            /* releaseTime = */ 60f,
            /* ratio = */ 10.0f,
            /* threshold = */ -1.0f,
            /* postGain = */ 0f
        )
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            /* channelCount = */ 2,
            /* preEqInUse = */ true,
            /* preEqBandCount = */ VoiceEqConfig.BAND_COUNT,
            /* mbcInUse = */ true,
            /* mbcBandCount = */ 3,
            /* postEqInUse = */ false,
            /* postEqBandCount = */ 0,
            /* limiterInUse = */ true
        )
            .setPreEqAllChannelsTo(preEq)
            .setMbcAllChannelsTo(mbc)
            .setLimiterAllChannelsTo(limiter)
            .build()

        return DynamicsProcessing(0, sessionId, config)
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun applyDynamicsProcessing(dp: DynamicsProcessing, config: VoiceAudioConfig) {
        val shouldActivate = config.eqEnabled || config.voiceLevelerEnabled || config.volumeBoostDb > 0.1f
        runCatching {
            dp.enabled = shouldActivate
            val gains = VoiceEqConfig.normalizeGains(config.bandGainsDb)
            val preEq = DynamicsProcessing.Eq(true, config.eqEnabled, VoiceEqConfig.BAND_COUNT).apply {
                VoiceEqConfig.bands.forEachIndexed { idx, spec ->
                    val bandGain = if (config.eqEnabled) gains[idx] else 0f
                    setBand(idx, DynamicsProcessing.EqBand(true, spec.cutoffFreqHz, bandGain))
                }
            }
            dp.setPreEqAllChannelsTo(preEq)

            val nightMode = config.preset == VoiceEqPreset.NIGHT_WHISPER
            val mbc = DynamicsProcessing.Mbc(true, config.voiceLevelerEnabled, 3).apply {
                setBand(
                    0,
                    DynamicsProcessing.MbcBand(
                        true, 250f, 12f, 120f,
                        if (nightMode) 3.0f else 2.5f,
                        -24f, 6f, -72f, 1.0f, 0f, 1.0f
                    )
                )
                setBand(
                    1,
                    DynamicsProcessing.MbcBand(
                        true, 4000f, 6f, 140f,
                        if (nightMode) 4.0f else 3.0f,
                        if (nightMode) -28f else -24f,
                        8f, -68f, 1.2f, 0f,
                        if (nightMode) 4.0f else 3.0f
                    )
                )
                setBand(
                    2,
                    DynamicsProcessing.MbcBand(
                        true, 20000f, 5f, 100f,
                        if (nightMode) 3.0f else 2.5f,
                        -26f, 6f, -72f, 1.0f, 0f, 1.0f
                    )
                )
            }
            dp.setMbcAllChannelsTo(mbc)
            dp.setInputGainAllChannelsTo(VoiceEqConfig.clampBoostDb(config.volumeBoostDb))
        }
    }

    private fun applyFallbackEffects(config: VoiceAudioConfig) {
        val eq = fallbackEqualizer
        if (eq != null) {
            runCatching {
                eq.enabled = config.eqEnabled
                if (config.eqEnabled) {
                    val bandCount = eq.numberOfBands.toInt()
                    val levelRange = eq.bandLevelRange
                    val minMb = levelRange.getOrElse(0) { -1500 }.toFloat()
                    val maxMb = levelRange.getOrElse(1) { 1500 }.toFloat()
                    val gains = VoiceEqConfig.normalizeGains(config.bandGainsDb)
                    for (hwBand in 0 until bandCount) {
                        val centerHz = eq.getCenterFreq(hwBand.toShort()) / 1000
                        val nearestVoiceIdx = VoiceEqConfig.bands.indices.minByOrNull { idx ->
                            abs(VoiceEqConfig.bands[idx].centerFreqHz - centerHz)
                        } ?: 0
                        val gainMb = (gains[nearestVoiceIdx] * 100f)
                            .coerceIn(minMb, maxMb)
                            .roundToInt()
                            .toShort()
                        eq.setBandLevel(hwBand.toShort(), gainMb)
                    }
                }
            }
        }

        val loudness = fallbackLoudness
        if (loudness != null) {
            runCatching {
                val levelerGainMb = if (config.voiceLevelerEnabled) 250 else 0
                val boostMb = (VoiceEqConfig.clampBoostDb(config.volumeBoostDb) * 100f).roundToInt() + levelerGainMb
                loudness.setTargetGain(boostMb)
                loudness.enabled = boostMb > 0
            }
        }
    }

    fun release() {
        runCatching { dynamicsProcessing?.release() }
        dynamicsProcessing = null
        runCatching { fallbackEqualizer?.release() }
        fallbackEqualizer = null
        runCatching { fallbackLoudness?.release() }
        fallbackLoudness = null
        boundSessionId = 0
    }
}
