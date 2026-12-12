// @vitest-environment node
import { describe, expect, it } from 'vitest';
import {
  StalignFormatError,
  alignmentsForEpub,
  fallbackSyncPaths,
  parseStalignManifest,
} from '@/services/stalign/manifest';

const alignment = (epub: string, narrator: string) => ({
  originalEpub: epub,
  markedEpub: `Sync/${epub.replace(/\.epub$/, '')}.marked.epub`,
  narrator,
  audioPath: `Book [${narrator}].m4b`,
  audioKind: 'single-file',
  syncFile: `Sync/${epub.replace(/\.epub$/, '')}__[${narrator}].gnp`,
});

const manifestJson = (extra: Record<string, unknown> = {}) =>
  JSON.stringify({
    version: 1,
    bookFolder: '[Author; 2000] Book',
    generatedAt: '2026-11-29T17:18:04.594Z',
    somethingNew: { nested: true },
    epubs: [
      { original: 'Book [Author].epub', marked: 'Sync/Book [Author].marked.epub' },
      { original: 'Caf\u00e9 Edition.epub', marked: 'Sync/Caf\u00e9 Edition.marked.epub' },
    ],
    audiobooks: [
      { narrator: 'Reader One', path: 'Book [Reader One].m4b', kind: 'single-file' },
      { narrator: 'Reader Two', path: 'Book [Reader Two]', kind: 'multi-file' },
    ],
    alignments: [
      alignment('Book [Author].epub', 'Reader One'),
      alignment('Caf\u00e9 Edition.epub', 'Reader One'),
      alignment('Book [Author].epub', 'Reader Two'),
    ],
    ...extra,
  });

describe('parseStalignManifest', () => {
  it('parses a manifest with a UTF-8 BOM and ignores unknown fields', () => {
    const m = parseStalignManifest(`\ufeff${manifestJson()}`);
    expect(m.version).toBe(1);
    expect(m.bookFolder).toBe('[Author; 2000] Book');
    expect(m.epubs).toHaveLength(2);
    expect(m.audiobooks[1]).toEqual({
      narrator: 'Reader Two',
      path: 'Book [Reader Two]',
      kind: 'multi-file',
    });
    expect(m.alignments).toHaveLength(3);
    expect(m.alignments[0]!.syncFile).toBe('Sync/Book [Author]__[Reader One].gnp');
    expect(m).not.toHaveProperty('somethingNew');
  });

  it('throws StalignFormatError on a wrong version', () => {
    expect(() => parseStalignManifest(manifestJson({ version: 2 }))).toThrow(StalignFormatError);
  });

  it.each(['epubs', 'audiobooks', 'alignments'])('throws when %s is missing', (key) => {
    const obj = JSON.parse(manifestJson()) as Record<string, unknown>;
    delete obj[key];
    expect(() => parseStalignManifest(JSON.stringify(obj))).toThrow(StalignFormatError);
  });

  it('throws StalignFormatError on invalid JSON', () => {
    expect(() => parseStalignManifest('{not json')).toThrow(StalignFormatError);
  });
});

describe('alignmentsForEpub', () => {
  const m = parseStalignManifest(manifestJson());

  it('matches by exact basename, keeping manifest order', () => {
    const found = alignmentsForEpub(m, 'Book [Author].epub');
    expect(found.map((a) => a.narrator)).toEqual(['Reader One', 'Reader Two']);
  });

  it('matches a full path by its basename', () => {
    expect(alignmentsForEpub(m, 'C:\\Books\\Vault/Book [Author].epub')).toHaveLength(2);
  });

  it('matches case-insensitively and across Unicode normalization forms', () => {
    expect(alignmentsForEpub(m, 'book [AUTHOR].EPUB')).toHaveLength(2);
    // NFD "e" + combining acute, manifest has NFC "\u00e9".
    expect(alignmentsForEpub(m, 'Cafe\u0301 Edition.epub')).toHaveLength(1);
  });

  it('returns an empty list when nothing matches', () => {
    expect(alignmentsForEpub(m, 'Other.epub')).toEqual([]);
  });
});

describe('fallbackSyncPaths', () => {
  it('derives the marked EPUB and sync file from the stem and narrator', () => {
    expect(fallbackSyncPaths('Animal Farm [George Orwell].epub', 'Stephen Fry')).toEqual({
      markedEpub: 'Sync/Animal Farm [George Orwell].marked.epub',
      syncFile: 'Sync/Animal Farm [George Orwell]__[Stephen Fry].gnp',
    });
  });
});

describe('parseStalignManifest: lenient entries', () => {
  const parse = (extra: Record<string, unknown>) =>
    parseStalignManifest(
      JSON.stringify({ version: 1, epubs: [], audiobooks: [], alignments: [], ...extra }),
    );

  it('skips entries with missing or non-string fields', () => {
    const m = parse({
      epubs: [
        { original: 'a.epub', marked: 'Sync/a.marked.epub' },
        { original: 'b.epub' },
        { original: 3, marked: 'x' },
        null,
        'text',
        [],
      ],
      audiobooks: [{ narrator: 'N', path: 'p.m4b' }, { narrator: 'N' }, { path: 'p' }, 7],
      alignments: [
        alignment('a.epub', 'N'),
        { ...alignment('b.epub', 'N'), syncFile: undefined },
        { ...alignment('c.epub', 'N'), narrator: 5 },
        { ...alignment('d.epub', 'N'), originalEpub: null },
        { ...alignment('e.epub', 'N'), markedEpub: undefined },
        { ...alignment('f.epub', 'N'), audioPath: undefined },
      ],
    });
    expect(m.epubs).toEqual([{ original: 'a.epub', marked: 'Sync/a.marked.epub' }]);
    expect(m.audiobooks).toEqual([{ narrator: 'N', path: 'p.m4b', kind: 'single-file' }]);
    expect(m.alignments.map((a) => a.originalEpub)).toEqual(['a.epub']);
  });

  it("defaults kind and audioKind to 'single-file' when absent or not a string", () => {
    const m = parse({
      audiobooks: [
        { narrator: 'N', path: 'a.m4b', kind: 4 },
        { narrator: 'N', path: 'b.m4b', kind: 'multi-file' },
      ],
      alignments: [
        { ...alignment('a.epub', 'N'), audioKind: undefined },
        { ...alignment('b.epub', 'N'), audioKind: 9 },
        { ...alignment('c.epub', 'N'), audioKind: 'multi-file' },
      ],
    });
    expect(m.audiobooks.map((a) => a.kind)).toEqual(['single-file', 'multi-file']);
    expect(m.alignments.map((a) => a.audioKind)).toEqual([
      'single-file',
      'single-file',
      'multi-file',
    ]);
  });

  it('leaves bookFolder and generatedAt out when absent or not strings', () => {
    const m = parse({ bookFolder: 5 });
    expect(m).not.toHaveProperty('bookFolder');
    expect(m).not.toHaveProperty('generatedAt');
  });

  it('throws when the root is not an object', () => {
    expect(() => parseStalignManifest('[]')).toThrow(StalignFormatError);
  });
});
