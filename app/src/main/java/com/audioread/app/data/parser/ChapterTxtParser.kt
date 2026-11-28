package com.audioread.app.data.parser

data class ParsedChapter(
    val index: Int,
    val title: String,
    val startMs: Long,
    val endMs: Long
)

object ChapterTxtParser {

    private val hmsRegex = Regex("""^(\d{1,3}):(\d{2}):(\d{2})(?:\.(\d{1,3}))?\s+(.+)$""")
    private val msRegex = Regex("""^(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?\s+(.+)$""")

    fun parse(content: String, totalDurationMs: Long = 0L): List<ParsedChapter> {
        val cleaned = content.removePrefix("\uFEFF")
        val rawEntries = mutableListOf<Pair<Long, String>>()

        cleaned.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach

            val hms = hmsRegex.matchEntire(line)
            if (hms != null) {
                val hours = hms.groupValues[1].toLongOrNull() ?: return@forEach
                val minutes = hms.groupValues[2].toLongOrNull() ?: return@forEach
                val seconds = hms.groupValues[3].toLongOrNull() ?: return@forEach
                val millisStr = hms.groupValues[4]
                val millis = parseFractionMillis(millisStr)
                val title = hms.groupValues[5].trim()
                if (title.isNotEmpty()) {
                    val startMs = ((hours * 3600L) + (minutes * 60L) + seconds) * 1000L + millis
                    rawEntries += startMs to title
                }
                return@forEach
            }

            val ms = msRegex.matchEntire(line)
            if (ms != null) {
                val minutes = ms.groupValues[1].toLongOrNull() ?: return@forEach
                val seconds = ms.groupValues[2].toLongOrNull() ?: return@forEach
                val millis = parseFractionMillis(ms.groupValues[3])
                val title = ms.groupValues[4].trim()
                if (title.isNotEmpty()) {
                    val startMs = ((minutes * 60L) + seconds) * 1000L + millis
                    rawEntries += startMs to title
                }
            }
        }

        if (rawEntries.isEmpty()) return emptyList()

        val sorted = rawEntries.sortedBy { it.first }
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

    private fun parseFractionMillis(raw: String): Long {
        if (raw.isEmpty()) return 0L
        return raw.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
    }
}
