package com.audioread.app.ui.library

import com.audioread.app.data.db.BookEntity
import com.audioread.app.data.prefs.LibraryGroupBy
import com.audioread.app.data.prefs.LibrarySortBy
import kotlin.math.roundToLong

enum class BookReadingStatus(val label: String) {
    IN_PROGRESS("In Progress"),
    UNSTARTED("Not Started"),
    COMPLETED("Finished")
}

data class LibrarySection(
    val key: String,
    val title: String,
    val books: List<BookEntity>
)

data class MultiFileTrackInfo(
    val trackIndex: Int,
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L
)

data class MultiFileAudioSummary(
    val tracks: List<MultiFileTrackInfo>
) {
    val totalKnownDurationMs: Long?
        get() = if (tracks.isNotEmpty() && tracks.all { it.durationMs > 0L }) {
            tracks.sumOf { it.durationMs }
        } else {
            null
        }
}

data class MultiFileProgressResult(
    val fraction: Float,
    val completedMs: Long?,
    val totalMs: Long?
)

fun computeMultiFileBookProgress(
    trackIndex: Int,
    positionMs: Long,
    currentTrackDurationMs: Long,
    summary: MultiFileAudioSummary
): MultiFileProgressResult {
    val ordered = summary.tracks.sortedBy { it.trackIndex }
    if (ordered.isEmpty()) {
        val dur = currentTrackDurationMs.coerceAtLeast(0L)
        val pos = if (dur > 0L) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        val frac = if (dur > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
        return MultiFileProgressResult(
            fraction = frac,
            completedMs = if (dur > 0L) pos else null,
            totalMs = if (dur > 0L) dur else null
        )
    }

    val activeListIdx = ordered.indexOfFirst { it.trackIndex == trackIndex }
        .takeIf { it >= 0 } ?: trackIndex.coerceIn(0, ordered.lastIndex)

    val effectiveDurations = ordered.mapIndexed { idx, track ->
        if (idx == activeListIdx) maxOf(track.durationMs, currentTrackDurationMs) else track.durationMs
    }
    val curDur = effectiveDurations[activeListIdx].coerceAtLeast(0L)
    val clampedPos = if (curDur > 0L) positionMs.coerceIn(0L, curDur) else positionMs.coerceAtLeast(0L)
    val currentTrackFrac = if (curDur > 0L) (clampedPos.toFloat() / curDur.toFloat()).coerceIn(0f, 1f) else 0f

    if (effectiveDurations.all { it > 0L }) {
        val totalMs = effectiveDurations.sum()
        val beforeMs = effectiveDurations.take(activeListIdx).sum()
        val completedMs = (beforeMs + clampedPos).coerceIn(0L, totalMs)
        val frac = if (totalMs > 0L) (completedMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) else 0f
        return MultiFileProgressResult(fraction = frac, completedMs = completedMs, totalMs = totalMs)
    }

    if (ordered.all { it.sizeBytes > 0L }) {
        val totalBytes = ordered.sumOf { it.sizeBytes }
        val bytesBefore = ordered.take(activeListIdx).sumOf { it.sizeBytes }.toDouble()
        val curBytes = ordered[activeListIdx].sizeBytes.toDouble()
        val completedBytes = bytesBefore + curBytes * currentTrackFrac.toDouble()
        val frac = if (totalBytes > 0L) (completedBytes / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
        return MultiFileProgressResult(fraction = frac, completedMs = null, totalMs = null)
    }

    val frac = ((activeListIdx.toFloat() + currentTrackFrac) / ordered.size.toFloat()).coerceIn(0f, 1f)
    return MultiFileProgressResult(fraction = frac, completedMs = null, totalMs = null)
}

fun resolveMultiFileSeekTarget(
    targetFraction: Float,
    summary: MultiFileAudioSummary
): Pair<Int, Long>? {
    val ordered = summary.tracks.sortedBy { it.trackIndex }
    if (ordered.isEmpty()) return null
    val clamped = targetFraction.coerceIn(0f, 1f)

    if (ordered.all { it.durationMs > 0L }) {
        val totalMs = ordered.sumOf { it.durationMs }
        var remaining = (clamped.toDouble() * totalMs.toDouble()).roundToLong().coerceIn(0L, totalMs)
        for ((idx, track) in ordered.withIndex()) {
            if (remaining <= track.durationMs || idx == ordered.lastIndex) {
                return track.trackIndex to remaining.coerceIn(0L, track.durationMs)
            }
            remaining -= track.durationMs
        }
    }

    if (ordered.all { it.sizeBytes > 0L }) {
        val totalBytes = ordered.sumOf { it.sizeBytes }
        var remaining = clamped.toDouble() * totalBytes.toDouble()
        for ((idx, track) in ordered.withIndex()) {
            val size = track.sizeBytes.toDouble()
            if (remaining <= size || idx == ordered.lastIndex) {
                val localFrac = if (size > 0.0) (remaining / size).toFloat().coerceIn(0f, 1f) else 0f
                val posMs = if (track.durationMs > 0L) (localFrac * track.durationMs.toFloat()).roundToLong() else 0L
                return track.trackIndex to posMs
            }
            remaining -= size
        }
    }

    val scaled = clamped * ordered.size.toFloat()
    val listIdx = scaled.toInt().coerceIn(0, ordered.lastIndex)
    val localFrac = (scaled - listIdx.toFloat()).coerceIn(0f, 1f)
    val track = ordered[listIdx]
    val posMs = if (track.durationMs > 0L) (localFrac * track.durationMs.toFloat()).roundToLong() else 0L
    return track.trackIndex to posMs
}

fun computeBookProgressFraction(
    book: BookEntity,
    multiFileSummary: MultiFileAudioSummary? = null
): Float {
    val audioFraction = if (
        book.audioType == BookEntity.AUDIO_TYPE_MULTI_FILE &&
        multiFileSummary != null &&
        multiFileSummary.tracks.size > 1
    ) {
        if (book.lastAudioTrackIndex == 0 && book.lastAudioPositionMs <= 0L) {
            0f
        } else {
            computeMultiFileBookProgress(
                trackIndex = book.lastAudioTrackIndex,
                positionMs = book.lastAudioPositionMs,
                currentTrackDurationMs = book.audioDurationMs,
                summary = multiFileSummary
            ).fraction
        }
    } else if (book.audioDurationMs > 0L && book.lastAudioPositionMs > 0L) {
        (book.lastAudioPositionMs.toFloat() / book.audioDurationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val epubFraction = book.lastEpubFraction.coerceIn(0f, 1f)
    return maxOf(audioFraction, epubFraction)
}

fun computeRemainingAudioMs(
    book: BookEntity,
    speedAdjusted: Boolean,
    multiFileSummary: MultiFileAudioSummary? = null
): Long? {
    if (book.selectedAudioKey.isNullOrBlank()) return null
    val rawRemaining = if (
        book.audioType == BookEntity.AUDIO_TYPE_MULTI_FILE &&
        multiFileSummary != null &&
        multiFileSummary.tracks.size > 1
    ) {
        val progress = computeMultiFileBookProgress(
            trackIndex = book.lastAudioTrackIndex,
            positionMs = book.lastAudioPositionMs,
            currentTrackDurationMs = book.audioDurationMs,
            summary = multiFileSummary
        )
        val total = progress.totalMs
        val completed = progress.completedMs
        if (total != null && completed != null && total > 0L) {
            (total - completed).coerceAtLeast(0L)
        } else if (book.audioDurationMs > 0L) {
            // Current track only remaining until all track durations are populated
            null
        } else {
            null
        }
    } else {
        if (book.audioDurationMs <= 0L) return null
        (book.audioDurationMs - book.lastAudioPositionMs).coerceAtLeast(0L)
    } ?: return null

    if (!speedAdjusted) return rawRemaining
    val speed = book.playbackSpeed.coerceIn(0.5f, 3.0f)
    return (rawRemaining.toDouble() / speed.toDouble()).roundToLong()
}

fun classifyBookStatus(
    book: BookEntity,
    multiFileSummary: MultiFileAudioSummary? = null
): BookReadingStatus {
    val progress = computeBookProgressFraction(book, multiFileSummary)
    return when {
        progress >= 0.98f -> BookReadingStatus.COMPLETED
        book.lastOpenedEpochMs > 0L || progress > 0f -> BookReadingStatus.IN_PROGRESS
        else -> BookReadingStatus.UNSTARTED
    }
}

fun resolveGridColumnCount(configuredColumns: Int, screenWidthDp: Int): Int {
    if (configuredColumns in 2..5) return configuredColumns
    return when {
        screenWidthDp >= 960 -> 5
        screenWidthDp >= 720 -> 4
        screenWidthDp >= 520 -> 3
        else -> 2
    }
}

fun buildBookComparator(
    sortBy: LibrarySortBy,
    thenBy: LibrarySortBy,
    multiFileSummaries: Map<String, MultiFileAudioSummary> = emptyMap()
): Comparator<BookEntity> {
    fun singleComparator(criterion: LibrarySortBy): Comparator<BookEntity> = when (criterion) {
        LibrarySortBy.LAST_USED -> compareByDescending<BookEntity> { it.lastOpenedEpochMs }
        LibrarySortBy.NAME -> compareBy<BookEntity, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
        LibrarySortBy.AUTHOR -> compareBy<BookEntity, String>(String.CASE_INSENSITIVE_ORDER) {
            it.author?.ifBlank { "zzzz" } ?: "zzzz"
        }
        LibrarySortBy.PROGRESS -> compareByDescending<BookEntity> {
            computeBookProgressFraction(it, multiFileSummaries[it.bookId])
        }
        LibrarySortBy.DURATION -> compareByDescending<BookEntity> { book ->
            multiFileSummaries[book.bookId]?.totalKnownDurationMs ?: book.audioDurationMs
        }
    }

    val primary = singleComparator(sortBy)
    val secondary = if (thenBy != sortBy) singleComparator(thenBy) else null
    val fallback = compareBy<BookEntity>({ it.seriesSortKey }, { it.bookSortKey }, { it.title.lowercase() })

    return if (secondary != null) {
        primary.then(secondary).then(fallback)
    } else {
        primary.then(fallback)
    }
}

fun buildLibrarySections(
    books: List<BookEntity>,
    groupBy: LibraryGroupBy,
    sortBy: LibrarySortBy,
    thenBy: LibrarySortBy,
    multiFileSummaries: Map<String, MultiFileAudioSummary> = emptyMap()
): List<LibrarySection> {
    if (books.isEmpty()) return emptyList()
    val comparator = buildBookComparator(sortBy, thenBy, multiFileSummaries)

    return when (groupBy) {
        LibraryGroupBy.NONE -> {
            listOf(
                LibrarySection(
                    key = "all_books",
                    title = "All Books",
                    books = books.sortedWith(comparator)
                )
            )
        }
        LibraryGroupBy.AUTHORS -> {
            books
                .groupBy { it.author?.trim().takeIf { a -> !a.isNullOrBlank() } ?: "Unknown Author" }
                .entries
                .sortedWith(
                    compareBy<Map.Entry<String, List<BookEntity>>> { it.key == "Unknown Author" }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.key }
                )
                .map { (author, list) ->
                    LibrarySection(
                        key = "author_$author",
                        title = author,
                        books = list.sortedWith(comparator)
                    )
                }
        }
        LibraryGroupBy.STATUS -> {
            val order = listOf(
                BookReadingStatus.IN_PROGRESS,
                BookReadingStatus.UNSTARTED,
                BookReadingStatus.COMPLETED
            )
            val grouped = books.groupBy { classifyBookStatus(it, multiFileSummaries[it.bookId]) }
            order.mapNotNull { status ->
                val list = grouped[status] ?: return@mapNotNull null
                LibrarySection(
                    key = "status_${status.name}",
                    title = status.label,
                    books = list.sortedWith(comparator)
                )
            }
        }
        LibraryGroupBy.SERIES -> {
            val seriesBooks = books.filter { it.seriesPath.isNotEmpty() }
            val standaloneBooks = books.filter { it.seriesPath.isEmpty() }

            val seriesComparator = if (sortBy == LibrarySortBy.LAST_USED && thenBy == LibrarySortBy.NAME) {
                compareBy<BookEntity>({ it.seriesSortKey }, { it.bookSortKey }, { it.title.lowercase() })
            } else {
                comparator
            }

            val seriesSections = seriesBooks
                .groupBy { it.seriesPath.substringBefore(" / ") }
                .entries
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key })
                .map { (seriesName, list) ->
                    LibrarySection(
                        key = "series_$seriesName",
                        title = seriesName,
                        books = list.sortedWith(seriesComparator)
                    )
                }

            val standaloneSection = if (standaloneBooks.isNotEmpty()) {
                listOf(
                    LibrarySection(
                        key = "standalone",
                        title = "Standalone Books",
                        books = standaloneBooks.sortedWith(comparator)
                    )
                )
            } else {
                emptyList()
            }

            seriesSections + standaloneSection
        }
    }
}
