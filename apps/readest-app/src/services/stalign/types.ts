/**
 * Types for stalign sync data: the Vault's `Sync/manifest.json`, the
 * Readium guided-navigation `.gnp` archive and the sentence-marked EPUB.
 */

/** Thrown when a manifest or `.gnp` archive does not have the expected shape. */
export class StalignFormatError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'StalignFormatError';
  }
}

/** All audio in the library today is `single-file`; `multi-file` is reserved. */
export type StalignAudioKind = 'single-file' | 'multi-file' | (string & {});

export interface StalignEpub {
  /** File name of the original EPUB, relative to the book folder. */
  original: string;
  /** Path of the marked EPUB, relative to the book folder (`Sync/...`). */
  marked: string;
}

export interface StalignAudiobook {
  narrator: string;
  path: string;
  kind: StalignAudioKind;
}

export interface StalignAlignment {
  originalEpub: string;
  markedEpub: string;
  narrator: string;
  audioPath: string;
  audioKind: StalignAudioKind;
  /** Path of the `.gnp` file, relative to the book folder. */
  syncFile: string;
}

export interface StalignManifest {
  version: 1;
  bookFolder?: string;
  generatedAt?: string;
  epubs: StalignEpub[];
  audiobooks: StalignAudiobook[];
  alignments: StalignAlignment[];
}

/** One timed clip of narration from a `.gnp` archive. */
export interface GnpClip {
  /** Decoded textref path without its fragment, e.g. `OEBPS/Text/Chapter01.xhtml`. */
  href: string;
  /** The textref fragment: the sentence span's id. */
  id: string;
  /** Decoded basename of the audioref path, e.g. `Animal Farm [Stephen Fry].m4b`. */
  audio: string;
  /** Seconds, rounded to the millisecond. */
  begin: number;
  end: number;
  /** False only for `storyteller:audio-only` clips (credits, announcements). */
  matched: boolean;
}

export interface MarkedSentence {
  id: string;
  /** Canonical text of the sentence span alone. */
  text: string;
  /** [start, end) indices into the section's canonical text. */
  start: number;
  end: number;
  /**
   * Paragraph number: a document-order counter that steps on entering and
   * leaving a block element and at every `<br>`, read at the sentence's start.
   */
  block: number;
}

export interface MarkedSection {
  href: string;
  /** Canonical text of the section body. */
  text: string;
  sentences: MarkedSentence[];
}

export interface SentenceRanges {
  /** The sentence's Range in the original document, or null when it did not map. */
  get(id: string): Range | null;
  /** Share (0..1) of the section's sentences that mapped. */
  coverage: number;
}

/** One sentence's narration: consecutive clips of the same sentence merged. */
export interface SentenceRun {
  id: string;
  href: string;
  audio: string;
  begin: number;
  end: number;
  /** True when at least one clip of the run narrates the sentence's text. */
  matched: boolean;
  /** Begin of the first matched clip; `begin` when none matched (audio-only run). */
  textBegin: number;
  /** End of the last matched clip; `end` when none matched. */
  textEnd: number;
  /** Paragraph number from the marked section, or -1 when unknown. */
  block: number;
  /** `textBegin` of the first run of the same paragraph: consecutive runs of one audio, href and block. */
  paragraphBegin: number;
}

export interface StalignTimeline {
  /** The run playing at `t` in `audio`; a gap of up to 2.5 s belongs to the previous run. */
  sentenceAt(audio: string, t: number): SentenceRun | null;
  /** Where the text of the sentence at `t` starts being narrated (`textBegin`). */
  sentenceStart(audio: string, t: number): number | null;
  paragraphStart(audio: string, t: number): number | null;
  /** Runs of one section, in playback order. */
  runs(href: string): readonly SentenceRun[];
}
