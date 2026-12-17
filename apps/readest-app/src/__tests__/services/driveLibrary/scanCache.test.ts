// @vitest-environment node
import { describe, expect, it } from 'vitest';
import {
  SCAN_CACHE_PATH,
  cachedMp4Facts,
  loadScanCache,
  mp4StampFor,
  saveScanCache,
  withMp4Facts,
  type TextStore,
} from '@/services/driveLibrary/scanCache';
import type { DriveMediaFile, DriveScanCache } from '@/services/driveLibrary/types';

const memoryStore = (
  initial: Record<string, string> = {},
): TextStore & { files: Record<string, string> } => {
  const files = { ...initial };
  return {
    files,
    read: async (path) => files[path] ?? null,
    write: async (path, text) => {
      files[path] = text;
    },
  };
};

const cache: DriveScanCache = {
  version: 1,
  scannedAt: 1_700_000_000_000,
  scan: {
    rootId: 'root',
    rootName: 'Audiobooks',
    books: [],
    failedFolderIds: [],
    errorMessages: [],
    foldersVisited: 1,
  },
  appliedGroups: { book: 'Series' },
  mp4: {},
};

const m4b: DriveMediaFile = {
  fileId: 'm4b',
  name: 'Book.m4b',
  size: 1234,
  mimeType: 'audio/mp4',
  modifiedTime: '2026-01-01T00:00:00.000Z',
};

describe('scanCache', () => {
  it('round-trips through the store at drive-library/scan.json', async () => {
    const store = memoryStore();
    await saveScanCache(store, cache);
    expect(Object.keys(store.files).sort()).toEqual([SCAN_CACHE_PATH, `${SCAN_CACHE_PATH}.bak`]);
    expect(SCAN_CACHE_PATH).toBe('drive-library/scan.json');
    expect(await loadScanCache(store)).toEqual(cache);
  });

  it('a cut-off scan.json loads the backup and keeps the bad file', async () => {
    const store = memoryStore();
    await saveScanCache(store, cache);
    store.files[SCAN_CACHE_PATH] = '{"version":1,"sca';
    expect(await loadScanCache(store)).toEqual(cache);
    expect(store.files[`${SCAN_CACHE_PATH}.corrupt`]).toBe('{"version":1,"sca');
  });

  it('returns null for a missing, corrupt or wrong-version cache', async () => {
    expect(await loadScanCache(memoryStore())).toBeNull();
    expect(await loadScanCache(memoryStore({ [SCAN_CACHE_PATH]: '{not json' }))).toBeNull();
    expect(await loadScanCache(memoryStore({ [SCAN_CACHE_PATH]: 'null' }))).toBeNull();
    expect(
      await loadScanCache(
        memoryStore({ [SCAN_CACHE_PATH]: JSON.stringify({ ...cache, version: 2 }) }),
      ),
    ).toBeNull();
  });

  it('returns MP4 facts only while the file stamp matches', () => {
    expect(mp4StampFor(m4b)).toBe(`2026-01-01T00:00:00.000Z|1234|${m4b.md5Checksum ?? ''}`);
    expect(mp4StampFor({ ...m4b, md5Checksum: 'abc' })).toBe('2026-01-01T00:00:00.000Z|1234|abc');
    expect(mp4StampFor({ ...m4b, md5Checksum: undefined })).toBe('2026-01-01T00:00:00.000Z|1234|');
    const facts = {
      durationMs: 90_000,
      chapters: [{ index: 0, title: 'One', startMs: 0, endMs: 90_000 }],
    };
    const updated = withMp4Facts(cache, m4b, facts);
    expect(cache.mp4).toEqual({});
    expect(cachedMp4Facts(updated, m4b)).toEqual(facts);
    expect(cachedMp4Facts(updated, { ...m4b, size: 999 })).toBeNull();
    expect(
      cachedMp4Facts(updated, { ...m4b, modifiedTime: '2026-02-01T00:00:00.000Z' }),
    ).toBeNull();
    expect(cachedMp4Facts(updated, { ...m4b, md5Checksum: 'changed' })).toBeNull();
    expect(cachedMp4Facts(cache, m4b)).toBeNull();
  });
});
