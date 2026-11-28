package com.audioread.app.data.parser

import java.nio.ByteBuffer
import java.nio.ByteOrder

fun interface ByteRangeReader {
    suspend fun readRange(offset: Long, length: Int): ByteArray
}

object Mp4ChapterParser {

    private const val MAX_BOX_STEPS = 128
    private const val MAX_CHPL_BYTES = 512 * 1024

    suspend fun parse(
        reader: ByteRangeReader,
        totalDurationMs: Long = 0L
    ): List<ParsedChapter> {
        val moovBox = findChildBox(
            reader = reader,
            startOffset = 0L,
            endOffset = Long.MAX_VALUE,
            targetType = "moov"
        ) ?: return emptyList()

        val udtaBox = findChildBox(
            reader = reader,
            startOffset = moovBox.payloadOffset,
            endOffset = moovBox.endOffset,
            targetType = "udta"
        ) ?: return emptyList()

        val chplBox = findChildBox(
            reader = reader,
            startOffset = udtaBox.payloadOffset,
            endOffset = udtaBox.endOffset,
            targetType = "chpl"
        ) ?: return emptyList()

        val payloadLen = (chplBox.endOffset - chplBox.payloadOffset).toInt()
        if (payloadLen <= 5 || payloadLen > MAX_CHPL_BYTES) return emptyList()

        val chplBytes = reader.readRange(chplBox.payloadOffset, payloadLen)
        return parseChplPayload(chplBytes, totalDurationMs)
    }

    internal fun parseChplPayload(
        bytes: ByteArray,
        totalDurationMs: Long = 0L
    ): List<ParsedChapter> {
        if (bytes.size < 6) return emptyList()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val version = buf.get(0).toInt() and 0xFF
        var pos = 4 // skip version(1) + flags(3)
        if (version >= 1) {
            if (bytes.size < 9) return emptyList()
            pos += 4 // 4-byte reserved in Nero v1
        }
        val count = buf.get(pos).toInt() and 0xFF
        pos += 1

        val entries = mutableListOf<Pair<Long, String>>()
        for (i in 0 until count) {
            if (pos + 9 > bytes.size) break
            val ticks100Ns = buf.getLong(pos)
            pos += 8
            val titleLen = buf.get(pos).toInt() and 0xFF
            pos += 1
            if (pos + titleLen > bytes.size) break
            val title = String(bytes, pos, titleLen, Charsets.UTF_8)
                .trimEnd('\u0000')
                .trim()
            pos += titleLen
            val startMs = (ticks100Ns / 10_000L).coerceAtLeast(0L)
            if (title.isNotEmpty()) {
                entries += startMs to title
            }
        }

        if (entries.isEmpty()) return emptyList()
        val sorted = entries.sortedBy { it.first }
        return sorted.mapIndexed { idx, (startMs, title) ->
            val nextStart = sorted.getOrNull(idx + 1)?.first
            val endMs = when {
                nextStart != null && nextStart >= startMs -> nextStart
                totalDurationMs > startMs -> totalDurationMs
                else -> 0L
            }
            ParsedChapter(
                index = idx,
                title = title,
                startMs = startMs,
                endMs = endMs
            )
        }
    }

    private data class BoxLocation(
        val type: String,
        val payloadOffset: Long,
        val endOffset: Long
    )

    private suspend fun findChildBox(
        reader: ByteRangeReader,
        startOffset: Long,
        endOffset: Long,
        targetType: String
    ): BoxLocation? {
        var pos = startOffset
        var steps = 0
        while (pos + 8 <= endOffset && steps < MAX_BOX_STEPS) {
            steps++
            val header = reader.readRange(pos, 16)
            if (header.size < 8) return null
            val bb = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
            val size32 = bb.getInt(0).toLong() and 0xFFFFFFFFL
            val type = String(header, 4, 4, Charsets.ISO_8859_1)

            var headerLen = 8L
            val boxSize: Long = when (size32) {
                0L -> {
                    if (endOffset == Long.MAX_VALUE) return null
                    endOffset - pos
                }
                1L -> {
                    if (header.size < 16) return null
                    headerLen = 16L
                    bb.getLong(8)
                }
                else -> size32
            }

            if (boxSize < headerLen) return null
            val boxEnd = pos + boxSize
            if (type == targetType) {
                return BoxLocation(
                    type = type,
                    payloadOffset = pos + headerLen,
                    endOffset = boxEnd
                )
            }
            pos = boxEnd
        }
        return null
    }
}
