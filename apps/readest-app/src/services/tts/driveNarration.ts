// Drive audiobook narration, the parts the TTS layer needs without network
// code: the per-session store of loaded stalign sync data, the section builder
// that turns a section's sentence runs into narration pars, and the
// per-narrator voice ids. The downloads live in driveLibrary/narration.ts.

import type { PairedAudiobook, PairedAudiobookDriveSource } from '@/types/book';
import type { MarkedSection, SentenceRanges, SentenceRun, StalignTimeline } from '../stalign/types';
import { MEDIA_OVERLAY_VOICE_ID } from './mediaOverlay/MediaOverlayClient';
import { MediaOverlaySection, type NarrationPar } from './mediaOverlay/MediaOverlaySection';

export interface DriveSyncData {
  timeline: StalignTimeline;
  /** Marked sections by gnp href. */
  sections: Map<string, MarkedSection>;
  /** Every section href the clips reference. */
  hrefs: string[];
}

const syncRegistry = new Map<string, DriveSyncData>();
const failedSync = new Set<string>();

export const driveSyncKey = (folderId: string, editionKey: string): string =>
  `${folderId}\u0000${editionKey}`;

export const setDriveSync = (folderId: string, editionKey: string, data: DriveSyncData): void => {
  syncRegistry.set(driveSyncKey(folderId, editionKey), data);
};

export const getDriveSync = (folderId: string, editionKey: string): DriveSyncData | null =>
  syncRegistry.get(driveSyncKey(folderId, editionKey)) ?? null;

/** An edition whose sync data failed to load narrates unsynced for the session. */
export const markDriveSyncFailed = (folderId: string, editionKey: string): void => {
  failedSync.add(driveSyncKey(folderId, editionKey));
};

export const isDriveSyncFailed = (folderId: string, editionKey: string): boolean =>
  failedSync.has(driveSyncKey(folderId, editionKey));

/** Tests only. */
export const clearDriveSyncRegistry = (): void => {
  syncRegistry.clear();
  failedSync.clear();
};

const normaliseHref = (href: string): string => {
  let decoded = href;
  try {
    decoded = decodeURI(href);
  } catch {
    // Not percent-encoded after all.
  }
  return decoded.replace(/^(\.\/|\/)+/, '');
};

/**
 * The gnp href for a spine section id. foliate's section id is the manifest
 * href resolved against the OPF and decoded, which is the gnp textref path on
 * the stalign output seen so far; percent-encoding and a leading slash or `./`
 * are normalised for the rest.
 */
export const driveSyncHref = (hrefs: readonly string[], sectionId: string): string | null => {
  if (hrefs.includes(sectionId)) return sectionId;
  const wanted = normaliseHref(sectionId);
  return hrefs.find((href) => normaliseHref(href) === wanted) ?? null;
};

// parseSSMLMarks drops marks without a letter or digit.
const HAS_WORD = /[\p{L}\p{N}]/u;

const bodyRange = (doc: Document): Range | null => {
  const body = doc.body ?? doc.documentElement;
  const walker = doc.createTreeWalker(body, NodeFilter.SHOW_TEXT);
  let first: Text | null = null;
  let last: Text | null = null;
  for (let node = walker.nextNode(); node; node = walker.nextNode()) {
    const text = node as Text;
    if (!text.data.trim()) continue;
    first ??= text;
    last = text;
  }
  if (!first || !last) return null;
  const range = doc.createRange();
  range.setStart(first, first.data.length - first.data.trimStart().length);
  range.setEnd(last, last.data.trimEnd().length);
  return range;
};

/**
 * One section's narration from its stalign sentence runs: one par per mapped
 * run, clips kept back to back so the recording plays continuously (credits
 * included). A run that did not map lends its audio to its neighbour; with no
 * run mapped, one approximate par plays the whole section.
 */
export const buildDriveSection = (
  runs: readonly SentenceRun[],
  ranges: SentenceRanges | null,
  doc: Document,
  lang: string,
): MediaOverlaySection | null => {
  if (!runs.length) return null;
  const ordered = [...runs].sort((a, b) => a.begin - b.begin);
  const pars: NarrationPar[] = [];
  let leadBegin: number | null = null;
  let blockIndex = -1;
  let previousBlock: number | null = null;
  for (const run of ordered) {
    const range = ranges?.get(run.id) ?? null;
    if (!range) {
      const last = pars.at(-1);
      if (last) last.clipEnd = Math.max(last.clipEnd, run.end);
      else leadBegin = Math.min(leadBegin ?? run.begin, run.begin);
      continue;
    }
    if (previousBlock === null || run.block !== previousBlock) blockIndex += 1;
    previousBlock = run.block;
    const text = range.toString().trim();
    pars.push({
      markName: String(pars.length),
      blockIndex,
      range,
      text: HAS_WORD.test(text) ? text : 'sentence',
      audioHref: run.audio,
      clipBegin: leadBegin ?? run.begin,
      clipEnd: run.end,
      sentenceId: run.id,
    });
    leadBegin = null;
  }
  if (pars.length) return new MediaOverlaySection(pars, lang, 'exact');

  const range = bodyRange(doc);
  if (!range) return null;
  const text = range.toString().trim();
  return new MediaOverlaySection(
    [
      {
        markName: '0',
        blockIndex: 0,
        range,
        text: HAS_WORD.test(text) ? text : 'sentence',
        audioHref: ordered[0]!.audio,
        clipBegin: ordered[0]!.begin,
        clipEnd: Math.max(...ordered.map((run) => run.end)),
      },
    ],
    lang,
    'approximate',
  );
};

/** The voice id of one Drive narrator (one audio edition). */
export const driveNarrationVoiceId = (editionKey: string): string =>
  `${MEDIA_OVERLAY_VOICE_ID}:${editionKey}`;

export const driveEditionOfVoiceId = (voiceId: string): string | null =>
  voiceId.startsWith(`${MEDIA_OVERLAY_VOICE_ID}:`)
    ? voiceId.slice(MEDIA_OVERLAY_VOICE_ID.length + 1) || null
    : null;

/** The book's own narration or any Drive narrator. */
export const isNarrationVoiceId = (voiceId: string): boolean =>
  voiceId === MEDIA_OVERLAY_VOICE_ID || driveEditionOfVoiceId(voiceId) !== null;

export const sentenceIdAtMark = (
  section: MediaOverlaySection | null | undefined,
  markName: string | null | undefined,
): string | null => {
  if (!section || markName == null) return null;
  return section.parByMark(markName)?.sentenceId ?? null;
};

export const rangeForSentence = (
  section: MediaOverlaySection | null | undefined,
  sentenceId: string | null | undefined,
): Range | null => {
  if (!section || !sentenceId) return null;
  return section.pars.find((par) => par.sentenceId === sentenceId)?.range ?? null;
};

/**
 * The runtime pairing for a Drive narration source. It has no chapter mapping
 * of its own: synced sections come from the sync data, and it is never saved.
 */
export const drivePairedAudiobook = (source: PairedAudiobookDriveSource): PairedAudiobook => {
  const narrator = source.narrators.find((n) => n.editionKey === source.editionKey)?.narrator;
  return {
    version: 1,
    ...(narrator ? { narrator } : {}),
    files: [],
    chapters: [],
    mappings: [],
    createdAt: 0,
    source,
  };
};

/** The same pairing narrated by another edition, or null when it cannot narrate. */
export const withDriveEdition = (
  association: PairedAudiobook,
  editionKey: string,
): PairedAudiobook | null => {
  const source = association.source;
  if (source?.kind !== 'gdrive') return null;
  if (!source.narrators.some((n) => n.editionKey === editionKey)) return null;
  return drivePairedAudiobook({ ...source, editionKey });
};
