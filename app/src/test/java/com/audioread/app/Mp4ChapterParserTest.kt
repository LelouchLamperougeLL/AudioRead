package com.audioread.app.data.parser

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Mp4ChapterParserTest {

    private fun int32(v: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v).array()

    private fun int64(v: Long): ByteArray =
        ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(v).array()

    private fun box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(int32(8 + payload.size))
        out.write(type.toByteArray(Charsets.ISO_8859_1))
        out.write(payload)
        return out.toByteArray()
    }

    private fun chplBoxV1(chapters: List<Pair<Long, String>>): ByteArray {
        val payload = ByteArrayOutputStream()
        payload.write(1) // version = 1
        payload.write(byteArrayOf(0, 0, 0)) // flags
        payload.write(int32(0)) // 4 reserved bytes
        payload.write(chapters.size and 0xFF)
        for ((startMs, title) in chapters) {
            payload.write(int64(startMs * 10_000L))
            val titleBytes = title.toByteArray(Charsets.UTF_8)
            payload.write(titleBytes.size and 0xFF)
            payload.write(titleBytes)
        }
        return box("chpl", payload.toByteArray())
    }

    @Test
    fun `parses Nero v1 chpl chapters inside moov udta via byte ranges`() = runTest {
        val ftyp = box("ftyp", "M4B \u0000\u0000\u0000\u0000M4B mp42".toByteArray(Charsets.ISO_8859_1))
        val chpl = chplBoxV1(
            listOf(
                0L to "Opening Credits",
                7_002L to "Epigraph",
                15_234L to "Foreword"
            )
        )
        val mvhd = box("mvhd", ByteArray(32))
        val udta = box("udta", chpl)
        val moovPayload = ByteArrayOutputStream().apply {
            write(mvhd)
            write(udta)
        }.toByteArray()
        val moov = box("moov", moovPayload)
        val mdat = box("mdat", ByteArray(256))

        val fileBytes = ByteArrayOutputStream().apply {
            write(ftyp)
            write(moov)
            write(mdat)
        }.toByteArray()

        val reader = ByteRangeReader { offset, length ->
            val start = offset.toInt().coerceIn(0, fileBytes.size)
            val end = (start + length).coerceIn(start, fileBytes.size)
            fileBytes.copyOfRange(start, end)
        }

        val parsed = Mp4ChapterParser.parse(reader, totalDurationMs = 60_000L)
        assertEquals(3, parsed.size)
        assertEquals("Opening Credits", parsed[0].title)
        assertEquals(0L, parsed[0].startMs)
        assertEquals(7_002L, parsed[0].endMs)

        assertEquals("Epigraph", parsed[1].title)
        assertEquals(7_002L, parsed[1].startMs)
        assertEquals(15_234L, parsed[1].endMs)

        assertEquals("Foreword", parsed[2].title)
        assertEquals(15_234L, parsed[2].startMs)
        assertEquals(60_000L, parsed[2].endMs)
    }

    @Test
    fun `parses Nero v0 chpl after 64-bit largesize box`() = runTest {
        // Synthetic 64-bit ftyp/free box header (size == 1, followed by 64-bit size)
        val freePayload = ByteArray(16)
        val largeFree = ByteArrayOutputStream().apply {
            write(int32(1))
            write("free".toByteArray(Charsets.ISO_8859_1))
            write(int64(16L + freePayload.size))
            write(freePayload)
        }.toByteArray()

        val chplPayload = ByteArrayOutputStream().apply {
            write(0) // version 0
            write(byteArrayOf(0, 0, 0)) // flags
            write(1) // 1 chapter
            write(int64(12_345L * 10_000L))
            val t = "Chapter One".toByteArray(Charsets.UTF_8)
            write(t.size)
            write(t)
        }.toByteArray()
        val moov = box("moov", box("udta", box("chpl", chplPayload)))

        val fileBytes = largeFree + moov
        val reader = ByteRangeReader { offset, length ->
            val start = offset.toInt().coerceIn(0, fileBytes.size)
            val end = (start + length).coerceIn(start, fileBytes.size)
            fileBytes.copyOfRange(start, end)
        }

        val parsed = Mp4ChapterParser.parse(reader)
        assertEquals(1, parsed.size)
        assertEquals("Chapter One", parsed[0].title)
        assertEquals(12_345L, parsed[0].startMs)
    }
}
