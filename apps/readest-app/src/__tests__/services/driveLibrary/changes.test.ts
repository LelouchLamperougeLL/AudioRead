// @vitest-environment node
import { describe, expect, test, vi } from 'vitest';
import {
  checkDriveChanges,
  DRIVE_CHANGES_PATH,
  DRIVE_SCANNER_VERSION,
  isRelevantChange,
  loadDriveChanges,
  mergeWatchSets,
  sameWatchSet,
  saveDriveChanges,
} from '@/services/driveLibrary/changes';
import { DriveApiError, type DriveApi } from '@/services/driveLibrary/driveApi';
import type { TextStore } from '@/services/driveLibrary/scanCache';
import type { DriveChange, DriveChangesFile } from '@/services/driveLibrary/types';
import { watchOf } from './driveTestUtils';

type Page = Awaited<ReturnType<DriveApi['listChanges']>>;

const memoryStore = (files: Record<string, string> = {}): TextStore => ({
  read: async (path) => files[path] ?? null,
  write: async (path, text) => {
    files[path] = text;
  },
});

/** A fake API that serves these pages in order. */
const apiOf = (...pages: Page[]) => ({
  listChanges: vi.fn(async (_pageToken: string) => pages.shift()!),
});

// 'maps' is an auxiliary folder: the scan saw it but never listed it. 'target' is a shortcut's.
const watch = watchOf(['root', 'series'], {
  root: 'Audiobooks',
  series: 'Series',
  maps: 'Maps',
  f1: 'A.epub|||',
  target: '',
});
const unrelated: DriveChange = { changeType: 'file', fileId: 'zzz', file: { parents: ['else'] } };
const relevant: DriveChange = { changeType: 'file', fileId: 'f1' };

describe('isRelevantChange', () => {
  test.each<[string, DriveChange, boolean]>([
    ['a known file', { changeType: 'file', fileId: 'f1' }, true],
    ['a removed known file', { changeType: 'file', removed: true, fileId: 'f1' }, true],
    ["a known shortcut's target", { changeType: 'file', fileId: 'target' }, true],
    ['a new file in a listed folder', { fileId: 'new', file: { parents: ['series'] } }, true],
    [
      'a new shortcut to a known file',
      { fileId: 'new', file: { parents: ['else'], shortcutDetails: { targetId: 'target' } } },
      true,
    ],
    ['a removed drive', { changeType: 'drive', removed: true }, true],
    ['an unknown file in an unknown folder', unrelated, false],
    ['a new file in an auxiliary folder', { fileId: 'new', file: { parents: ['maps'] } }, false],
    ['a changed drive', { changeType: 'drive' }, false],
    ['an unknown removed file', { changeType: 'file', removed: true, fileId: 'zzz' }, false],
  ])('%s', (_label, change, expected) => {
    expect(isRelevantChange(change, watch)).toBe(expected);
  });
});

describe('checkDriveChanges', () => {
  test('no relevant change gives unchanged with the new start token', async () => {
    const api = apiOf(
      { changes: [unrelated], nextPageToken: 'p2' },
      { changes: [unrelated], newStartPageToken: 't2' },
    );
    expect(await checkDriveChanges(api, 't1', watch)).toEqual({ kind: 'unchanged', token: 't2' });
    expect(api.listChanges.mock.calls).toEqual([['t1'], ['p2']]);
  });

  test('stops at the first relevant change', async () => {
    const api = apiOf(
      { changes: [unrelated, relevant], nextPageToken: 'p2' },
      { changes: [], newStartPageToken: 't2' },
    );
    expect(await checkDriveChanges(api, 't1', watch)).toEqual({ kind: 'changed' });
    expect(api.listChanges).toHaveBeenCalledTimes(1);
  });

  test('more than 10 pages counts as changed', async () => {
    const api = { listChanges: vi.fn(async () => ({ changes: [], nextPageToken: 'more' })) };
    expect(await checkDriveChanges(api, 't1', watch)).toEqual({ kind: 'changed' });
    expect(api.listChanges).toHaveBeenCalledTimes(10);
  });

  test('a last page without a new start token counts as changed', async () => {
    expect(await checkDriveChanges(apiOf({ changes: [] }), 't1', watch)).toEqual({
      kind: 'changed',
    });
  });

  test('a failing request rejects', async () => {
    const error = new DriveApiError(400, 'Drive changes failed (400)');
    const api = { listChanges: vi.fn().mockRejectedValue(error) };
    await expect(checkDriveChanges(api, 't1', watch)).rejects.toBe(error);
  });
});

describe('watch sets', () => {
  const items = { a: 'A', b: 'B||' };

  test('sameWatchSet compares the content, not the order', () => {
    const base = watchOf(['r', 's'], items);
    expect(sameWatchSet(base, watchOf(['r', 's'], { ...items }))).toBe(true);
    expect(sameWatchSet(base, watchOf(['s', 'r'], { b: 'B||', a: 'A' }))).toBe(true);

    expect(sameWatchSet(base, watchOf(['r', 's'], { ...items, c: '' }))).toBe(false);
    expect(sameWatchSet(base, watchOf(['r', 's'], { a: 'A', c: 'B||' }))).toBe(false);
    expect(sameWatchSet(base, watchOf(['r'], items))).toBe(false);
    expect(sameWatchSet(base, watchOf(['r', 't'], items))).toBe(false);
    expect(sameWatchSet(base, watchOf(['r', 's'], { ...items, a: 'A2' }))).toBe(false);
    expect(sameWatchSet(base, watchOf(['r', 's'], items, false))).toBe(false);
  });

  test('mergeWatchSets keeps every folder and item of both sets', () => {
    const merged = mergeWatchSets(
      watchOf(['r', 's'], { a: 'A' }, true),
      watchOf(['r', 't'], { b: 'B' }, false),
    );
    expect(sameWatchSet(merged, watchOf(['r', 's', 't'], { a: 'A', b: 'B' }, true))).toBe(true);
  });
});

describe('changes.json', () => {
  const file: DriveChangesFile = {
    version: 1,
    token: 't1',
    accountKey: 'a',
    rootKey: 'root',
    scannerVersion: DRIVE_SCANNER_VERSION,
    scannedAt: 1,
    fullScanAt: 1,
    watch,
  };

  test('saveDriveChanges, then loadDriveChanges, gives the same file', async () => {
    const store = memoryStore();
    await saveDriveChanges(store, file);
    expect(await loadDriveChanges(store)).toEqual(file);
  });

  test('a missing file, or one of another version, reads as null', async () => {
    expect(await loadDriveChanges(memoryStore())).toBeNull();
    const other = memoryStore({ [DRIVE_CHANGES_PATH]: JSON.stringify({ ...file, version: 2 }) });
    expect(await loadDriveChanges(other)).toBeNull();
  });
});
