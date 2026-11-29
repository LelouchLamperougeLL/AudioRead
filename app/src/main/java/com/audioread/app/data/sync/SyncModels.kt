package com.audioread.app.data.sync

/**
 * One aligned sentence from a Storyteller / Readium guided-navigation (.gnp) sync file.
 *
 * @param href     EPUB-root-relative path of the XHTML section, e.g. "OEBPS/Text/Section0001.xhtml"
 * @param fragment id of the sentence element in the *marked* EPUB, e.g. "Section0001.xhtml-s4"
 * @param audioFile decoded base name of the narration audio file the clip lives in
 * @param startMs / endMs clip boundaries inside [audioFile]
 */
data class SyncClip(
    val href: String,
    val fragment: String,
    val audioFile: String,
    val startMs: Long,
    val endMs: Long,
)

/** A [SyncClip] resolved to the audiobook track (file index) the player knows it by. */
data class TimedSentence(
    val trackIndex: Int,
    val href: String,
    val fragment: String,
    val startMs: Long,
    val endMs: Long,
)

/** One sentence of book text (from the marked EPUB, or segmented on the fly for TTS). */
data class SentenceText(
    val id: String,
    val text: String,
)

/** Sync/manifest.json written by align-library.mjs next to each book. */
data class SyncLibraryManifest(
    val bookFolder: String?,
    val epubs: List<SyncEpubEntry>,
    val audiobooks: List<SyncAudiobookEntry>,
    val alignments: List<SyncAlignmentEntry>,
)

data class SyncEpubEntry(
    val original: String,
    val marked: String,
)

data class SyncAudiobookEntry(
    val narrator: String,
    val path: String,
    val kind: String,
)

data class SyncAlignmentEntry(
    val originalEpub: String,
    val markedEpub: String,
    val narrator: String,
    val audioPath: String,
    val audioKind: String,
    val syncFile: String,
)
