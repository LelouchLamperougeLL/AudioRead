package com.audioread.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceEqConfigTest {

    @Test
    fun clampAndNormalizeGainsEnforcesSixHalfDbBands() {
        val normalized = VoiceEqConfig.normalizeGains(listOf(-25f, 1.24f, 1.26f, 15f))
        assertEquals(VoiceEqConfig.BAND_COUNT, normalized.size)
        assertEquals(-12.0f, normalized[0], 0.001f)
        assertEquals(1.0f, normalized[1], 0.001f)
        assertEquals(1.5f, normalized[2], 0.001f)
        assertEquals(12.0f, normalized[3], 0.001f)
        assertEquals(0f, normalized[4], 0.001f)
        assertEquals(0f, normalized[5], 0.001f)
    }

    @Test
    fun parseAndSerializeRoundTripsCleanly() {
        val input = listOf(-6.0f, -1.5f, -2.5f, 1.0f, 3.5f, -1.0f)
        val raw = VoiceEqConfig.serializeBandGains(input)
        val parsed = VoiceEqConfig.parseBandGains(raw)
        assertEquals(input, parsed)
    }

    @Test
    fun parseHandlesMalformedOrBlankStringsSafely() {
        assertEquals(VoiceEqConfig.ZERO_GAINS, VoiceEqConfig.parseBandGains(""))
        assertEquals(VoiceEqConfig.ZERO_GAINS, VoiceEqConfig.parseBandGains(null))
        val partial = VoiceEqConfig.parseBandGains("3.0, bad, 99")
        assertEquals(listOf(3.0f, 12.0f, 0f, 0f, 0f, 0f), partial)
    }

    @Test
    fun voicePresetsConfigureExpectedLevelsAndBoost() {
        val night = VoiceEqPreset.NIGHT_WHISPER
        assertTrue(night.defaultLeveler)
        assertTrue(night.defaultBoostDb > 0f)
        assertEquals(VoiceEqConfig.BAND_COUNT, night.defaultGainsDb.size)

        val clarity = VoiceEqPreset.VOICE_CLARITY
        assertFalse(clarity.defaultLeveler)
        assertTrue(clarity.defaultGainsDb[0] < 0f) // Cuts low rumble
        assertTrue(clarity.defaultGainsDb[4] > 0f) // Boosts speech clarity
    }

    @Test
    fun applyPresetPreservingBoostKeepsVolumeBoostAndLevelerIntact() {
        val current = VoiceAudioConfig(
            eqEnabled = true,
            preset = VoiceEqPreset.VOICE_CLARITY,
            bandGainsDb = VoiceEqPreset.VOICE_CLARITY.defaultGainsDb,
            voiceLevelerEnabled = true,
            volumeBoostDb = 7.5f,
            skipSilenceEnabled = true,
            monoMixdownEnabled = true
        )

        val updated = VoiceEqConfig.applyPresetPreservingBoost(current, VoiceEqPreset.WARM_NARRATOR)

        assertTrue(updated.eqEnabled)
        assertEquals(VoiceEqPreset.WARM_NARRATOR, updated.preset)
        assertEquals(VoiceEqPreset.WARM_NARRATOR.defaultGainsDb, updated.bandGainsDb)
        assertEquals(7.5f, updated.volumeBoostDb, 0.001f)
        assertTrue(updated.voiceLevelerEnabled)
        assertTrue(updated.skipSilenceEnabled)
        assertTrue(updated.monoMixdownEnabled)
    }

    @Test
    fun applyPresetPreservingBoostPreservesZeroLevelerAndCustomBoostWhenSwitchingToOffOrNightWhisper() {
        val current = VoiceAudioConfig(
            eqEnabled = false,
            preset = VoiceEqPreset.OFF,
            bandGainsDb = VoiceEqConfig.ZERO_GAINS,
            voiceLevelerEnabled = false,
            volumeBoostDb = 4.0f
        )

        val nightUpdated = VoiceEqConfig.applyPresetPreservingBoost(current, VoiceEqPreset.NIGHT_WHISPER)

        assertTrue(nightUpdated.eqEnabled)
        assertEquals(VoiceEqPreset.NIGHT_WHISPER, nightUpdated.preset)
        assertEquals(VoiceEqPreset.NIGHT_WHISPER.defaultGainsDb, nightUpdated.bandGainsDb)
        assertEquals(4.0f, nightUpdated.volumeBoostDb, 0.001f)
        assertFalse(nightUpdated.voiceLevelerEnabled)

        val offUpdated = VoiceEqConfig.applyPresetPreservingBoost(nightUpdated, VoiceEqPreset.OFF)
        assertFalse(offUpdated.eqEnabled)
        assertEquals(VoiceEqPreset.OFF, offUpdated.preset)
        assertEquals(VoiceEqConfig.ZERO_GAINS, offUpdated.bandGainsDb)
        assertEquals(4.0f, offUpdated.volumeBoostDb, 0.001f)
        assertFalse(offUpdated.voiceLevelerEnabled)
    }
}
