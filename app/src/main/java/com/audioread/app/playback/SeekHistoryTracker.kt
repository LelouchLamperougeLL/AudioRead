package com.audioread.app.playback

import kotlin.math.abs

data class SeekHistoryEntry(
    val id: Long,
    val trackIndex: Int,
    val positionMs: Long,
    val chapterTitle: String?,
    val recordedAtEpochMs: Long,
    val reason: String
)

class SeekHistoryTracker(
    private val maxEntries: Int = 15,
    private val minJumpDeltaMs: Long = 3_000L
) {
    private val stack = ArrayDeque<SeekHistoryEntry>()
    private var nextId = 1L

    fun recordBeforeJump(
        fromTrackIndex: Int,
        fromPositionMs: Long,
        chapterTitle: String?,
        toTrackIndex: Int,
        toPositionMs: Long,
        reason: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Boolean {
        val safeFrom = fromPositionMs.coerceAtLeast(0L)
        val safeTo = toPositionMs.coerceAtLeast(0L)
        val isSignificant = fromTrackIndex != toTrackIndex || abs(safeFrom - safeTo) >= minJumpDeltaMs
        if (!isSignificant) return false

        val top = stack.firstOrNull()
        if (top != null && top.trackIndex == fromTrackIndex && abs(top.positionMs - safeFrom) < 2_000L) {
            return false
        }

        stack.addFirst(
            SeekHistoryEntry(
                id = nextId++,
                trackIndex = fromTrackIndex.coerceAtLeast(0),
                positionMs = safeFrom,
                chapterTitle = chapterTitle,
                recordedAtEpochMs = nowEpochMs,
                reason = reason
            )
        )
        while (stack.size > maxEntries) {
            stack.removeLast()
        }
        return true
    }

    fun popLatest(): SeekHistoryEntry? = stack.removeFirstOrNull()

    fun takeEntry(id: Long): SeekHistoryEntry? {
        val found = stack.firstOrNull { it.id == id } ?: return null
        stack.remove(found)
        return found
    }

    fun entries(): List<SeekHistoryEntry> = stack.toList()

    fun clear() {
        stack.clear()
    }
}
