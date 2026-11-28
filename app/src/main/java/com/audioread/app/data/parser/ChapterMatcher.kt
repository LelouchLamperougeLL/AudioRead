package com.audioread.app.data.parser

import com.audioread.app.data.db.AudioChapterEntity
import com.audioread.app.data.db.ChapterLinkEntity
import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min

@Serializable
data class EpubTocItem(
    val label: String,
    val href: String,
    val depth: Int = 0,
    val parentContext: String = "",
    val sectionFraction: Float = -1f
)

object ChapterMatcher {

    private val skippedAudioTitles = setOf(
        "opening credits",
        "end credits",
        "credits",
        "outro",
        "audible intro",
        "intro"
    )

    private val partPrefixRegex = Regex("""^(part|book|volume|vol\.?|act|arc)\s+([ivxlcdm]+|\d+|[a-z]+)\b""", RegexOption.IGNORE_CASE)
    private val chapterPrefixRegex = Regex("""^(?:chapter|ch\.?)\s+([ivxlcdm]+|\d+|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty)\b(?:[:.\-\s]+(.*))?$""", RegexOption.IGNORE_CASE)
    private val leadingNumberRegex = Regex("""^(\d{1,4})\b(?:[:.\-\s]+(.*))?$""")

    private val romanValues = mapOf(
        'i' to 1, 'v' to 5, 'x' to 10, 'l' to 50, 'c' to 100, 'd' to 500, 'm' to 1000
    )

    private val wordNumbers = mapOf(
        "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4,
        "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
        "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13,
        "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17,
        "eighteen" to 18, "nineteen" to 19, "twenty" to 20
    )

    fun matchChapters(
        bookId: String,
        audioKey: String,
        audioChapters: List<AudioChapterEntity>,
        epubToc: List<EpubTocItem>,
        existingManualLinks: List<ChapterLinkEntity> = emptyList()
    ): List<ChapterLinkEntity> {
        if (audioChapters.isEmpty() || epubToc.isEmpty()) {
            return existingManualLinks
        }

        val manualByHref = existingManualLinks
            .filter { it.isManualOverride }
            .associateBy { it.epubChapterHref }

        val preparedToc = epubToc.mapIndexed { idx, item ->
            val effectiveContext = item.parentContext.ifBlank { "" }
            PreparedItem(
                index = idx,
                rawTitle = item.label,
                contextKey = normalizePartKey(effectiveContext),
                normalizedFull = normalizeTitle(
                    if (effectiveContext.isNotBlank() && !item.label.contains(effectiveContext, ignoreCase = true)) {
                        "$effectiveContext ${item.label}"
                    } else {
                        item.label
                    }
                ),
                normalizedOwn = normalizeTitle(item.label),
                chapterNumber = extractChapterNumber(item.label),
                tokens = tokenize(item.label)
            )
        }

        val preparedAudio = mutableListOf<PreparedAudio>()
        var currentAudioPartContext = ""
        audioChapters.forEachIndexed { idx, ch ->
            val trimmed = ch.title.trim()
            val partMatch = partPrefixRegex.find(trimmed)
            if (partMatch != null && !trimmed.contains("chapter", ignoreCase = true)) {
                currentAudioPartContext = normalizePartKey(partMatch.value)
            }
            val normOwn = normalizeTitle(trimmed)
            preparedAudio += PreparedAudio(
                entity = ch,
                index = idx,
                isSkippable = normOwn in skippedAudioTitles,
                contextKey = currentAudioPartContext,
                normalizedFull = normalizeTitle(
                    if (currentAudioPartContext.isNotBlank() && !normOwn.startsWith(currentAudioPartContext)) {
                        "$currentAudioPartContext $trimmed"
                    } else {
                        trimmed
                    }
                ),
                normalizedOwn = normOwn,
                chapterNumber = extractChapterNumber(trimmed),
                tokens = tokenize(trimmed)
            )
        }

        val results = mutableListOf<ChapterLinkEntity>()
        val usedHrefs = manualByHref.keys.toMutableSet()
        var tocCursor = 0

        for (audio in preparedAudio) {
            if (audio.isSkippable) continue
            if (tocCursor >= preparedToc.size) break

            val lookaheadEnd = min(preparedToc.size, tocCursor + 12)
            var bestTocIdx = -1
            var bestScore = 0

            for (ti in tocCursor until lookaheadEnd) {
                val toc = preparedToc[ti]
                if (toc.rawTitle.isBlank()) continue
                val href = epubToc[ti].href
                if (href in usedHrefs) continue

                val score = scoreMatch(audio, toc, distance = ti - tocCursor)
                if (score > bestScore) {
                    bestScore = score
                    bestTocIdx = ti
                }
            }

            // Threshold >= 55 prevents false pairings on unrelated front-matter
            if (bestTocIdx >= 0 && bestScore >= 55) {
                val tocItem = epubToc[bestTocIdx]
                usedHrefs += tocItem.href
                tocCursor = bestTocIdx + 1
                results += ChapterLinkEntity(
                    bookId = bookId,
                    audioKey = audioKey,
                    epubChapterHref = tocItem.href,
                    epubChapterTitle = tocItem.label,
                    audioChapterIndex = audio.entity.chapterIndex,
                    audioChapterTitle = audio.entity.title,
                    audioTrackIndex = audio.entity.trackIndex,
                    audioStartMs = audio.entity.startMs,
                    audioEndMs = audio.entity.endMs,
                    isManualOverride = false
                )
            }
        }

        // Preserve manual links and merge deterministically
        val merged = (results + manualByHref.values).sortedBy { it.audioChapterIndex }
        return merged
    }

    private fun scoreMatch(audio: PreparedAudio, toc: PreparedItem, distance: Int): Int {
        // Context check when both clearly specify a Part/Book/Act
        val contextMismatch = audio.contextKey.isNotBlank() &&
            toc.contextKey.isNotBlank() &&
            audio.contextKey != toc.contextKey
        if (contextMismatch) return 0

        val contextBonus = if (audio.contextKey.isNotBlank() && audio.contextKey == toc.contextKey) 15 else 0
        val distancePenalty = distance * 2

        if (audio.normalizedFull == toc.normalizedFull && audio.normalizedFull.isNotBlank()) {
            return 100 + contextBonus - distancePenalty
        }
        if (audio.normalizedOwn == toc.normalizedOwn && audio.normalizedOwn.isNotBlank()) {
            val base = if (audio.contextKey.isBlank() && toc.contextKey.isBlank()) 95 else 85
            return base + contextBonus - distancePenalty
        }

        if (audio.chapterNumber != null && toc.chapterNumber != null && audio.chapterNumber == toc.chapterNumber) {
            return 80 + contextBonus - distancePenalty
        }

        val overlapScore = tokenOverlapScore(audio.tokens, toc.tokens)
        if (overlapScore >= 55) {
            return overlapScore + contextBonus - distancePenalty
        }
        return 0
    }

    private fun tokenOverlapScore(a: Set<String>, b: Set<String>): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        val intersection = a.intersect(b).size
        if (intersection == 0) return 0
        val union = a.union(b).size
        return (intersection * 100) / max(1, union)
    }

    fun normalizePartKey(raw: String): String {
        val m = partPrefixRegex.find(raw.trim()) ?: return ""
        val kind = m.groupValues[1].lowercase().removeSuffix(".")
        val numToken = m.groupValues[2].lowercase()
        val parsed = parseNumberToken(numToken)?.toString() ?: numToken
        val normalizedKind = when (kind) {
            "vol" -> "volume"
            else -> kind
        }
        return "$normalizedKind $parsed"
    }

    fun extractChapterNumber(title: String): Int? {
        val trimmed = title.trim()
        val chMatch = chapterPrefixRegex.find(trimmed)
        if (chMatch != null) {
            return parseNumberToken(chMatch.groupValues[1])
        }
        val numMatch = leadingNumberRegex.find(trimmed)
        if (numMatch != null) {
            return numMatch.groupValues[1].toIntOrNull()
        }
        return null
    }

    fun parseNumberToken(token: String): Int? {
        val lower = token.trim().lowercase()
        lower.toIntOrNull()?.let { return it }
        wordNumbers[lower]?.let { return it }
        return parseRomanNumeral(lower)
    }

    private fun parseRomanNumeral(s: String): Int? {
        if (s.isEmpty() || s.any { it !in romanValues }) return null
        var total = 0
        var prev = 0
        for (i in s.length - 1 downTo 0) {
            val value = romanValues[s[i]] ?: return null
            if (value < prev) total -= value else total += value
            prev = value
        }
        return total.takeIf { it in 1..3999 }
    }

    fun normalizeTitle(raw: String): String {
        var s = raw.lowercase()
            .replace('꞉', ':')
            .replace('\u2019', '\'')
            .replace('\u2014', ' ')
            .replace('\u2013', ' ')
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        // Normalize "chapter iv" -> "chapter 4"
        s = chapterPrefixRegex.replace(s) { m ->
            val num = parseNumberToken(m.groupValues[1])?.toString() ?: m.groupValues[1]
            val rest = m.groupValues[2].trim()
            if (rest.isEmpty()) "chapter $num" else "chapter $num $rest"
        }
        s = partPrefixRegex.replace(s) { m ->
            val kind = m.groupValues[1].lowercase().removeSuffix(".")
            val num = parseNumberToken(m.groupValues[2])?.toString() ?: m.groupValues[2]
            "$kind $num"
        }
        return s.trim()
    }

    private fun tokenize(raw: String): Set<String> {
        val stopWords = setOf("the", "a", "an", "and", "of", "in", "to", "for")
        return normalizeTitle(raw)
            .split(' ')
            .filter { it.isNotBlank() && it !in stopWords }
            .toSet()
    }

    private data class PreparedItem(
        val index: Int,
        val rawTitle: String,
        val contextKey: String,
        val normalizedFull: String,
        val normalizedOwn: String,
        val chapterNumber: Int?,
        val tokens: Set<String>
    )

    private data class PreparedAudio(
        val entity: AudioChapterEntity,
        val index: Int,
        val isSkippable: Boolean,
        val contextKey: String,
        val normalizedFull: String,
        val normalizedOwn: String,
        val chapterNumber: Int?,
        val tokens: Set<String>
    )
}
