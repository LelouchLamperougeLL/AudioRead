package com.audioread.app.tts

import java.io.ByteArrayOutputStream

/**
 * Version 2 of the Edge "Read aloud" Sec-MS-GEC token: "<16 hex CS64>-<64 hex digest>".
 *
 * The speech websocket rejects the old plain SHA-256 token ("403 Invalid Request"); the service
 * now expects a SHA-256 variant whose first block is pre-seeded with modified schedule constants,
 * plus a 64-bit checksum over the same input. This is a Kotlin port of the scheme as implemented
 * by the open-source `edge-tts` project (drm.py, `generate_sec_ms_gec_v2`). All arithmetic is
 * 32-bit unsigned held in Longs: only the low 32 bits of every product/sum are kept, so 64-bit
 * wrap-around never changes a result.
 */
internal object EdgeGecV2 {

    private const val MASK = 0xFFFFFFFFL

    // Standard SHA-256 initial hash value.
    private val SHA256_INITIAL = longArrayOf(
        0x6A09E667, 0xBB67AE85, 0x3C6EF372, 0xA54FF53A,
        0x510E527F, 0x9B05688C, 0x1F83D9AB, 0x5BE0CD19,
    )

    // Working state after the first 14 (fixed) rounds of the seeded first block.
    private val SHA256_STATE = longArrayOf(
        0xFD9FBEA2, 0x91243CE7, 0xBE499094, 0xCD2E1E0A,
        0x6C006F49, 0x04BD35AB, 0xFEB0A7E4, 0x03EFFBD2,
    )

    // Precomputed message-schedule contributions for words 16..29 of the seeded block.
    private val SHA256_SCHEDULE = longArrayOf(
        0xEB24BF9E, 0x1558691F, 0xA0C09EE2, 0x0CFA32BA, 0xA622EE8C, 0xD1DD9491, 0xC0DD25A0,
        0xF9E70AB6, 0xF0C31573, 0x7058CE4E, 0x7188E606, 0x00E5AB33, 0xD258B060, 0x72766564,
    )

    // Standard SHA-256 round constants.
    private val K = longArrayOf(
        0x428A2F98, 0x71374491, 0xB5C0FBCF, 0xE9B5DBA5, 0x3956C25B, 0x59F111F1, 0x923F82A4, 0xAB1C5ED5,
        0xD807AA98, 0x12835B01, 0x243185BE, 0x550C7DC3, 0x72BE5D74, 0x80DEB1FE, 0x9BDC06A7, 0xC19BF174,
        0xE49B69C1, 0xEFBE4786, 0x0FC19DC6, 0x240CA1CC, 0x2DE92C6F, 0x4A7484AA, 0x5CB0A9DC, 0x76F988DA,
        0x983E5152, 0xA831C66D, 0xB00327C8, 0xBF597FC7, 0xC6E00BF3, 0xD5A79147, 0x06CA6351, 0x14292967,
        0x27B70A85, 0x2E1B2138, 0x4D2C6DFC, 0x53380D13, 0x650A7354, 0x766A0ABB, 0x81C2C92E, 0x92722C85,
        0xA2BFE8A1, 0xA81A664B, 0xC24B8B70, 0xC76C51A3, 0xD192E819, 0xD6990624, 0xF40E3585, 0x106AA070,
        0x19A4C116, 0x1E376C08, 0x2748774C, 0x34B0BCB5, 0x391C0CB3, 0x4ED8AA4A, 0x5B9CCA4F, 0x682E6FF3,
        0x748F82EE, 0x78A5636F, 0x84C87814, 0x8CC70208, 0x90BEFFFA, 0xA4506CEB, 0xBEF9A3F7, 0xC67178F2,
    )

    private const val SHA256_ADJUSTMENT = 0xC9DC06A7L

    /** Round constants for the seeded block: K[14] is replaced by [SHA256_ADJUSTMENT]. */
    private val BLOCK_K = K.copyOf().also { it[14] = SHA256_ADJUSTMENT }

    private const val SIGMA0_ADJUSTMENT = 0x059C0B80L
    private const val SIGMA1_ADJUSTMENT = 0x000B92C0L

    // (coefficient, offset) pairs that open the CS64 term/offset lists.
    private val CS64_COEFFICIENTS = arrayOf(
        longArrayOf(0xE82E91B1, 0xB32700D0),
        longArrayOf(0x44DE24C6, 0x88DFF51D),
        longArrayOf(0x3BEB65BC, 0x29514038),
        longArrayOf(0xC89C5933, 0xB328CBDF),
        longArrayOf(0x8D1EC211, 0xD405B4D5),
        longArrayOf(0x314EF5D5, 0x26E55F3C),
        longArrayOf(0xE92491B1, 0x607801C6),
        longArrayOf(0xF0A5B9D5, 0x82B2C1FB),
        longArrayOf(0x06064CF3, 0xFA51A3DA),
        longArrayOf(0xDA79FA60, 0x207CC464),
        longArrayOf(0xBED20560, 0x3C3C74F3),
        longArrayOf(0x89F9C9F8, 0xD2D14B61),
        longArrayOf(0x35FA38C6, 0xBB04A2C1),
        longArrayOf(0xCB49E3C6, 0xC5626167),
    )
    private const val CS64_FACTOR = 0x82893933L
    private const val CS64_ADJUSTMENT0 = 0xF2F90B1AL
    private const val CS64_ADJUSTMENT1 = 0x0B1A0000L

    /** Token for [input] (the ASCII "<ticks><TrustedClientToken>" string). */
    fun token(input: ByteArray): String {
        val digest = sha256Digest(input)
        val (cs0, cs1) = cs64Digest(input, digest)
        val csBytes = le32Bytes(cs0) + le32Bytes(cs1)
        return hex(csBytes) + "-" + hex(digest)
    }

    // ------------------------------------------------------------------ SHA-256 variant

    private fun rotr(x: Long, n: Int): Long = ((x ushr n) or (x shl (32 - n))) and MASK

    private fun sigma0(v: Long): Long = (rotr(v, 7) xor rotr(v, 18) xor (v ushr 3)) and MASK

    private fun sigma1(v: Long): Long = (rotr(v, 17) xor rotr(v, 19) xor (v ushr 10)) and MASK

    private fun expandSchedule(w: LongArray, firstWord: Int) {
        for (i in firstWord until 64) {
            w[i] = (sigma1(w[i - 2]) + w[i - 7] + sigma0(w[i - 15]) + w[i - 16]) and MASK
        }
    }

    /** Standard SHA-256 compression rounds [firstRound, 64); returns the working registers. */
    private fun rounds(state: LongArray, w: LongArray, firstRound: Int): LongArray {
        val k = if (firstRound == 14) BLOCK_K else K
        var a = state[0]; var b = state[1]; var c = state[2]; var d = state[3]
        var e = state[4]; var f = state[5]; var g = state[6]; var h = state[7]
        for (i in firstRound until 64) {
            val s1 = rotr(e, 6) xor rotr(e, 11) xor rotr(e, 25)
            val ch = g xor (e and (f xor g))
            val t1 = (h + s1 + ch + k[i] + w[i]) and MASK
            val s0 = rotr(a, 2) xor rotr(a, 13) xor rotr(a, 22)
            val maj = (a and b) or (c and (a or b))
            val t2 = (s0 + maj) and MASK
            h = g; g = f; f = e
            e = (d + t1) and MASK
            d = c; c = b; b = a
            a = (t1 + t2) and MASK
        }
        return longArrayOf(a, b, c, d, e, f, g, h)
    }

    /** State after the seeded first block, which carries the first seven input bytes. */
    private fun seededState(first7: ByteArray): LongArray {
        val w = LongArray(64)
        w[14] = ((first7[0].toLong() and 0xFF) shl 16) or ((first7[1].toLong() and 0xFF) shl 8) or
            (first7[2].toLong() and 0xFF)
        w[15] = be32(first7, 3)
        for (index in 16..29) {
            var value = SHA256_SCHEDULE[index - 16]
            if (index - 2 >= 14) {
                value += if (index == 16) sigma1(w[index - 2]) xor SIGMA1_ADJUSTMENT else sigma1(w[index - 2])
            }
            if (index - 7 >= 14) value += w[index - 7]
            if (index - 15 >= 14) {
                value += if (index == 29) sigma0(w[index - 15]) xor SIGMA0_ADJUSTMENT else sigma0(w[index - 15])
            }
            w[index] = value and MASK
        }
        w[30] = (sigma1(w[28]) + w[23] + sigma0(w[15]) + w[14] + SHA256_ADJUSTMENT - K[14]) and MASK
        expandSchedule(w, 31)
        val working = rounds(SHA256_STATE, w, 14)
        return LongArray(8) { (SHA256_INITIAL[it] + working[it]) and MASK }
    }

    internal fun sha256Digest(data: ByteArray): ByteArray {
        require(data.size >= 7) { "Token input must contain at least seven bytes" }
        val length = 57 + data.size
        val padded = ByteArrayOutputStream().apply {
            write(data, 7, data.size - 7)
            write(0x80)
            write(ByteArray(Math.floorMod(55 - length, 64)))
            val bits = length.toLong() * 8
            for (shift in 56 downTo 0 step 8) write(((bits ushr shift) and 0xFF).toInt())
        }.toByteArray()
        var state = seededState(data.copyOfRange(0, 7))
        var offset = 0
        while (offset < padded.size) {
            val w = LongArray(64)
            for (j in 0 until 16) w[j] = be32(padded, offset + 4 * j)
            expandSchedule(w, 16)
            val working = rounds(state, w, 0)
            val prev = state
            state = LongArray(8) { (prev[it] + working[it]) and MASK }
            offset += 64
        }
        val out = ByteArray(32)
        for (i in 0 until 8) {
            out[4 * i] = (state[i] ushr 24).toByte()
            out[4 * i + 1] = (state[i] ushr 16).toByte()
            out[4 * i + 2] = (state[i] ushr 8).toByte()
            out[4 * i + 3] = state[i].toByte()
        }
        return out
    }

    // ------------------------------------------------------------------ CS64 checksum

    private fun rol16(value: Long): Long {
        val v = value and MASK
        return ((v shl 16) or (v ushr 16)) and MASK
    }

    /** Little-endian 32-bit words of [data], zero-padded to a multiple of 4 bytes and an even count. */
    private fun wordsLe4Even(data: ByteArray): List<Long> {
        val padded = data.copyOf(data.size + Math.floorMod(-data.size, 4))
        val words = ArrayList<Long>(padded.size / 4 + 1)
        var i = 0
        while (i < padded.size) {
            words += le32(padded, i)
            i += 4
        }
        if (words.size % 2 == 1) words += 0L
        return words
    }

    internal fun cs64Digest(data: ByteArray, digest: ByteArray): Pair<Long, Long> {
        val keyA = le32(digest, 0) or 1L
        val keyB = le32(digest, 4) or 1L
        val factors = longArrayOf((keyA * CS64_FACTOR) and MASK, (keyB * CS64_FACTOR) and MASK)
        val terms = ArrayList<Long>()
        val offsets = ArrayList<Long>()
        CS64_COEFFICIENTS.forEachIndexed { index, pair ->
            terms += (pair[0] * factors[index % 2]) and MASK
            offsets += pair[1]
        }
        wordsLe4Even(byteArrayOf(0) + data).forEachIndexed { index, word ->
            var term = word * (if (index % 2 == 0) keyA else keyB)
            var offset = rol16(word) * (if (index % 2 == 0) 0xEF0569FBL else 0xC31713DBL)
            if (index == 0) {
                term += CS64_ADJUSTMENT0 * factors[0]
                offset += CS64_ADJUSTMENT1
            }
            terms += term and MASK
            offsets += offset and MASK
        }
        var swapAcc = 0L
        var swapLast = 0L
        var state = 0L
        var acc = 0L
        var index = 0
        while (index < terms.size) {
            val x = terms[index]
            val y = terms[index + 1]
            var t = rol16((offsets[index] + x) and MASK)
            var q = (t * 0x76F50F34L) and MASK
            swapAcc += (rol16(q) * 0xC3EFEA97L + q) and MASK
            t = rol16((offsets[index + 1] + y) and MASK)
            q = (t * 0x1881CE3CL) and MASK
            swapLast = (rol16(q) * 0x35BD1EC9L + q) and MASK
            swapAcc = (swapAcc + swapLast) and MASK

            state = (state * keyA + x) and MASK
            state = (rol16(state) * 0xCF98B111L) and MASK
            state = (rol16(state) * 0x87085B9FL) and MASK
            state = (rol16(state) * 0x12CEB96DL) and MASK
            state = (rol16(state) * 0x257E1D83L) and MASK
            acc += state
            t = (state * keyB + y) and MASK
            t = (rol16(t) * 0xA27416F5L) and MASK
            t = (rol16(t) * 0xD38396FFL) and MASK
            state = (rol16((rol16(t) * 0x7C932B89L) and MASK) * 0xBFA49F69L) and MASK
            acc = (acc + state) and MASK
            index += 2
        }
        return Pair(swapLast xor state, swapAcc xor acc)
    }

    // ------------------------------------------------------------------ byte helpers

    private fun be32(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFF) shl 24) or ((b[off + 1].toLong() and 0xFF) shl 16) or
            ((b[off + 2].toLong() and 0xFF) shl 8) or (b[off + 3].toLong() and 0xFF)

    private fun le32(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFF) or ((b[off + 1].toLong() and 0xFF) shl 8) or
            ((b[off + 2].toLong() and 0xFF) shl 16) or ((b[off + 3].toLong() and 0xFF) shl 24)

    private fun le32Bytes(v: Long): ByteArray =
        byteArrayOf(v.toByte(), (v ushr 8).toByte(), (v ushr 16).toByte(), (v ushr 24).toByte())

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) }
}
