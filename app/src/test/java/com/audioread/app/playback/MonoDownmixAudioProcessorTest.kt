package com.audioread.app.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MonoDownmixAudioProcessorTest {

    @Test
    fun stereoPcm16MixesLeftAndRightIntoIdenticalChannelsWhenEnabled() {
        val processor = MonoDownmixAudioProcessor()
        processor.enabled = true

        val format = AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT)
        val outFormat = processor.configure(format)
        assertTrue(processor.isActive)
        assertEquals(format, outFormat)
        processor.flush()

        val input = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder())
        // Frame 1: L=1000, R=3000 -> avg 2000
        input.putShort(1000.toShort())
        input.putShort(3000.toShort())
        // Frame 2: L=-400, R=200 -> avg -100
        input.putShort((-400).toShort())
        input.putShort(200.toShort())
        input.flip()

        processor.queueInput(input)
        val output = processor.getOutput().order(ByteOrder.nativeOrder())
        assertEquals(8, output.remaining())
        assertEquals(2000.toShort(), output.short)
        assertEquals(2000.toShort(), output.short)
        assertEquals((-100).toShort(), output.short)
        assertEquals((-100).toShort(), output.short)
    }

    @Test
    fun disabledProcessorPassesStereoSamplesThroughUnchanged() {
        val processor = MonoDownmixAudioProcessor()
        processor.enabled = false

        processor.configure(AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT))
        processor.flush()

        val input = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
        input.putShort(1234.toShort())
        input.putShort((-5678).toShort())
        input.flip()

        processor.queueInput(input)
        val output = processor.getOutput().order(ByteOrder.nativeOrder())
        assertEquals(1234.toShort(), output.short)
        assertEquals((-5678).toShort(), output.short)
    }

    @Test
    fun nonStereoOrUnsupportedFormatIsInactive() {
        val processor = MonoDownmixAudioProcessor()
        processor.configure(AudioFormat(44_100, 1, C.ENCODING_PCM_16BIT))
        assertFalse(processor.isActive)
    }
}
