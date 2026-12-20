import { afterEach, describe, expect, test, vi } from 'vitest';

import type { DriveAudioEdition, DriveBook, DriveMediaFile } from '@/services/driveLibrary/types';
import type { StalignManifest } from '@/services/stalign/types';
import { clearDriveSyncRegistry, getDriveSync } from '@/services/tts/driveNarration';
import type { PairedAudiobook } from '@/types/book';

vi.mock('@/services/driveLibrary/client', () => ({
  createDriveApi: vi.fn(() => {
    throw new Error('no network in tests');
  }),
}));

const stalign = vi.hoisted(() => ({
  parseGnp: vi.fn(),
  readMarkedEpub: vi.fn(),
}));
vi.mock('@/services/stalign', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/services/stalign')>();
  return { ...actual, parseGnp: stalign.parseGnp, readMarkedEpub: stalign.readMarkedEpub };
});

vi.mock('@/services/driveLibrary/openDriveAudiobook', () => ({
  grantDriveMediaProxy: vi.fn(async () => null),
}));

import {
  driveNarrationSource,
  driveNarrationUrl,
  loadDriveSync,
  pairedAudiobookForReader,
  planDriveNarration,
  registerDriveNarrationPlan,
  resetDriveNarrationState,
} from '@/services/driveLibrary/narration';

// Synthetic names only.
const file = (fileId: string, name: string): DriveMediaFile => ({
  fileId,
  name,
  size: 1,
  mimeType: 'application/octet-stream',
});
const single = (key: string, label: string): DriveAudioEdition => ({
  key,
  type: 'single',
  label,
  tracks: [file(key, `Story [${label}].m4b`)],
  totalSize: 1,
});
const multi: DriveAudioEdition = {
  key: 'multi_file',
  type: 'multi',
  label: 'Standard',
  tracks: [file('t1', '01.mp3'), file('t2', '02.mp3')],
  totalSize: 2,
};
const makeBook = (over: Partial<DriveBook> = {}): DriveBook => ({
  folderId: 'F',
  title: 'Story',
  rawFolderName: 'Story',
  seriesPath: [],
  ancestorIds: [],
  seriesSortKey: '',
  bookSortKey: '',
  epubs: [{ key: 'E', label: '', file: file('E', 'Story.epub') }],
  audio: [],
  chapterTxts: [],
  syncFiles: [],
  ...over,
});
const gnp = (label: string) => ({
  role: 'gnp' as const,
  label: `Story__[${label}]`,
  file: file(`gnp-${label}`, `Story__[${label}].gnp`),
});
const marked = {
  role: 'marked-epub' as const,
  label: 'Story.marked',
  file: file('marked', 'Story.marked.epub'),
};
const manifest = (narrators: string[]): StalignManifest => ({
  version: 1,
  epubs: [{ original: 'Story.epub', marked: 'Sync/Story.marked.epub' }],
  audiobooks: narrators.map((n) => ({
    narrator: n,
    path: `Story [${n}].m4b`,
    kind: 'single-file',
  })),
  alignments: narrators.map((n) => ({
    originalEpub: 'Story.epub',
    markedEpub: 'Sync/Story.marked.epub',
    narrator: n,
    audioPath: `Story [${n}].m4b`,
    audioKind: 'single-file',
    syncFile: `Sync/Story__[${n}].gnp`,
  })),
});

afterEach(() => {
  resetDriveNarrationState();
  clearDriveSyncRegistry();
  vi.clearAllMocks();
});

describe('which audio editions can narrate an EPUB edition', () => {
  test('a manifest with two narrators makes both synced, in display order', () => {
    const book = makeBook({
      audio: [single('A', 'Ann'), single('B', 'Bob')],
      syncFiles: [gnp('Ann'), gnp('Bob'), marked],
    });
    const plan = planDriveNarration(book, 'E', manifest(['Bob', 'Ann']))!;
    expect(driveNarrationSource(plan)).toEqual({
      kind: 'gdrive',
      folderId: 'F',
      epubKey: 'E',
      editionKey: 'A',
      narrators: [
        { editionKey: 'A', narrator: 'Ann', synced: true },
        { editionKey: 'B', narrator: 'Bob', synced: true },
      ],
    });
  });

  test('with a manifest, an edition it does not align is unsynced', () => {
    const book = makeBook({
      audio: [single('A', 'Ann'), single('B', 'Bob')],
      syncFiles: [gnp('Ann'), gnp('Bob'), marked],
    });
    const source = driveNarrationSource(planDriveNarration(book, 'E', manifest(['Bob']))!);
    expect(source.narrators).toEqual([
      { editionKey: 'A', narrator: 'Ann', synced: false },
      { editionKey: 'B', narrator: 'Bob', synced: true },
    ]);
    // The first synced edition narrates by default.
    expect(source.editionKey).toBe('B');
  });

  test('without a manifest the conventional Sync names decide', () => {
    const book = makeBook({
      audio: [single('A', 'Ann'), single('B', 'Bob')],
      syncFiles: [gnp('Bob'), marked],
    });
    const source = driveNarrationSource(planDriveNarration(book, 'E', null)!);
    expect(source.narrators).toEqual([
      { editionKey: 'A', narrator: 'Ann', synced: false },
      { editionKey: 'B', narrator: 'Bob', synced: true },
    ]);
    expect(source.editionKey).toBe('B');
  });

  test('a gnp without the marked EPUB is not synced', () => {
    const book = makeBook({ audio: [single('A', 'Ann')], syncFiles: [gnp('Ann')] });
    const source = driveNarrationSource(planDriveNarration(book, 'E', null)!);
    expect(source.narrators).toEqual([{ editionKey: 'A', narrator: 'Ann', synced: false }]);
  });

  test('a multi-file edition is skipped', () => {
    const book = makeBook({ audio: [multi, single('A', 'Ann')] });
    const source = driveNarrationSource(planDriveNarration(book, 'E', null)!);
    expect(source.narrators.map((n) => n.editionKey)).toEqual(['A']);
    expect(planDriveNarration(makeBook({ audio: [multi] }), 'E', null)).toBeNull();
  });

  test('an unknown EPUB key has no plan', () => {
    expect(planDriveNarration(makeBook({ audio: [single('A', 'Ann')] }), 'X', null)).toBeNull();
  });

  test('the saved narrator wins, then the first synced, then the first', () => {
    const book = makeBook({
      audio: [single('A', 'Ann'), single('B', 'Bob'), single('C', 'Cy')],
      syncFiles: [gnp('Bob'), marked],
    });
    const plan = planDriveNarration(book, 'E', null)!;
    expect(driveNarrationSource(plan, 'C').editionKey).toBe('C');
    expect(driveNarrationSource(plan, 'gone').editionKey).toBe('B');
    const unsynced = planDriveNarration(makeBook({ audio: [single('A', 'Ann')] }), 'E', null)!;
    expect(driveNarrationSource(unsynced).editionKey).toBe('A');
  });
});

describe('the reader pairing', () => {
  test('an explicitly saved pairing wins and nothing is looked up', async () => {
    const saved: PairedAudiobook = {
      version: 1,
      files: [],
      chapters: [],
      mappings: [],
      createdAt: 1,
      source: { kind: 'audiobookshelf', serverId: 's', itemId: 'i', tracks: [] },
    };
    const appService = { readFile: vi.fn() };
    const result = await pairedAudiobookForReader(
      appService as never,
      { hash: 'h', driveBook: 'stub' } as never,
      saved,
      null,
    );
    expect(result).toBe(saved);
    expect(appService.readFile).not.toHaveBeenCalled();
  });

  test('a book that is not a Drive copy has no pairing', async () => {
    const appService = { readFile: vi.fn() };
    const result = await pairedAudiobookForReader(
      appService as never,
      { hash: 'h' } as never,
      undefined,
      null,
    );
    expect(result).toBeUndefined();
    expect(appService.readFile).not.toHaveBeenCalled();
  });
});

describe('driveNarrationUrl', () => {
  test('an audio name that differs from the edition file is logged without the name', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    const book = makeBook({ audio: [single('A', 'Ann')] });
    registerDriveNarrationPlan(planDriveNarration(book, 'E', null)!);
    await driveNarrationUrl('F', 'A', 'Other Story.m4b');
    expect(warn.mock.calls).toEqual([
      ['[DriveNarration] audio name differs from the edition file'],
    ]);
    warn.mockRestore();
  });
});

describe('loadDriveSync', () => {
  const HREF = 'OEBPS/Text/c1.xhtml';
  const MARKED = `<html xmlns="http://www.w3.org/1999/xhtml"><body><p><span id="c1.xhtml-s1">Alpha one.</span></p></body></html>`;
  const setup = () => {
    const book = makeBook({ audio: [single('A', 'Ann')], syncFiles: [gnp('Ann'), marked] });
    registerDriveNarrationPlan(planDriveNarration(book, 'E', null)!);
  };

  test('loads once for concurrent callers and caches the timeline', async () => {
    setup();
    const download = vi.fn(async (_fileId: string) => new Uint8Array([1]));
    stalign.parseGnp.mockResolvedValue([
      { href: HREF, id: 'c1.xhtml-s1', audio: 'Story [Ann].m4b', begin: 0, end: 2, matched: true },
    ]);
    stalign.readMarkedEpub.mockResolvedValue(new Map([[HREF, MARKED]]));

    const [first, second] = await Promise.all([
      loadDriveSync('F', 'A', download),
      loadDriveSync('F', 'A', download),
    ]);
    expect(first).toBe(true);
    expect(second).toBe(true);
    expect(download.mock.calls.map(([id]) => id).sort()).toEqual(['gnp-Ann', 'marked']);
    expect(
      getDriveSync('F', 'A')
        ?.timeline.runs(HREF)
        .map((r) => r.id),
    ).toEqual(['c1.xhtml-s1']);
    expect(await loadDriveSync('F', 'A', download)).toBe(true);
    expect(download).toHaveBeenCalledTimes(2);
  });

  test('a failure caches nothing and leaves the edition unsynced for the session', async () => {
    setup();
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    const download = vi.fn(async () => {
      throw new Error('offline');
    });
    expect(await loadDriveSync('F', 'A', download)).toBe(false);
    expect(getDriveSync('F', 'A')).toBeNull();
    expect(await loadDriveSync('F', 'A', download)).toBe(false);
    expect(download).toHaveBeenCalledTimes(1);
    expect(warn).toHaveBeenCalledTimes(1);
  });

  test('an edition without sync files loads nothing', async () => {
    registerDriveNarrationPlan(
      planDriveNarration(makeBook({ audio: [single('A', 'Ann')] }), 'E', null)!,
    );
    const download = vi.fn(async () => new Uint8Array());
    expect(await loadDriveSync('F', 'A', download)).toBe(false);
    expect(download).not.toHaveBeenCalled();
  });
});
