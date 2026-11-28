package com.audioread.app.playback

import kotlin.math.roundToInt

enum class VoiceEqPreset(
    val id: String,
    val label: String,
    val subtitle: String,
    val defaultGainsDb: List<Float>,
    val defaultLeveler: Boolean,
    val defaultBoostDb: Float
) {
    OFF(
        id = "off",
        label = "Off",
        subtitle = "Unmodified audio stream",
        defaultGainsDb = listOf(0f, 0f, 0f, 0f, 0f, 0f),
        defaultLeveler = false,
        defaultBoostDb = 0f
    ),
    VOICE_CLARITY(
        id = "voice_clarity",
        label = "Voice Clarity",
        subtitle = "Crisp consonants & reduced rumble",
        defaultGainsDb = listOf(-6.0f, -1.5f, -2.5f, 1.0f, 3.5f, -1.0f),
        defaultLeveler = false,
        defaultBoostDb = 0f
    ),
    WARM_NARRATOR(
        id = "warm_narrator",
        label = "Warm Narrator",
        subtitle = "Rich chest resonance with soft highs",
        defaultGainsDb = listOf(-4.0f, 1.5f, -1.5f, 1.0f, 1.5f, -3.5f),
        defaultLeveler = false,
        defaultBoostDb = 0f
    ),
    COMMUTE_NOISY(
        id = "commute",
        label = "Commute",
        subtitle = "Vocal presence + leveler for noise",
        defaultGainsDb = listOf(-8.0f, -3.0f, -2.5f, 2.0f, 4.5f, 0.5f),
        defaultLeveler = true,
        defaultBoostDb = 3.5f
    ),
    NIGHT_WHISPER(
        id = "night_whisper",
        label = "Night Whisper",
        subtitle = "Lifts whispers & tames peaks at bedtime",
        defaultGainsDb = listOf(-5.0f, -1.0f, -1.5f, 1.5f, 2.5f, -4.0f),
        defaultLeveler = true,
        defaultBoostDb = 1.5f
    ),
    DE_MUDDY(
        id = "de_muddy",
        label = "De-Muddy",
        subtitle = "Clears boxiness in booming tracks",
        defaultGainsDb = listOf(-7.0f, -3.5f, -4.0f, 1.5f, 4.0f, 1.0f),
        defaultLeveler = false,
        defaultBoostDb = 1.0f
    ),
    CUSTOM(
        id = "custom",
        label = "Custom",
        subtitle = "Your custom 6-band voice curve",
        defaultGainsDb = listOf(0f, 0f, 0f, 0f, 0f, 0f),
        defaultLeveler = false,
        defaultBoostDb = 0f
    );

    companion object {
        fun fromId(id: String?): VoiceEqPreset = entries.firstOrNull { it.id == id } ?: OFF
    }
}

data class VoiceEqBandSpec(
    val index: Int,
    val centerFreqHz: Int,
    val cutoffFreqHz: Float,
    val shortFreqLabel: String,
    val roleLabel: String
)

data class VoiceAudioConfig(
    val eqEnabled: Boolean = false,
    val preset: VoiceEqPreset = VoiceEqPreset.OFF,
    val bandGainsDb: List<Float> = VoiceEqConfig.ZERO_GAINS,
    val voiceLevelerEnabled: Boolean = false,
    val volumeBoostDb: Float = 0f,
    val skipSilenceEnabled: Boolean = false,
    val monoMixdownEnabled: Boolean = false
)

object VoiceEqConfig {
    const val BAND_COUNT = 6
    const val MIN_GAIN_DB = -12f
    const val MAX_GAIN_DB = 12f
    const val MAX_BOOST_DB = 15f

    val ZERO_GAINS: List<Float> = listOf(0f, 0f, 0f, 0f, 0f, 0f)

    val bands: List<VoiceEqBandSpec> = listOf(
        VoiceEqBandSpec(0, 60, 100f, "60Hz", "Rumble"),
        VoiceEqBandSpec(1, 160, 260f, "160Hz", "Warmth"),
        VoiceEqBandSpec(2, 400, 750f, "400Hz", "De-Mud"),
        VoiceEqBandSpec(3, 1200, 2000f, "1.2k", "Body"),
        VoiceEqBandSpec(4, 3200, 5000f, "3.2k", "Clarity"),
        VoiceEqBandSpec(5, 7500, 16000f, "7.5k", "Air")
    )

    fun clampGainDb(db: Float): Float {
        if (!db.isFinite()) return 0f
        val snapped = (db * 2f).roundToInt() / 2f
        return snapped.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
    }

    fun clampBoostDb(db: Float): Float {
        if (!db.isFinite()) return 0f
        val snapped = (db * 2f).roundToInt() / 2f
        return snapped.coerceIn(0f, MAX_BOOST_DB)
    }

    fun normalizeGains(gains: List<Float>): List<Float> {
        return List(BAND_COUNT) { idx ->
            clampGainDb(gains.getOrElse(idx) { 0f })
        }
    }

    fun parseBandGains(raw: String?): List<Float> {
        if (raw.isNullOrBlank()) return ZERO_GAINS
        val parsed = raw.split(",").mapNotNull { it.trim().toFloatOrNull() }
        return normalizeGains(parsed)
    }

    fun serializeBandGains(gains: List<Float>): String {
        return normalizeGains(gains).joinToString(",")
    }

    /**
     * Switches EQ preset without resetting the listener's independent volume boost or leveler settings.
     */
    fun applyPresetPreservingBoost(current: VoiceAudioConfig, preset: VoiceEqPreset): VoiceAudioConfig {
        return when (preset) {
            VoiceEqPreset.OFF -> current.copy(
                eqEnabled = false,
                preset = VoiceEqPreset.OFF,
                bandGainsDb = ZERO_GAINS
            )
            VoiceEqPreset.CUSTOM -> current.copy(
                eqEnabled = true,
                preset = VoiceEqPreset.CUSTOM
            )
            else -> current.copy(
                eqEnabled = true,
                preset = preset,
                bandGainsDb = preset.defaultGainsDb
            )
        }
    }
}
