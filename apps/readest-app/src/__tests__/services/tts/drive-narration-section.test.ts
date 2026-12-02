import { afterEach, describe, expect, test } from 'vitest';

import type { BookDoc } from '@/libs/document';
import { readMarkedSection } from '@/services/stalign/markedEpub';
import type { GnpClip, SentenceRanges, SentenceRun } from '@/services/stalign/types';
import { buildTimeline } from '@/services/stalign/timeline';
import {
  buildDriveSection,
  clearDriveSyncRegistry,
  driveEditionOfVoiceId,
  driveNarrationVoiceId,
  driveSyncHref,
  isNarrationVoiceId,
  rangeForSentence,
  sentenceIdAtMark,
  setDriveSync,
} from '@/services/tts/driveNarration';
import { MEDIA_OVERLAY_VOICE_ID } from '@/services/tts/mediaOverlay';
import { MediaOverlaySection } from '@/services/tts/mediaOverlay/MediaOverlaySection';
import {
  findPairedAudiobookSection,
  loadPairedAudiobookSection,
} from '@/services/tts/pairedAudiobook';
import type { PairedAudiobook } from '@/types/book';

// Synthetic text only: no Vault content.
const makeDoc = (html: string) =>
  new DOMParser().parseFromString(
    `<!DOCTYPE html><html lang="en"><body>${html}</body></html>`,
    'text/html',
  );

const DOC_HTML = '<p>Alpha one. Beta two.</p><p>Gamma three.</p><p>Delta four.</p><p>!!!</p>';

const run = (id: string, begin: number, end: number, block: number): SentenceRun =>
  ({
    id,
    href: 'OEBPS/Text/c1.xhtml',
    audio: 'Book [Ann].m4b',
    begin,
    end,
    block,
    paragraphBegin: begin,
  }) as SentenceRun;

// Ranges over the synthetic doc's sentences, by id; ids missing here do not map.
const rangesFor = (doc: Document, ids: Record<string, string>): SentenceRanges => {
  const map = new Map<string, Range>();
  for (const [id, text] of Object.entries(ids)) {
    const walker = doc.createTreeWalker(doc.body, NodeFilter.SHOW_TEXT);
    for (let node = walker.nextNode(); node; node = walker.nextNode()) {
      const at = (node as Text).data.indexOf(text);
      if (at < 0) continue;
      const range = doc.createRange();
      range.setStart(node, at);
      range.setEnd(node, at + text.length);
      map.set(id, range);
      break;
    }
  }
  return { get: (id) => map.get(id) ?? null, coverage: map.size / Object.keys(ids).length };
};

describe('buildDriveSection', () => {
  test('numbers blocks contiguously from 0 and keeps marks unique', () => {
    const doc = makeDoc(DOC_HTML);
    const ranges = rangesFor(doc, {
      a: 'Alpha one.',
      b: 'Beta two.',
      c: 'Gamma three.',
      d: 'Delta four.',
    });
    const section = buildDriveSection(
      [run('a', 0, 2, 3), run('b', 2, 4, 3), run('c', 4, 6, 7), run('d', 6, 8, 9)],
      ranges,
      doc,
      'en',
    )!;
    expect(section.pars.map((par) => par.blockIndex)).toEqual([0, 0, 1, 2]);
    expect(new Set(section.pars.map((par) => par.markName)).size).toBe(4);
    expect(section.pars.map((par) => par.sentenceId)).toEqual(['a', 'b', 'c', 'd']);
    expect(section.pars[0]!.text).toBe('Alpha one.');
    expect(section.textTiming).toBe('exact');
  });

  test('an unmapped run is folded into the previous clip, never dropped', () => {
    const doc = makeDoc(DOC_HTML);
    const ranges = rangesFor(doc, { a: 'Alpha one.', c: 'Gamma three.' });
    const section = buildDriveSection(
      [run('a', 0, 2, 3), run('b', 2, 4, 3), run('c', 4, 6, 7)],
      ranges,
      doc,
      'en',
    )!;
    expect(section.pars).toHaveLength(2);
    expect(section.pars[0]).toMatchObject({ clipBegin: 0, clipEnd: 4, sentenceId: 'a' });
    expect(section.pars[1]).toMatchObject({ clipBegin: 4, clipEnd: 6, sentenceId: 'c' });
  });

  test('a leading unmapped run moves the first clip back to its begin', () => {
    const doc = makeDoc(DOC_HTML);
    const ranges = rangesFor(doc, { b: 'Beta two.' });
    const section = buildDriveSection([run('a', 0, 2, 3), run('b', 2, 4, 3)], ranges, doc, 'en')!;
    expect(section.pars).toHaveLength(1);
    expect(section.pars[0]).toMatchObject({ clipBegin: 0, clipEnd: 4, blockIndex: 0 });
  });

  test('runs out of begin order are played in begin order', () => {
    const doc = makeDoc(DOC_HTML);
    const ranges = rangesFor(doc, { a: 'Alpha one.', b: 'Beta two.' });
    const section = buildDriveSection([run('b', 2, 4, 3), run('a', 0, 2, 3)], ranges, doc, 'en')!;
    expect(section.pars.map((par) => par.sentenceId)).toEqual(['a', 'b']);
  });

  test('a sentence without letters or digits is still a mark', () => {
    const doc = makeDoc(DOC_HTML);
    const ranges = rangesFor(doc, { x: '!!!' });
    const section = buildDriveSection([run('x', 0, 1, 1)], ranges, doc, 'en')!;
    expect(section.pars[0]!.text).toBe('sentence');
  });

  test('with no run mapped, one approximate par spans the whole section audio', () => {
    const doc = makeDoc(DOC_HTML);
    const section = buildDriveSection(
      [run('a', 1, 2, 3), run('b', 2, 9, 4)],
      rangesFor(doc, {}),
      doc,
      'en',
    )!;
    expect(section.pars).toHaveLength(1);
    expect(section.pars[0]).toMatchObject({ clipBegin: 1, clipEnd: 9, blockIndex: 0 });
    expect(section.pars[0]!.range.toString()).toContain('Alpha one.');
    expect(section.pars[0]!.range.toString()).toContain('!!!');
    expect(section.textTiming).toBe('approximate');
  });

  test('no runs give no section', () => {
    expect(buildDriveSection([], null, makeDoc(DOC_HTML), 'en')).toBeNull();
  });
});

describe('driveSyncHref', () => {
  const hrefs = ['OEBPS/Text/Chapter 01.xhtml', 'OEBPS/Text/c2.xhtml'];
  test('an exact section id is used as is', () => {
    expect(driveSyncHref(hrefs, 'OEBPS/Text/c2.xhtml')).toBe('OEBPS/Text/c2.xhtml');
  });
  test('percent-encoding and a leading slash are normalised', () => {
    expect(driveSyncHref(hrefs, 'OEBPS/Text/Chapter%2001.xhtml')).toBe(
      'OEBPS/Text/Chapter 01.xhtml',
    );
    expect(driveSyncHref(hrefs, '/OEBPS/Text/c2.xhtml')).toBe('OEBPS/Text/c2.xhtml');
  });
  test('an unknown section has no sync href', () => {
    expect(driveSyncHref(hrefs, 'OEBPS/Text/c3.xhtml')).toBeNull();
  });
});

describe('narration voice ids', () => {
  test('each Drive narrator has its own id under the narration id', () => {
    expect(driveNarrationVoiceId('m4b-1')).toBe(`${MEDIA_OVERLAY_VOICE_ID}:m4b-1`);
    expect(driveEditionOfVoiceId(`${MEDIA_OVERLAY_VOICE_ID}:m4b-1`)).toBe('m4b-1');
    expect(driveEditionOfVoiceId(MEDIA_OVERLAY_VOICE_ID)).toBeNull();
    expect(driveEditionOfVoiceId('en-US-AriaNeural')).toBeNull();
  });
  test('both the book narration and Drive narrators count as narration', () => {
    expect(isNarrationVoiceId(MEDIA_OVERLAY_VOICE_ID)).toBe(true);
    expect(isNarrationVoiceId(`${MEDIA_OVERLAY_VOICE_ID}:m4b-1`)).toBe(true);
    expect(isNarrationVoiceId('media-overlay-x')).toBe(false);
    expect(isNarrationVoiceId('en-US-AriaNeural')).toBe(false);
  });
});

describe('switching narrator keeps the sentence', () => {
  test('the mark playing in one edition resolves to the same sentence in another', () => {
    const doc = makeDoc(DOC_HTML);
    const ranges = rangesFor(doc, { a: 'Alpha one.', b: 'Beta two.', c: 'Gamma three.' });
    const ann = buildDriveSection(
      [run('a', 0, 2, 3), run('b', 2, 4, 3), run('c', 4, 6, 7)],
      ranges,
      doc,
      'en',
    )!;
    // Bob's recording has an unmapped intro, so its marks are numbered differently.
    const bob = buildDriveSection(
      [run('intro', 0, 5, 1), run('a', 5, 7, 3), run('b', 7, 9, 3), run('c', 9, 12, 7)],
      ranges,
      doc,
      'en',
    )!;
    const playing = ann.pars[1]!;
    const sentenceId = sentenceIdAtMark(ann, playing.markName);
    expect(sentenceId).toBe('b');
    const resumed = rangeForSentence(bob, sentenceId);
    expect(resumed?.toString()).toBe('Beta two.');
    expect(rangeForSentence(bob, 'missing')).toBeNull();
    expect(rangeForSentence(bob, null)).toBeNull();
    expect(sentenceIdAtMark(null, '0')).toBeNull();
    expect(bob).toBeInstanceOf(MediaOverlaySection);
  });
});

describe('paired audiobook gdrive branch', () => {
  afterEach(() => clearDriveSyncRegistry());

  const HREF = 'OEBPS/Text/c1.xhtml';
  const MARKED = `<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><body><p><span id="c1.xhtml-s1">Alpha one.</span> <span id="c1.xhtml-s2">Beta two.</span></p><p><span id="c1.xhtml-s3">Gamma three.</span></p></body></html>`;
  const clips: GnpClip[] = [
    { href: HREF, id: 'c1.xhtml-s1', audio: 'Book [Ann].m4b', begin: 10, end: 12, matched: true },
    { href: HREF, id: 'c1.xhtml-s2', audio: 'Book [Ann].m4b', begin: 12, end: 14, matched: true },
    { href: HREF, id: 'c1.xhtml-s3', audio: 'Book [Ann].m4b', begin: 14, end: 17, matched: true },
  ];
  const association: PairedAudiobook = {
    version: 1,
    files: [],
    chapters: [],
    mappings: [],
    createdAt: 0,
    source: {
      kind: 'gdrive',
      folderId: 'F',
      epubKey: 'E',
      editionKey: 'A',
      narrators: [{ editionKey: 'A', narrator: 'Ann', synced: true }],
    },
  };
  const book = {
    sections: [{ id: 'OEBPS/Text/front.xhtml' }, { id: HREF }],
    toc: [],
    splitTOCHref: (href: string) => href.split('#'),
  } as unknown as BookDoc;

  test('nothing is narrated before the sync data loads', () => {
    expect(findPairedAudiobookSection(book, association, 0, 1)).toBe(-1);
  });

  test('narrated sections are those with runs, and a section loads from them', () => {
    const marked = readMarkedSection(HREF, MARKED);
    setDriveSync('F', 'A', {
      timeline: buildTimeline(clips, new Map([[HREF, marked]])),
      sections: new Map([[HREF, marked]]),
      hrefs: [HREF],
    });
    expect(findPairedAudiobookSection(book, association, 0, 1)).toBe(1);
    expect(findPairedAudiobookSection(book, association, 0, -1)).toBe(-1);

    const doc = makeDoc('<p>Alpha one. Beta two.</p><p>Gamma three.</p>');
    const section = loadPairedAudiobookSection(book, association, 1, doc, 'en')!;
    expect(section.textTiming).toBe('exact');
    expect(section.pars.map((par) => par.range.toString())).toEqual([
      'Alpha one.',
      'Beta two.',
      'Gamma three.',
    ]);
    expect(section.pars.map((par) => par.blockIndex)).toEqual([0, 0, 1]);
    expect(section.pars[0]).toMatchObject({ audioHref: 'Book [Ann].m4b', clipBegin: 10 });
    expect(loadPairedAudiobookSection(book, association, 0, doc, 'en')).toBeNull();
  });
});
