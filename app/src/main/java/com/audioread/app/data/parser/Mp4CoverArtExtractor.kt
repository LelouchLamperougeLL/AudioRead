package com.audioread.app.data.parser

import java.nio.ByteBuffer
import java.nio.ByteOrder

object CoverArtUtils {
    /**
     * Upgrades Google Drive / lh3 thumbnail URLs from small default crops (=s220) to crisp high-res sizes.
     * Local URIs and non-Google URLs are returned unchanged.
     */
    fun upgradeDriveThumbnailUrl(url: String?, sizePx: Int = 1200): String? {
        if (url.isNullOrBlank()) return null
        val trimmed = url.trim()
        if (!trimmed.startsWith("http", ignoreCase = true)) return trimmed
        if (trimmed.contains("googleusercontent.com", ignoreCase = true) ||
            trimmed.contains("ggpht.com", ignoreCase = true)
        ) {
            val replacedSuffix = Regex("""=([swh]\d+[^/?#\s]*)$""").replace(trimmed, "=s$sizePx")
            if (replacedSuffix != trimmed) return replacedSuffix
        }
        if (trimmed.contains("sz=", ignoreCase = true)) {
            return Regex("""([?&]sz=)[wh]\d+[^&]*""").replace(trimmed, "$1w$sizePx")
        }
        return trimmed
    }

    fun looksLikeValidImage(bytes: ByteArray?): Boolean {
        if (bytes == null || bytes.size < 12) return false
        val isJpeg = bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        if (isJpeg) return true

        val isPng = bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()
        if (isPng) return true

        val isWebP = bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        return isWebP
    }
}

/**
 * Extracts embedded high-resolution cover artwork (`moov/udta/meta/ilst/covr/data` or
 * `moov/meta/ilst/covr/data`) from M4B/M4A/MP4 containers using minimal byte-range reads.
 */
object Mp4CoverArtExtractor {

    private const val MAX_BOX_STEPS = 128
    private const val MAX_COVR_BYTES = 8 * 1024 * 1024

    suspend fun extract(reader: ByteRangeReader): ByteArray? {
        val moovBox = findChildBox(reader, 0L, Long.MAX_VALUE, "moov") ?: return null

        val udtaBox = findChildBox(reader, moovBox.payloadOffset, moovBox.endOffset, "udta")
        val metaBox = if (udtaBox != null) {
            findChildBox(reader, udtaBox.payloadOffset, udtaBox.endOffset, "meta")
        } else {
            null
        } ?: findChildBox(reader, moovBox.payloadOffset, moovBox.endOffset, "meta")
            ?: return null

        // ISO BMFF `meta` is a FullBox with 4 bytes (version + flags) before child atoms
        val metaChildrenStart = metaBox.payloadOffset + 4L
        if (metaChildrenStart >= metaBox.endOffset) return null

        val ilstBox = findChildBox(reader, metaChildrenStart, metaBox.endOffset, "ilst") ?: return null
        val covrBox = findChildBox(reader, ilstBox.payloadOffset, ilstBox.endOffset, "covr") ?: return null
        val dataBox = findChildBox(reader, covrBox.payloadOffset, covrBox.endOffset, "data") ?: return null

        // `data` atom has an 8-byte header (type indicator + locale) before raw image bytes
        val imageStart = dataBox.payloadOffset + 8L
        val imageLen = (dataBox.endOffset - imageStart).toInt()
        if (imageLen < 12 || imageLen > MAX_COVR_BYTES) return null

        val bytes = reader.readRange(imageStart, imageLen)
        return bytes.takeIf { CoverArtUtils.looksLikeValidImage(it) }
    }

    private data class BoxLocation(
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
                    payloadOffset = pos + headerLen,
                    endOffset = boxEnd
                )
            }
            pos = boxEnd
        }
        return null
    }
}
