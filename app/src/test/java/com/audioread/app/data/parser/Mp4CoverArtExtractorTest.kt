package com.audioread.app.data.parser

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Mp4CoverArtExtractorTest {

    @Test
    fun `extract finds PNG cover under moov udta meta ilst covr data`() = runBlocking {
        val fakePng = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
        )
        val dataPayload = ByteArray(8) + fakePng
        val covrBox = buildBox("covr", buildBox("data", dataPayload))
        val ilstBox = buildBox("ilst", covrBox)
        val metaBox = buildBox("meta", ByteArray(4) + ilstBox)
        val udtaBox = buildBox("udta", metaBox)
        val moovBox = buildBox("moov", buildBox("mvhd", ByteArray(24)) + udtaBox)
        val mp4 = buildBox("ftyp", ByteArray(16)) + moovBox

        val extracted = Mp4CoverArtExtractor.extract(inMemoryReader(mp4))

        assertNotNull(extracted)
        assertArrayEquals(fakePng, extracted)
    }

    @Test
    fun `extract falls back to moov meta ilst covr data without udta`() = runBlocking {
        val fakeJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01,
            0x01, 0x00, 0xFF.toByte(), 0xD9.toByte()
        )
        val dataPayload = ByteArray(8) + fakeJpeg
        val ilstBox = buildBox("ilst", buildBox("covr", buildBox("data", dataPayload)))
        val metaBox = buildBox("meta", ByteArray(4) + ilstBox)
        val moovBox = buildBox("moov", metaBox)

        val extracted = Mp4CoverArtExtractor.extract(inMemoryReader(moovBox))

        assertNotNull(extracted)
        assertArrayEquals(fakeJpeg, extracted)
    }

    @Test
    fun `extract accepts 12-byte WebP header boundary inside covr data`() = runBlocking {
        val minimalWebp = "RIFF\u0004\u0000\u0000\u0000WEBP".encodeToByteArray()
        val dataPayload = ByteArray(8) + minimalWebp
        val ilstBox = buildBox("ilst", buildBox("covr", buildBox("data", dataPayload)))
        val metaBox = buildBox("meta", ByteArray(4) + ilstBox)
        val moovBox = buildBox("moov", metaBox)

        val extracted = Mp4CoverArtExtractor.extract(inMemoryReader(moovBox))

        assertNotNull(extracted)
        assertArrayEquals(minimalWebp, extracted)
    }

    @Test
    fun `extract returns null when cover image signature is invalid`() = runBlocking {
        val garbage = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05, 0x06)
        val dataPayload = ByteArray(8) + garbage
        val ilstBox = buildBox("ilst", buildBox("covr", buildBox("data", dataPayload)))
        val metaBox = buildBox("meta", ByteArray(4) + ilstBox)
        val moovBox = buildBox("moov", buildBox("udta", metaBox))

        val extracted = Mp4CoverArtExtractor.extract(inMemoryReader(moovBox))

        assertNull(extracted)
    }

    @Test
    fun `CoverArtUtils upgrades googleusercontent and drive sz URLs while keeping local paths untouched`() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc123=s1200",
            CoverArtUtils.upgradeDriveThumbnailUrl("https://lh3.googleusercontent.com/abc123=s220", 1200)
        )
        assertEquals(
            "https://drive.google.com/thumbnail?id=123&sz=w800",
            CoverArtUtils.upgradeDriveThumbnailUrl("https://drive.google.com/thumbnail?id=123&sz=w220", 800)
        )
        assertEquals(
            "content://com.android.externalstorage.documents/tree/primary%3ABooks/cover.jpg",
            CoverArtUtils.upgradeDriveThumbnailUrl(
                "content://com.android.externalstorage.documents/tree/primary%3ABooks/cover.jpg",
                1200
            )
        )
        assertNull(CoverArtUtils.upgradeDriveThumbnailUrl("  "))
    }

    @Test
    fun `CoverArtUtils looksLikeValidImage validates JPEG PNG WebP headers`() {
        assertTrue(CoverArtUtils.looksLikeValidImage(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)))
        assertTrue(CoverArtUtils.looksLikeValidImage(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)))
        assertTrue(CoverArtUtils.looksLikeValidImage("RIFF1234WEBP".encodeToByteArray()))
        assertFalse(CoverArtUtils.looksLikeValidImage(byteArrayOf(1, 2, 3)))
        assertFalse(CoverArtUtils.looksLikeValidImage(null))
    }

    private fun inMemoryReader(bytes: ByteArray): ByteRangeReader = ByteRangeReader { offset, length ->
        if (offset < 0 || offset >= bytes.size || length <= 0) {
            ByteArray(0)
        } else {
            val from = offset.toInt()
            val to = minOf(bytes.size, from + length)
            bytes.copyOfRange(from, to)
        }
    }

    private fun buildBox(type: String, payload: ByteArray): ByteArray {
        val totalSize = 8 + payload.size
        val out = ByteArrayOutputStream(totalSize)
        val header = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
        header.putInt(totalSize)
        header.put(type.toByteArray(Charsets.US_ASCII), 0, 4)
        out.write(header.array())
        out.write(payload)
        return out.toByteArray()
    }
}
