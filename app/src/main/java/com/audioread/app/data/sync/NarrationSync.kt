package com.audioread.app.data.sync

import java.io.File
import java.util.zip.ZipFile

/**
 * Sentence-level alignment between one EPUB edition and one narration.
 *
 * Lookups are by (track index, position in track) — the coordinates the audiobook player
 * already uses — so multi-file audiobooks work the same way as single m4b files.
 */
class NarrationSync private constructor(
    val narrator: String,
    private val tracks: List<List<TimedSentence>>,
    private val byFragment: Map<String, TimedSentence>,
    private val markedText: MarkedEpubText?,
) {
    val sentenceCount: Int = byFragment.size
    val isEmpty: Boolean get() = sentenceCount == 0

    /**
     * The sentence being narrated at [positionMs] of [trackIndex], or null in an unaligned stretch
     * (credits, music, chapter announcements). Short pauses between sentences keep the previous
     * sentence so the highlight does not flicker.
     */
    fun sentenceAt(trackIndex: Int, positionMs: Long): TimedSentence? {
        val list = tracks.getOrNull(trackIndex) ?: return null
        if (list.isEmpty()) return null
        var lo = 0
        var hi = list.lastIndex
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (list[mid].startMs <= positionMs) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (found < 0) return null
        val candidate = list[found]
        if (positionMs <= candidate.endMs + GAP_TOLERANCE_MS) return candidate
        return null
    }

    fun sentenceByFragment(fragment: String): TimedSentence? = byFragment[fragment]

    /** The sentence after/before [sentence] on the narration timeline. */
    fun neighbour(sentence: TimedSentence, offset: Int): TimedSentence? {
        val list = tracks.getOrNull(sentence.trackIndex) ?: return null
        val idx = list.indexOfFirst { it.fragment == sentence.fragment }
        if (idx < 0) return null
        list.getOrNull(idx + offset)?.let { return it }
        // Cross into the neighbouring track for multi-file books.
        return if (offset > 0) {
            tracks.drop(sentence.trackIndex + 1).firstOrNull { it.isNotEmpty() }?.firstOrNull()
        } else {
            tracks.take(sentence.trackIndex).lastOrNull { it.isNotEmpty() }?.lastOrNull()
        }
    }

    /** Sentence texts (id + text, document order) of one section of the marked EPUB. */
    fun sentencesFor(href: String): List<SentenceText> = markedText?.sentencesFor(href).orEmpty()

    fun textOf(sentence: TimedSentence?): String? =
        sentence?.let { s -> sentencesFor(s.href).firstOrNull { it.id == s.fragment }?.text }

    fun close() {
        markedText?.close()
    }

    companion object {
        const val GAP_TOLERANCE_MS = 2_500L

        /**
         * @param trackFileNames file names of the audiobook tracks in player order
         *        (a single m4b is one track).
         */
        fun build(
            narrator: String,
            clips: List<SyncClip>,
            trackFileNames: List<String>,
            markedEpub: File?,
        ): NarrationSync {
            val trackCount = trackFileNames.size.coerceAtLeast(1)
            val resolve = trackResolver(trackFileNames)
            val perTrack = List(trackCount) { ArrayList<TimedSentence>() }
            val byFragment = LinkedHashMap<String, TimedSentence>()
            for (clip in clips) {
                val track = resolve(clip.audioFile) ?: continue
                val timed = TimedSentence(
                    trackIndex = track,
                    href = clip.href,
                    fragment = clip.fragment,
                    startMs = clip.startMs,
                    endMs = clip.endMs,
                )
                perTrack[track] += timed
                byFragment.putIfAbsent(clip.fragment, timed)
            }
            perTrack.forEach { list -> list.sortWith(compareBy({ it.startMs }, { it.endMs })) }
            return NarrationSync(
                narrator = narrator,
                tracks = perTrack,
                byFragment = byFragment,
                markedText = markedEpub?.takeIf { it.isFile }?.let(::MarkedEpubText),
            )
        }

        internal fun trackResolver(trackFileNames: List<String>): (String) -> Int? {
            if (trackFileNames.size <= 1) return { 0 }
            fun norm(name: String) = name.substringBeforeLast('.').trim().lowercase()
            val exact = trackFileNames.withIndex().associate { (i, n) -> n.lowercase() to i }
            val stems = trackFileNames.withIndex().associate { (i, n) -> norm(n) to i }
            return { audioFile -> exact[audioFile.lowercase()] ?: stems[norm(audioFile)] }
        }
    }
}

/** Lazily reads sentence spans per section from a marked EPUB (zip) on disk. */
class MarkedEpubText(private val file: File) {
    private var zip: ZipFile? = null
    private val cache = HashMap<String, List<SentenceText>>()

    @Synchronized
    fun sentencesFor(href: String): List<SentenceText> {
        cache[href]?.let { return it }
        val result = runCatching {
            val zf = zip ?: ZipFile(file).also { zip = it }
            val entry = zf.getEntry(href) ?: zf.getEntry(href.trimStart('/'))
                ?: zf.entries().asSequence().firstOrNull { it.name.equals(href, ignoreCase = true) }
            entry?.let { e -> zf.getInputStream(e).use { MarkedSentenceExtractor.extract(it.readBytes().toString(Charsets.UTF_8)) } }
        }.getOrNull().orEmpty()
        cache[href] = result
        return result
    }

    @Synchronized
    fun close() {
        runCatching { zip?.close() }
        zip = null
        cache.clear()
    }
}
