package com.audioread.app.ui.reader

import com.audioread.app.data.db.AudioChapterEntity
import com.audioread.app.data.db.ChapterLinkEntity
import com.audioread.app.data.db.HighlightEntity
import com.audioread.app.data.parser.EpubTocItem
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class HighlightStyle(val id: String, val label: String, val shortLabel: String) {
    SOLID(HighlightEntity.STYLE_SOLID, "Highlight", "Mark"),
    UNDERLINE(HighlightEntity.STYLE_UNDERLINE, "Underline", "Line"),
    WAVY(HighlightEntity.STYLE_WAVY, "Wavy", "Wave");

    companion object {
        fun fromId(raw: String?): HighlightStyle =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: SOLID
    }
}

enum class HighlightColor(val id: String, val label: String, val hex: String, val argb: Long) {
    YELLOW(HighlightEntity.COLOR_YELLOW, "Yellow", "#FFD54F", 0xFFFFD54FL),
    GREEN(HighlightEntity.COLOR_GREEN, "Green", "#81C784", 0xFF81C784L),
    BLUE(HighlightEntity.COLOR_BLUE, "Blue", "#64B5F6", 0xFF64B5F6L),
    PINK(HighlightEntity.COLOR_PINK, "Pink", "#F48FB1", 0xFFF48FB1L),
    PURPLE(HighlightEntity.COLOR_PURPLE, "Purple", "#B39DDB", 0xFFB39DDBL);

    companion object {
        fun fromId(raw: String?): HighlightColor =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: YELLOW
    }
}

@Serializable
data class ReaderSelectionRect(
    val leftFraction: Float = 0.25f,
    val topFraction: Float = 0.4f,
    val rightFraction: Float = 0.75f,
    val bottomFraction: Float = 0.45f
)

@Serializable
data class ReaderSelection(
    val cfi: String = "",
    val text: String = "",
    val contextSentence: String = "",
    val sectionIndex: Int = 0,
    val rect: ReaderSelectionRect = ReaderSelectionRect()
)

@Serializable
data class HighlightAnnotationJs(
    val cfi: String,
    val style: String,
    val color: String
)

fun HighlightEntity.toAnnotationJs(): HighlightAnnotationJs = HighlightAnnotationJs(
    cfi = cfi,
    style = style,
    color = color
)

/**
 * Computes (x, y) top-left offset in container pixels for a floating selection toolbar.
 * Places the toolbar cleanly above [selectionRect] when space permits, and flips below
 * when the selection sits near the top edge of the reading viewport.
 */
fun computeSelectionToolbarOffset(
    selectionRect: ReaderSelectionRect,
    containerWidthPx: Int,
    containerHeightPx: Int,
    toolbarWidthPx: Int,
    toolbarHeightPx: Int,
    marginPx: Int = 16,
    gapPx: Int = 16
): Pair<Int, Int> {
    val safeW = containerWidthPx.coerceAtLeast(1)
    val safeH = containerHeightPx.coerceAtLeast(1)
    val maxLeft = (safeW - toolbarWidthPx - marginPx).coerceAtLeast(marginPx)
    val maxTop = (safeH - toolbarHeightPx - marginPx).coerceAtLeast(marginPx)

    val centerFrac = ((selectionRect.leftFraction + selectionRect.rightFraction) * 0.5f).coerceIn(0f, 1f)
    val desiredX = (centerFrac * safeW - toolbarWidthPx * 0.5f).roundToInt()
    val clampedX = desiredX.coerceIn(marginPx, maxLeft)

    val topY = (selectionRect.topFraction.coerceIn(0f, 1f) * safeH).roundToInt()
    val bottomY = (selectionRect.bottomFraction.coerceIn(0f, 1f) * safeH).roundToInt()

    val aboveY = topY - toolbarHeightPx - gapPx
    val belowY = bottomY + gapPx
    val chosenY = when {
        aboveY >= marginPx -> aboveY
        belowY <= maxTop -> belowY
        else -> (safeH - toolbarHeightPx) / 2
    }
    return clampedX to chosenY.coerceIn(marginPx, maxTop)
}

fun formatQuoteForShare(
    quote: String,
    bookTitle: String,
    author: String?
): String {
    val cleanQuote = quote.trim()
    val cleanTitle = bookTitle.trim().ifBlank { "Book" }
    val cleanAuthor = author?.trim().orEmpty()
    val attribution = if (cleanAuthor.isNotBlank()) {
        "— $cleanTitle, $cleanAuthor"
    } else {
        "— $cleanTitle"
    }
    return "“$cleanQuote”\n$attribution"
}

fun formatHighlightsAsMarkdown(
    bookTitle: String,
    author: String?,
    highlights: List<HighlightEntity>
): String = buildString {
    append("# ").append(bookTitle.ifBlank { "Highlights" }).append('\n')
    if (!author.isNullOrBlank()) {
        append("*").append(author.trim()).append("*\n")
    }
    append('\n')

    val grouped = highlights.groupBy { it.chapterLabel?.takeIf { c -> c.isNotBlank() } ?: "Book Highlights" }
    for ((chapter, items) in grouped) {
        append("## ").append(chapter).append('\n')
        for (item in items) {
            val colorLabel = HighlightColor.fromId(item.color).label
            val quoteLines = item.text.trim().lines().joinToString("\n> ")
            append("- **[$colorLabel]**\n")
            append("  > ").append(quoteLines).append('\n')
            val note = item.note?.trim()
            if (!note.isNullOrBlank()) {
                append("  Note: ").append(note).append('\n')
            }
            append('\n')
        }
    }
}.trimEnd()

/**
 * Resolves an approximate audiobook (trackIndex, positionMs) target for an EPUB passage.
 * Uses paired chapter interpolation when chapter links exist, falling back to link start
 * or whole-book percentage interpolation.
 */
fun interpolateAudioTargetForSelection(
    currentEpubFraction: Float,
    toc: List<EpubTocItem>,
    currentHref: String,
    links: List<ChapterLinkEntity>,
    audioChapters: List<AudioChapterEntity>,
    totalAudioDurationMs: Long
): Pair<Int, Long>? {
    val frac = currentEpubFraction.coerceIn(0f, 1f)
    if (links.isNotEmpty() && toc.isNotEmpty()) {
        val activeIdx = findActiveTocIndex(toc, currentHref, frac)
        val linkByHref = links.associateBy { it.epubChapterHref }
        var matchedIdx = activeIdx
        var matchedLink = if (matchedIdx >= 0) linkByHref[toc[matchedIdx].href] else null
        if (matchedLink == null && matchedIdx >= 0) {
            for (i in matchedIdx downTo 0) {
                val candidate = linkByHref[toc[i].href]
                if (candidate != null) {
                    matchedLink = candidate
                    matchedIdx = i
                    break
                }
            }
        }
        if (matchedLink != null) {
            val startFrac = toc.getOrNull(matchedIdx)?.sectionFraction?.takeIf { it >= 0f }
            val nextFrac = toc.getOrNull(matchedIdx + 1)?.sectionFraction?.takeIf { it > (startFrac ?: 0f) } ?: 1f
            val endMs = matchedLink.audioEndMs.takeIf { it > matchedLink.audioStartMs }
                ?: audioChapters.firstOrNull {
                    it.trackIndex == matchedLink.audioTrackIndex && it.chapterIndex == matchedLink.audioChapterIndex
                }?.endMs?.takeIf { it > matchedLink.audioStartMs }

            if (startFrac != null && endMs != null && nextFrac > startFrac) {
                val withinChapter = ((frac - startFrac) / (nextFrac - startFrac)).coerceIn(0f, 1f)
                val targetMs = matchedLink.audioStartMs +
                    ((endMs - matchedLink.audioStartMs).toDouble() * withinChapter.toDouble()).roundToLong()
                return matchedLink.audioTrackIndex to targetMs.coerceIn(matchedLink.audioStartMs, endMs)
            }
            return matchedLink.audioTrackIndex to matchedLink.audioStartMs
        }
    }

    if (audioChapters.isNotEmpty()) {
        val singleTrackChapters = audioChapters.filter { it.trackIndex == audioChapters.first().trackIndex }
        if (audioChapters.size == singleTrackChapters.size && totalAudioDurationMs > 0L) {
            val targetMs = (totalAudioDurationMs.toDouble() * frac.toDouble()).roundToLong()
                .coerceIn(0L, totalAudioDurationMs)
            return singleTrackChapters.first().trackIndex to targetMs
        }
        val approxIdx = (frac * audioChapters.size).toInt().coerceIn(0, audioChapters.lastIndex)
        val ch = audioChapters[approxIdx]
        return ch.trackIndex to ch.startMs
    }

    if (totalAudioDurationMs > 0L) {
        val targetMs = (totalAudioDurationMs.toDouble() * frac.toDouble()).roundToLong()
            .coerceIn(0L, totalAudioDurationMs)
        return 0 to targetMs
    }
    return null
}
