package com.audioread.app.tts

import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidVoiceNamingTest {

    @Test
    fun `google style names become short codes`() {
        assertEquals("SFG", AndroidVoiceNaming.shortName("en-us-x-sfg-local", "en-US"))
        assertEquals("IOM", AndroidVoiceNaming.shortName("en-us-x-iom-network", "en-US"))
        assertEquals("Default", AndroidVoiceNaming.shortName("en-US-language", "en-US"))
        assertEquals("SMTf00", AndroidVoiceNaming.shortName("en-US-SMTf00", "en-US"))
    }

    @Test
    fun `voices are unique sorted and labelled`() {
        val voices = AndroidVoiceNaming.toVoices(
            listOf(
                AndroidVoiceNaming.Info("en-us-x-sfg-network", "en-US", online = true),
                AndroidVoiceNaming.Info("en-us-x-sfg-local", "en-US", online = false),
                AndroidVoiceNaming.Info("en-gb-x-rjs-local", "en-GB", online = false),
                AndroidVoiceNaming.Info("en-US-language", "en-US", online = false),
                AndroidVoiceNaming.Info("en_US-language", "en-US", online = false)
            )
        )
        assertEquals(listOf("RJS", "Default", "Default 2", "SFG", "SFG"), voices.map { it.displayName })
        assertEquals("English (United Kingdom)", voices[0].localeLabel)
        assertEquals("Offline", voices[3].detail)
        assertEquals("Online", voices[4].detail)
        assertEquals(VoiceGender.UNKNOWN, voices[0].gender)
        assertEquals(TtsEngineId.ANDROID, voices[0].engine)
    }

    @Test
    fun `truncate respects word boundary`() {
        assertEquals("short", AndroidVoiceNaming.truncateAtWordBoundary("short", 10))
        assertEquals("hello big", AndroidVoiceNaming.truncateAtWordBoundary("hello big world", 12))
        assertEquals("abcdefghij", AndroidVoiceNaming.truncateAtWordBoundary("abcdefghijklmno", 10))
    }
}
