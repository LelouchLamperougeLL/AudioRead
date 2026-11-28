package com.audioread.app.playback

import com.audioread.app.data.db.AudioChapterEntity

fun findChapterAtPosition(
    chapters: List<AudioChapterEntity>,
    trackIndex: Int,
    positionMs: Long
): AudioChapterEntity? {
    if (chapters.isEmpty()) return null
    val trackMatches = chapters.filter { it.trackIndex == trackIndex }
    if (trackMatches.isEmpty()) return null
    return trackMatches.lastOrNull { it.startMs <= positionMs } ?: trackMatches.first()
}

fun resolveChapterNavigationTarget(
    chapters: List<AudioChapterEntity>,
    currentTrackIndex: Int,
    currentPositionMs: Long,
    isNext: Boolean,
    restartThresholdMs: Long = 5_000L
): Pair<Int, Long>? {
    if (chapters.isEmpty()) return null
    val ordered = chapters.sortedWith(
        compareBy<AudioChapterEntity>({ it.trackIndex }, { it.startMs }, { it.chapterIndex })
    )
    val activeIdx = ordered.indexOfLast { ch ->
        ch.trackIndex < currentTrackIndex ||
            (ch.trackIndex == currentTrackIndex && ch.startMs <= currentPositionMs)
    }.coerceAtLeast(0)

    if (isNext) {
        val next = ordered.getOrNull(activeIdx + 1) ?: return null
        return next.trackIndex to next.startMs
    }

    val current = ordered[activeIdx]
    if (currentTrackIndex == current.trackIndex &&
        (currentPositionMs - current.startMs) > restartThresholdMs
    ) {
        return current.trackIndex to current.startMs
    }

    val prev = if (activeIdx > 0) ordered[activeIdx - 1] else current
    return prev.trackIndex to prev.startMs
}

fun computeCurrentChapterRemainingMs(
    chapters: List<AudioChapterEntity>,
    currentTrackIndex: Int,
    currentPositionMs: Long,
    currentTrackDurationMs: Long
): Long {
    val ordered = chapters.sortedWith(
        compareBy<AudioChapterEntity>({ it.trackIndex }, { it.startMs }, { it.chapterIndex })
    )
    val trackChapters = ordered.filter { it.trackIndex == currentTrackIndex }
    val activePosInTrack = trackChapters.indexOfLast { it.startMs <= currentPositionMs }
        .takeIf { it >= 0 } ?: 0
    val currentChapter = trackChapters.getOrNull(activePosInTrack)
    val nextSameTrack = trackChapters.getOrNull(activePosInTrack + 1)

    val targetEndMs = when {
        currentChapter != null && currentChapter.endMs > currentPositionMs -> currentChapter.endMs
        nextSameTrack != null && nextSameTrack.startMs > currentPositionMs -> nextSameTrack.startMs
        currentTrackDurationMs > 0L -> currentTrackDurationMs
        else -> 0L
    }
    return if (targetEndMs > 0L) {
        (targetEndMs - currentPositionMs).coerceAtLeast(0L)
    } else {
        0L
    }
}
