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

fun computeBookProgressFraction(book: BookEntity): Float {
    val audioFraction = if (book.audioDurationMs > 0L && book.lastAudioPositionMs > 0L) {
        (book.lastAudioPositionMs.toFloat() / book.audioDurationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val epubFraction = book.lastEpubFraction.coerceIn(0f, 1f)
    return maxOf(audioFraction, epubFraction)
}

fun computeRemainingAudioMs(book: BookEntity, speedAdjusted: Boolean): Long? {
    if (book.selectedAudioKey.isNullOrBlank() || book.audioDurationMs <= 0L) return null
    val rawRemaining = (book.audioDurationMs - book.lastAudioPositionMs).coerceAtLeast(0L)
    if (!speedAdjusted) return rawRemaining
    val speed = book.playbackSpeed.coerceIn(0.5f, 3.0f)
    return (rawRemaining.toDouble() / speed.toDouble()).roundToLong()
}

fun classifyBookStatus(book: BookEntity): BookReadingStatus {
    val progress = computeBookProgressFraction(book)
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

fun buildBookComparator(sortBy: LibrarySortBy, thenBy: LibrarySortBy): Comparator<BookEntity> {
    fun singleComparator(criterion: LibrarySortBy): Comparator<BookEntity> = when (criterion) {
        LibrarySortBy.LAST_USED -> compareByDescending<BookEntity> { it.lastOpenedEpochMs }
        LibrarySortBy.NAME -> compareBy<BookEntity, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
        LibrarySortBy.AUTHOR -> compareBy<BookEntity, String>(String.CASE_INSENSITIVE_ORDER) {
            it.author?.ifBlank { "zzzz" } ?: "zzzz"
        }
        LibrarySortBy.PROGRESS -> compareByDescending<BookEntity> { computeBookProgressFraction(it) }
        LibrarySortBy.DURATION -> compareByDescending<BookEntity> { it.audioDurationMs }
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
    thenBy: LibrarySortBy
): List<LibrarySection> {
    if (books.isEmpty()) return emptyList()
    val comparator = buildBookComparator(sortBy, thenBy)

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
            val grouped = books.groupBy { classifyBookStatus(it) }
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
