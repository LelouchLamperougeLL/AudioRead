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
}
