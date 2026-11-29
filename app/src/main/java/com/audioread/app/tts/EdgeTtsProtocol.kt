package com.audioread.app.tts

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Pure protocol helpers for the Microsoft Edge "Read aloud" endpoint, mirroring the python
 * `edge-tts` project. No Android framework dependencies, so everything here is unit-testable.
 */
internal object EdgeTtsProtocol {
    const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
    const val BASE_URL = "speech.platform.bing.com/consumer/speech/synthesize/readaloud"

    /** Bump this single constant when Microsoft starts rejecting the version. */
    const val CHROMIUM_FULL_VERSION = "143.0.3650.75"
    val CHROMIUM_MAJOR_VERSION: String = CHROMIUM_FULL_VERSION.substringBefore('.')
    /** "2-" = the v2 token format produced by [secMsGec] (see [EdgeGecV2]). */
    val SEC_MS_GEC_VERSION: String = "2-$CHROMIUM_FULL_VERSION"

    /** Seconds between 1601-01-01 (Windows file time epoch) and 1970-01-01. */
    const val WIN_EPOCH_SECONDS = 11_644_473_600L

    val USER_AGENT: String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/$CHROMIUM_MAJOR_VERSION.0.0.0 Safari/537.36 Edg/$CHROMIUM_MAJOR_VERSION.0.0.0"
    const val ORIGIN = "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold"
    const val ACCEPT_LANGUAGE = "en-US,en;q=0.9"
    val SEC_CH_UA: String =
        "\" Not;A Brand\";v=\"99\", \"Microsoft Edge\";v=\"$CHROMIUM_MAJOR_VERSION\", " +
            "\"Chromium\";v=\"$CHROMIUM_MAJOR_VERSION\""
    const val OUTPUT_FORMAT = "audio-24khz-48kbitrate-mono-mp3"

    /** Max UTF-8 bytes of escaped text per SSML request (edge-tts uses 4096). */
    const val MAX_SSML_TEXT_BYTES = 4096

    private val random = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * Sec-MS-GEC token (v2 format, "<16 hex>-<64 hex>") for the given unix time in seconds
     * (already including any clock skew). The time is rounded down to a 5-minute window.
     */
    fun secMsGec(unixSeconds: Long): String = EdgeGecV2.token(gecInput(unixSeconds))

    /** "<windows file time ticks, rounded to 300 s><TrustedClientToken>" as ASCII bytes. */
    fun gecInput(unixSeconds: Long): ByteArray {
        var ticks = unixSeconds + WIN_EPOCH_SECONDS
        ticks -= ticks % 300
        ticks *= 10_000_000L // 100-nanosecond intervals
        return (ticks.toString() + TRUSTED_CLIENT_TOKEN).toByteArray(Charsets.US_ASCII)
    }

    fun wssUrl(connectionId: String, gec: String): String =
        "wss://$BASE_URL/edge/v1?TrustedClientToken=$TRUSTED_CLIENT_TOKEN" +
            "&ConnectionId=$connectionId&Sec-MS-GEC=$gec&Sec-MS-GEC-Version=$SEC_MS_GEC_VERSION"

    fun voiceListUrl(gec: String): String =
        "https://$BASE_URL/voices/list?trustedclienttoken=$TRUSTED_CLIENT_TOKEN" +
            "&Sec-MS-GEC=$gec&Sec-MS-GEC-Version=$SEC_MS_GEC_VERSION"

    fun newId(): String = UUID.randomUUID().toString().replace("-", "")

    /** 32 random uppercase hex chars for the muid cookie. */
    fun muid(): String {
        val bytes = ByteArray(16).also { random.nextBytes(it) }
        return bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) }
    }

    /** JavaScript-style date string used in X-Timestamp headers. */
    fun dateToString(epochMillis: Long): String {
        val fmt = SimpleDateFormat(
            "EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US
        )
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(epochMillis))
    }

    fun speechConfigMessage(timestamp: String): String =
        "X-Timestamp:$timestamp\r\n" +
            "Content-Type:application/json; charset=utf-8\r\n" +
            "Path:speech.config\r\n\r\n" +
            "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{" +
            "\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"}," +
            "\"outputFormat\":\"$OUTPUT_FORMAT\"}}}}\r\n"

    fun ssmlMessage(requestId: String, timestamp: String, ssml: String): String =
        "X-RequestId:$requestId\r\n" +
            "Content-Type:application/ssml+xml\r\n" +
            "X-Timestamp:${timestamp}Z\r\n" +
            "Path:ssml\r\n\r\n" +
            ssml

    /** [escapedText] must already be XML-escaped (see [escapeXml]). */
    fun buildSsml(voiceName: String, escapedText: String): String =
        "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='en-US'>" +
            "<voice name='${escapeXml(voiceName)}'>" +
            "<prosody pitch='+0Hz' rate='+0%' volume='+0%'>" +
            escapedText +
            "</prosody></voice></speak>"

    /**
     * Converts a ShortName ("en-US-AriaNeural") into the long voice name edge-tts sends
     * ("Microsoft Server Speech Text to Speech Voice (en-US, AriaNeural)"). Anything that does
     * not look like a ShortName is passed through unchanged.
     */
    fun voiceNameForSsml(shortName: String): String {
        val m = SHORT_NAME_REGEX.matchEntire(shortName) ?: return shortName
        val lang = m.groupValues[1]
        var region = m.groupValues[2]
        var name = m.groupValues[3]
        val dash = name.indexOf('-')
        if (dash >= 0) {
            region = region + "-" + name.substring(0, dash)
            name = name.substring(dash + 1)
        }
        return "Microsoft Server Speech Text to Speech Voice ($lang-$region, $name)"
    }

    private val SHORT_NAME_REGEX = Regex("^([a-z]{2,})-([A-Z]{2,})-(.+Neural)$")

    fun escapeXml(text: String): String {
        val sb = StringBuilder(text.length + 16)
        for (c in text) {
            when (c) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    /** Replaces code points that are invalid in XML 1.0 (control chars, lone surrogates, U+FFFE/F) with spaces. */
    fun removeIncompatibleCharacters(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (Character.isHighSurrogate(c) && i + 1 < text.length && Character.isLowSurrogate(text[i + 1])) {
                sb.append(c).append(text[i + 1])
                i += 2
                continue
            }
            val ok = when {
                c == '\t' || c == '\n' || c == '\r' -> true
                c < ' ' -> false
                Character.isSurrogate(c) -> false
                c == '￾' || c == '￿' -> false
                else -> true
            }
            sb.append(if (ok) c else ' ')
            i++
        }
        return sb.toString()
    }

    /**
     * Splits raw [text] into chunks whose XML-escaped UTF-8 size is <= [maxBytes], preferring
     * whitespace boundaries. Normal sentences return a single chunk.
     */
    fun splitText(text: String, maxBytes: Int = MAX_SSML_TEXT_BYTES): List<String> {
        fun size(s: String) = escapeXml(s).toByteArray(Charsets.UTF_8).size
        if (size(text) <= maxBytes) return listOf(text)
        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        for (word in text.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (size(candidate) <= maxBytes) {
                current.setLength(0); current.append(candidate)
                continue
            }
            if (current.isNotEmpty()) {
                chunks += current.toString(); current.setLength(0)
            }
            if (size(word) <= maxBytes) {
                current.append(word)
            } else {
                // Hard split an oversized token on code point boundaries.
                var piece = StringBuilder()
                var idx = 0
                while (idx < word.length) {
                    val cp = word.codePointAt(idx)
                    val chars = String(Character.toChars(cp))
                    if (piece.isNotEmpty() && size(piece.toString() + chars) > maxBytes) {
                        chunks += piece.toString(); piece = StringBuilder()
                    }
                    piece.append(chars)
                    idx += Character.charCount(cp)
                }
                current.append(piece)
            }
        }
        if (current.isNotEmpty()) chunks += current.toString()
        return chunks
    }

    class Frame(val headers: Map<String, String>, val body: ByteArray) {
        val path: String? get() = headers["Path"]
    }

    /**
     * Binary frame: 2-byte big-endian header length N, N bytes of header text, then the payload.
     * Returns null when the frame is malformed.
     */
    fun parseBinaryFrame(data: ByteArray): Frame? {
        if (data.size < 2) return null
        val headerLength = ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)
        if (headerLength > data.size - 2) return null
        val headerText = String(data, 2, headerLength, Charsets.UTF_8)
        val body = data.copyOfRange(2 + headerLength, data.size)
        return Frame(parseHeaders(headerText), body)
    }

    fun parseHeaders(headerText: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (line in headerText.split("\r\n")) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            map[line.substring(0, colon).trim()] = line.substring(colon + 1).trim()
        }
        return map
    }

    /** Path header of a text frame (headers are everything before the first blank line). */
    fun textFramePath(message: String): String? {
        val end = message.indexOf("\r\n\r\n")
        val headerText = if (end >= 0) message.substring(0, end) else message
        return parseHeaders(headerText)["Path"]
    }

    /** "en-US-AndrewMultilingualNeural" -> ("Andrew", "Multilingual"); "en-GB-LibbyNeural" -> ("Libby", null). */
    fun displayNameAndDetail(shortName: String, locale: String): Pair<String, String?> {
        var name = when {
            locale.isNotEmpty() && shortName.startsWith("$locale-", ignoreCase = true) ->
                shortName.substring(locale.length + 1)
            else -> shortName.substringAfterLast('-')
        }
        var detail: String? = null
        when {
            name.endsWith("MultilingualNeural") -> {
                name = name.removeSuffix("MultilingualNeural"); detail = "Multilingual"
            }
            name.endsWith("Neural") -> name = name.removeSuffix("Neural")
        }
        if (name.isBlank()) name = shortName
        return name to detail
    }

    fun parseGender(value: String?): VoiceGender = when (value?.trim()?.lowercase(Locale.ROOT)) {
        "female" -> VoiceGender.FEMALE
        "male" -> VoiceGender.MALE
        else -> VoiceGender.UNKNOWN
    }

    /** Parses the voices/list JSON array into sorted [TtsVoice]s. Throws on invalid JSON. */
    fun parseVoiceList(body: String): List<TtsVoice> {
        val root = json.parseToJsonElement(body)
        val array = root as? JsonArray ?: throw IllegalArgumentException("Voice list is not a JSON array")
        val voices = array.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val shortName = obj.string("ShortName") ?: return@mapNotNull null
            val locale = obj.string("Locale") ?: shortName.split('-').take(2).joinToString("-")
            val (displayName, detail) = displayNameAndDetail(shortName, locale)
            TtsVoice(
                engine = TtsEngineId.EDGE,
                id = shortName,
                displayName = displayName,
                locale = locale,
                localeLabel = localeLabelFor(locale),
                gender = parseGender(obj.string("Gender")),
                detail = detail
            )
        }
        return voices
            .distinctBy { it.id }
            .sortedWith(compareBy<TtsVoice>({ it.locale.lowercase(Locale.ROOT) }, { it.displayName.lowercase(Locale.ROOT) }))
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
}
