import { beforeEach, describe, expect, test, vi } from 'vitest';

import type { Book } from '@/types/book';
import { DriveApiError, type DriveApi } from '@/services/driveLibrary/driveApi';
import { FileSyncError } from '@/services/sync/file/provider';
import { md5Fingerprint } from '@/utils/md5';
import { driveBookHash, driveCopyHash } from '@/utils/drive';
import { book, cacheOf, createFakeAppService, driveBook, media, scanOf } from './driveTestUtils';

const h = vi.hoisted(() => {
  const state = { settings: {} as { googleDrive?: Record<string, unknown> } };
  const store = {
    getState: () => ({
      settings: state.settings,
      setSettings: (next: typeof state.settings) => {
        state.settings = next;
      },
      saveSettings: async () => {},
    }),
  };
  return { state, store };
});

vi.mock('@/store/settingsStore', () => ({ useSettingsStore: h.store }));
vi.mock('@/services/sync/providers/gdrive/googleConnection', () => ({
  getGoogleConnectionState: vi.fn(),
  isVaultMembershipCurrent: vi.fn(),
  saveGoogleDriveSettings: vi.fn(async (patch: Record<string, unknown>) => {
    h.state.settings = {
      ...h.state.settings,
      googleDrive: { ...h.state.settings.googleDrive, ...patch },
    };
  }),
}));
vi.mock('@/services/tts/TTSSessionManager', () => ({
  ttsSessionManager: { getActiveSession: vi.fn(() => null), stopActive: vi.fn(async () => {}) },
}));
vi.mock('@/services/driveLibrary/client', () => ({ createDriveApi: vi.fn() }));
vi.mock('@/services/driveLibrary/scanner', () => ({ scanDriveLibrary: vi.fn() }));
vi.mock('@/services/driveLibrary/mp4', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/driveLibrary/mp4')>()),
  extractCoverArt: vi.fn(),
}));

import {
  getGoogleConnectionState,
  isVaultMembershipCurrent,
  saveGoogleDriveSettings,
} from '@/services/sync/providers/gdrive/googleConnection';
import { createDriveApi } from '@/services/driveLibrary/client';
import { ttsSessionManager } from '@/services/tts/TTSSessionManager';
import type { TTSSession } from '@/services/tts/TTSSessionManager';
import { scanDriveLibrary } from '@/services/driveLibrary/scanner';
import { extractCoverArt } from '@/services/driveLibrary/mp4';
import {
  applyDriveScan,
  cancelDriveScan,
  mirrorDriveProgress,
  hideDriveLibrary,
  keepPreviousSyncFiles,
  removeDriveLibrary,
  showDriveLibrary,
  syncDriveLibrary,
  _resetDriveLaunchScan,
} from '@/services/driveLibrary/library';
import type { DriveSyncFile } from '@/services/driveLibrary/types';
import {
  appTextStore,
  cachedMp4Facts,
  loadScanCache,
  saveScanCache,
  withMp4Facts,
} from '@/services/driveLibrary/scanCache';
import { saveAudioPosition, setLastEdition } from '@/services/driveLibrary/state';
import { useDriveLibraryStore } from '@/store/driveLibraryStore';
import { useLibraryStore } from '@/store/libraryStore';
import * as LibrarySvc from '@/services/libraryService';
import type { FileSystem, SaveLibraryBooksOptions } from '@/types/system';

const NOW = 1_000_000;
const PNG = new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0x0d]);
const find = (books: Book[], folderId: string) =>
  books.find((b) => b.hash === driveBookHash(folderId))!;
const stub = (folderId: string, overrides: Partial<Book> = {}) =>
  book(driveBookHash(folderId), {
    format: 'GDRIVE',
    filePath: `gdrive://${folderId}`,
    ...overrides,
  });

describe('applyDriveScan', () => {
  test('creates a grouped stub per Drive book with display names and series order', () => {
    const series = { seriesPath: ['Cosmere', 'The Stormlight Archive'], ancestorIds: ['s1', 's2'] };
    const scan = scanOf([
      driveBook('f1', 'The Way of Kings', {
        ...series,
        cover: { fileId: 'c1', thumbnailLink: 'https://lh3.googleusercontent.com/x=s220' },
      }),
      driveBook('f2', 'Words of Radiance', series),
      driveBook('f3', 'Mistborn꞉ The Final Empire', { author: 'Sanderson꞉ B' }),
    ]);
    const local = book('local1');
    const result = applyDriveScan(scan, [local], NOW);

    expect(result.books[0]).toBe(local);
    expect(find(result.books, 'f1')).toMatchObject({
      format: 'GDRIVE',
      filePath: 'gdrive://f1',
      title: 'The Way of Kings',
      author: 'Brandon Sanderson',
      groupName: 'Cosmere/The Stormlight Archive',
      groupId: md5Fingerprint('Cosmere/The Stormlight Archive'),
      createdAt: NOW,
      updatedAt: NOW,
      metadata: {
        title: 'The Way of Kings',
        author: 'Brandon Sanderson',
        series: 'The Stormlight Archive',
        seriesIndex: 1,
      },
    });
    expect(find(result.books, 'f2').metadata).toMatchObject({ seriesIndex: 2 });
    const f3 = find(result.books, 'f3');
    expect(f3).toMatchObject({ title: 'Mistborn: The Final Empire', author: 'Sanderson: B' });
    expect(f3.groupName).toBeUndefined();
    expect(f3.metadata?.series).toBeUndefined();
    expect(result.coversNeeded).toEqual([driveBookHash('f1')]);
    expect(result.appliedGroups).toEqual({
      f1: 'Cosmere/The Stormlight Archive',
      f2: 'Cosmere/The Stormlight Archive',
      f3: '',
    });
  });

  test('keeps a "/" inside a series title from adding a group level', () => {
    const scan = scanOf([
      driveBook('f1', 'Book', {
        seriesPath: ['AC/DC Tales', 'Fate∕Zero'],
        ancestorIds: ['a', 'b'],
      }),
    ]);
    const [created] = applyDriveScan(scan, [], NOW).books;
    expect(created!.groupName).toBe('AC∕DC Tales/Fate∕Zero');
    expect(created!.metadata?.series).toBe('Fate/Zero');
  });

  test('updates an existing stub in place and leaves an unchanged one alone', () => {
    const first = applyDriveScan(scanOf([driveBook('f1', 'Old'), driveBook('f2', 'Same')]), [], 10);
    const prev = cacheOf(scanOf([]), { appliedGroups: first.appliedGroups });
    const second = applyDriveScan(
      scanOf([driveBook('f1', 'New'), driveBook('f2', 'Same')]),
      first.books,
      NOW,
      prev,
    );
    expect(second.books).toHaveLength(2);
    expect(find(second.books, 'f1')).toMatchObject({
      title: 'New',
      createdAt: 10,
      updatedAt: NOW,
      metadata: { title: 'New' },
    });
    expect(find(second.books, 'f2').updatedAt).toBe(10);
  });

  test('re-applies the series group only when the Drive series path changed', () => {
    const inOld = driveBook('f1', 'B', { seriesPath: ['Old'], ancestorIds: ['s1'] });
    const created = applyDriveScan(scanOf([inOld]), [], 10);
    const regrouped = created.books.map((b) => ({
      ...b,
      groupName: 'Favourites',
      groupId: md5Fingerprint('Favourites'),
    }));
    const prev = cacheOf(scanOf([inOld]), { appliedGroups: created.appliedGroups });

    const same = applyDriveScan(scanOf([inOld]), regrouped, NOW, prev);
    expect(same.books[0]!.groupName).toBe('Favourites');

    const inNew = driveBook('f1', 'B', { seriesPath: ['New'], ancestorIds: ['s9'] });
    const moved = applyDriveScan(scanOf([inNew]), regrouped, NOW, prev);
    expect(moved.books[0]).toMatchObject({ groupName: 'New', groupId: md5Fingerprint('New') });
    expect(moved.appliedGroups).toEqual({ f1: 'New' });
  });

  describe('covers', () => {
    const image = (modifiedTime: string) => ({
      fileId: 'c1',
      modifiedTime,
      md5Checksum: 'md5-c1',
    });
    const withImage = (modifiedTime: string) =>
      scanOf([driveBook('f1', 'A', { cover: image(modifiedTime) })]);
    const m4bOnly = driveBook('f2', 'B', {
      audio: [
        {
          key: 'm2',
          type: 'single',
          label: 'N',
          tracks: [media('m2', 'B.m4b')],
          totalSize: 100,
        },
      ],
    });
    const OLD = '2026-01-01T00:00:00Z';
    const IMAGE_STAMP = `cover:c1|${OLD}|md5-c1`;
    const M4B_STAMP = `m4b:m2|${OLD}|100|md5-m2`;
    const covered = [stub('f1', { coverHash: 'h1' }), stub('f2', { coverHash: 'h2' })];
    const stamped = (coverStamps: Record<string, string>) => cacheOf(scanOf([]), { coverStamps });

    test('a replaced cover file is fetched again', () => {
      const result = applyDriveScan(
        withImage('2026-02-02T00:00:00Z'),
        covered,
        NOW,
        stamped({ f1: IMAGE_STAMP }),
      );
      expect(result.coversNeeded).toEqual([driveBookHash('f1')]);
    });

    test('an unchanged cover is not fetched again', () => {
      const result = applyDriveScan(
        scanOf([...withImage(OLD).books, m4bOnly]),
        covered,
        NOW,
        stamped({ f1: IMAGE_STAMP, f2: M4B_STAMP }),
      );
      expect(result.coversNeeded).toEqual([]);
    });

    test('the first scan after the update fetches every cover once', () => {
      const result = applyDriveScan(
        scanOf([...withImage(OLD).books, m4bOnly]),
        covered,
        NOW,
        cacheOf(scanOf([])),
      );
      expect(result.coversNeeded).toEqual([driveBookHash('f1'), driveBookHash('f2')]);
    });

    test('a book whose cover moved from M4B art to an image file is fetched again', () => {
      const result = applyDriveScan(
        withImage(OLD),
        covered,
        NOW,
        stamped({ f1: `m4b:m1|${OLD}|100|md5-m1` }),
      );
      expect(result.coversNeeded).toEqual([driveBookHash('f1')]);
    });

    test('a cover the user picked is never queued', () => {
      const picked = [stub('f1', { coverHash: 'h1', coverUpdatedAt: 5 })];
      const firstScan = applyDriveScan(withImage(OLD), picked, NOW, cacheOf(scanOf([])));
      expect(firstScan.coversNeeded).toEqual([]);
      const changed = applyDriveScan(
        withImage('2026-02-02T00:00:00Z'),
        picked,
        NOW,
        stamped({ f1: IMAGE_STAMP }),
      );
      expect(changed.coversNeeded).toEqual([]);
    });
  });

  describe('tombstones', () => {
    const prevScan = scanOf([
      driveBook('f1', 'A'),
      driveBook('f2', 'B', { seriesPath: ['S'], ancestorIds: ['s1'] }),
    ]);
    const initial = applyDriveScan(prevScan, [], 10);
    const prev = cacheOf(prevScan, { appliedGroups: initial.appliedGroups });

    test('tombstones a stub whose folder vanished and records it as scan-made', () => {
      const result = applyDriveScan(scanOf([driveBook('f1', 'A')]), initial.books, NOW, prev);
      expect(find(result.books, 'f2').deletedAt).toBe(NOW);
      expect(find(result.books, 'f1').deletedAt).toBeFalsy();
      expect(result.scanTombstones).toEqual([driveBookHash('f2')]);
    });

    test('never tombstones a stub whose folder or an ancestor failed to list', () => {
      for (const failed of ['s1', 'f2']) {
        const result = applyDriveScan(
          scanOf([driveBook('f1', 'A')], { failedFolderIds: [failed] }),
          initial.books,
          NOW,
          prev,
        );
        expect(find(result.books, 'f2').deletedAt).toBeFalsy();
        expect(result.scanTombstones).toEqual([]);
      }
    });

    test('keeps a stub the user deleted deleted', () => {
      const deleted = initial.books.map((b) =>
        b.hash === driveBookHash('f1') ? { ...b, title: 'Kept', deletedAt: 50 } : b,
      );
      const result = applyDriveScan(prevScan, deleted, NOW, prev);
      expect(find(result.books, 'f1')).toMatchObject({ deletedAt: 50, title: 'Kept' });
    });

    test('revives a tombstone the scan itself made', () => {
      const vanished = applyDriveScan(scanOf([driveBook('f1', 'A')]), initial.books, 20, prev);
      const back = applyDriveScan(
        prevScan,
        vanished.books,
        NOW,
        cacheOf(scanOf([driveBook('f1', 'A')]), {
          appliedGroups: vanished.appliedGroups,
          scanTombstones: vanished.scanTombstones,
        }),
      );
      expect(find(back.books, 'f2').deletedAt).toBeNull();
      expect(back.scanTombstones).toEqual([]);
    });
  });
});

const syncFile = (folderId: string): DriveSyncFile => ({
  role: 'manifest',
  label: 'manifest',
  file: media(`${folderId}-manifest`, 'manifest.json'),
});

describe('keepPreviousSyncFiles', () => {
  // Non-empty files of its own, so keeping them can't pass for the previous list or for [].
  const failedBook = (folderId: string) =>
    driveBook(folderId, folderId, {
      syncListingFailed: true,
      syncFiles: [syncFile(`${folderId}-own`)],
    });

  test('copies the previous files only for flagged books', () => {
    const prev = cacheOf(
      scanOf([
        driveBook('f1', 'f1', { syncFiles: [syncFile('f1')] }),
        driveBook('f2', 'f2', { syncFiles: [syncFile('f2')] }),
      ]),
    );
    const unflagged = driveBook('f2', 'f2');

    const merged = keepPreviousSyncFiles(scanOf([failedBook('f1'), unflagged]), prev);

    expect(merged.books[0]!.syncFiles).toEqual([syncFile('f1')]);
    expect(merged.books[1]).toBe(unflagged);
  });

  test('gives a flagged book with no previous scan an empty list', () => {
    const scan = scanOf([failedBook('f1')]);
    expect(keepPreviousSyncFiles(scan, null).books[0]!.syncFiles).toEqual([]);
    expect(keepPreviousSyncFiles(scan, cacheOf(scanOf([]))).books[0]!.syncFiles).toEqual([]);
  });
});

describe('Drive library service', () => {
  const CONNECTED = {
    connected: true,
    clientSource: 'built-in' as const,
    driveFile: true,
    driveReadonly: true,
    accountLabel: 'member@example.com',
    needsReconnect: false,
  };
  const api = { download: vi.fn(), readRange: vi.fn() };
  const fetchMock = vi.fn();
  let fake: ReturnType<typeof createFakeAppService>;

  beforeEach(() => {
    vi.clearAllMocks();
    _resetDriveLaunchScan();
    fake = createFakeAppService();
    useLibraryStore.getState().setDriveShelfHidden(false);
    useLibraryStore.getState().setLibrary([]);
    useDriveLibraryStore.setState({ scanning: false, foldersVisited: 0, lastOutcome: null });
    h.state.settings = { googleDrive: { library: { folderId: 'root', folderName: 'Audiobooks' } } };
    vi.mocked(getGoogleConnectionState).mockResolvedValue(CONNECTED);
    vi.mocked(isVaultMembershipCurrent).mockResolvedValue(true);
    vi.mocked(createDriveApi).mockReturnValue(api as unknown as DriveApi);
    fetchMock.mockResolvedValue({ ok: true, arrayBuffer: async () => PNG.slice().buffer });
    vi.stubGlobal('fetch', fetchMock);
  });

  const libraryState = () => h.state.settings.googleDrive?.['library'] as Record<string, unknown>;

  test('reports not-connected and needs-drive-access without scanning', async () => {
    vi.mocked(getGoogleConnectionState).mockResolvedValueOnce({ ...CONNECTED, connected: false });
    expect(await syncDriveLibrary(fake.appService)).toEqual({ status: 'not-connected' });
    vi.mocked(getGoogleConnectionState).mockResolvedValueOnce({
      ...CONNECTED,
      driveReadonly: false,
    });
    expect(await syncDriveLibrary(fake.appService)).toEqual({ status: 'needs-drive-access' });
    expect(scanDriveLibrary).not.toHaveBeenCalled();
  });

  test('a removed member keeps every Drive record and file; only the shelf is hidden', async () => {
    vi.mocked(isVaultMembershipCurrent).mockResolvedValue(false);
    const local = book('n1');
    const live = stub('f0');
    const copy = book('c1', { driveBook: driveBookHash('f0') });
    useLibraryStore.getState().setLibrary([local, live, copy]);
    fake.files.set(fake.key('n1/n1.epub', 'Books'), 'x');
    fake.files.set(fake.key(`${live.hash}/cover.png`, 'Books'), 'x');
    fake.files.set(fake.key(`${copy.hash}/copy.epub`, 'Books'), 'x');
    const files = [...fake.files.keys()];
    expect(files.length).toBeGreaterThan(0);

    const outcome = await syncDriveLibrary(fake.appService, { force: true });

    expect(outcome).toEqual({ status: 'not-member' });
    expect(useLibraryStore.getState().library).toHaveLength(3);
    expect([...fake.files.keys()]).toEqual(files);
    expect(h.state.settings.googleDrive?.['libraryHidden']).toBe('not-member');
    expect(scanDriveLibrary).not.toHaveBeenCalled();
  });

  test('a member again gets the shelf back on the next scan', async () => {
    h.state.settings.googleDrive = { ...h.state.settings.googleDrive, libraryHidden: 'not-member' };
    vi.mocked(isVaultMembershipCurrent).mockResolvedValue(true);
    vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([coveredBook()]));
    await syncDriveLibrary(fake.appService, { force: true });
    expect(h.state.settings.googleDrive?.['libraryHidden']).toBeUndefined();
  });

  test('an expired sign-in during the scan ends as needs-reconnect with a short reason', async () => {
    vi.spyOn(console, 'warn').mockImplementation(() => {});
    vi.mocked(scanDriveLibrary).mockRejectedValue(
      new FileSyncError('Google Drive sign-in expired; reconnect', 'AUTH_FAILED'),
    );
    const outcome = await syncDriveLibrary(fake.appService, { force: true });
    expect(outcome).toEqual({ status: 'needs-reconnect' });
    expect(libraryState()['lastScanError']).toBe('needs-reconnect');
  });

  test('a connection already marked needs-reconnect does not scan', async () => {
    vi.mocked(getGoogleConnectionState).mockResolvedValue({ ...CONNECTED, needsReconnect: true });
    const outcome = await syncDriveLibrary(fake.appService, { force: true });
    expect(outcome).toEqual({ status: 'needs-reconnect' });
    expect(scanDriveLibrary).not.toHaveBeenCalled();
  });

  test('a Drive error saves its kind, never the response body', async () => {
    vi.spyOn(console, 'warn').mockImplementation(() => {});
    vi.mocked(scanDriveLibrary).mockRejectedValue(
      new DriveApiError(404, 'Drive metadata failed (404)', { detail: '{"error":{"code":404}}' }),
    );
    const outcome = await syncDriveLibrary(fake.appService, { force: true });
    expect(outcome).toEqual({ status: 'error', kind: 'drive-error' });
    expect(libraryState()['lastScanError']).toBe('drive-error');
  });

  test('the scan-failed log never carries the Drive response body or the error object', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    try {
      vi.mocked(scanDriveLibrary).mockRejectedValue(
        new DriveApiError(404, 'Drive list failed (404)', {
          detail: '{"error":{"code":404,"message":"File not found: SENTINEL_FOLDER_ID."}}',
        }),
      );
      await syncDriveLibrary(fake.appService, { force: true });
      expect(warn).toHaveBeenCalled();
      expect(JSON.stringify(warn.mock.calls)).not.toContain('SENTINEL_FOLDER_ID');
      expect(warn.mock.calls.flat().some((arg) => arg instanceof DriveApiError)).toBe(false);
    } finally {
      warn.mockRestore();
    }
  });

  test('a scan with failed folders saves "partial"', async () => {
    vi.mocked(scanDriveLibrary).mockResolvedValue({
      ...scanOf([coveredBook()]),
      failedFolderIds: ['bad'],
      errorMessages: ['Drive list failed (403)'],
    });
    await syncDriveLibrary(fake.appService, { force: true });
    expect(libraryState()['lastScanError']).toBe('partial');
  });

  test('reports no-folder when no library folder is set', async () => {
    h.state.settings = { googleDrive: {} };
    expect(await syncDriveLibrary(fake.appService)).toEqual({ status: 'no-folder' });
  });

  test('ok: saves the stubs, fetches the cover without a token, writes cache and settings', async () => {
    vi.mocked(scanDriveLibrary).mockResolvedValue(
      scanOf([
        driveBook('f1', 'A', {
          cover: { fileId: 'c1', thumbnailLink: 'https://lh3.googleusercontent.com/abc=s220' },
        }),
      ]),
    );
    const outcome = await syncDriveLibrary(fake.appService, { force: true });

    expect(outcome).toEqual({ status: 'ok', books: 1, hadErrors: false });
    const created = find(useLibraryStore.getState().library, 'f1');
    expect(created).toMatchObject({
      coverHash: `cover-${created.hash}`,
      coverImageUrl: `blob:${created.hash}`,
    });
    expect(fake.files.has(fake.key(`${created.hash}/cover.png`, 'Books'))).toBe(true);
    const [url, init] = fetchMock.mock.calls[0]!;
    expect(url).toBe('https://lh3.googleusercontent.com/abc=s800');
    expect(JSON.stringify(init ?? {})).not.toContain('Bearer');
    expect(api.download).not.toHaveBeenCalled();
    expect(fake.saved.at(-1)).toEqual(useLibraryStore.getState().library);
    const cache = await loadScanCache(appTextStore(fake.appService));
    expect(cache).toMatchObject({ appliedGroups: { f1: '' }, scanTombstones: [] });
    expect(cache?.scan.books).toHaveLength(1);
    expect(libraryState()).toMatchObject({ lastScanAt: expect.any(Number) });
    expect(libraryState()['lastScanError']).toBeUndefined();
    expect(useDriveLibraryStore.getState()).toMatchObject({
      scanning: false,
      lastOutcome: outcome,
    });
  });

  test('falls back to the cover file, then to the first M4B covr', async () => {
    fetchMock.mockRejectedValue(new Error('offline'));
    api.download.mockResolvedValue(PNG);
    const m4b = media('m1', 'A.m4b', { mimeType: 'audio/mp4' });
    vi.mocked(extractCoverArt).mockImplementation(async (reader) => {
      await reader(0, 8);
      return PNG;
    });
    vi.mocked(scanDriveLibrary).mockResolvedValue(
      scanOf([
        driveBook('f1', 'A', { cover: { fileId: 'c1', thumbnailLink: 'https://lh3.x/a=s220' } }),
        driveBook('f2', 'B', {
          audio: [{ key: 'm1', type: 'single', label: 'N', tracks: [m4b], totalSize: 100 }],
        }),
      ]),
    );
    await syncDriveLibrary(fake.appService, { force: true });
    expect(api.download).toHaveBeenCalledWith('c1');
    expect(api.readRange).toHaveBeenCalledWith('m1', 0, 8);
    const library = useLibraryStore.getState().library;
    expect(find(library, 'f1').coverHash).toBeTruthy();
    expect(find(library, 'f2').coverHash).toBeTruthy();
  });

  test('a scanner throw applies nothing and records the error', async () => {
    const local = book('n1');
    useLibraryStore.getState().setLibrary([local]);
    vi.mocked(scanDriveLibrary).mockRejectedValue(new Error('Drive root unreachable'));
    const outcome = await syncDriveLibrary(fake.appService, { force: true });
    expect(outcome).toEqual({ status: 'error', kind: 'unknown' });
    expect(useLibraryStore.getState().library).toEqual([local]);
    expect(fake.saved).toEqual([]);
    expect(libraryState()).toMatchObject({ lastScanError: 'unknown' });
    expect(libraryState()['lastScanAt']).toBeUndefined();
    expect(useDriveLibraryStore.getState()).toMatchObject({
      scanning: false,
      lastOutcome: outcome,
    });
  });

  const MINUTE = 60_000;
  const scannedAgo = (ms: number) => {
    h.state.settings = {
      googleDrive: {
        library: { folderId: 'root', folderName: 'Audiobooks', lastScanAt: Date.now() - ms },
      },
    };
  };

  test('throttles automatic rescans for 30 minutes unless forced', async () => {
    vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([]));
    scannedAgo(29 * MINUTE);
    expect(await syncDriveLibrary(fake.appService)).toMatchObject({ status: 'ok' });
    expect(scanDriveLibrary).not.toHaveBeenCalled();
    await syncDriveLibrary(fake.appService, { force: true });
    expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
  });

  test('an automatic scan runs again after 30 minutes', async () => {
    vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([]));
    scannedAgo(29 * MINUTE);
    await syncDriveLibrary(fake.appService);
    expect(scanDriveLibrary).not.toHaveBeenCalled();
    scannedAgo(31 * MINUTE);
    await syncDriveLibrary(fake.appService);
    expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
  });

  test('the launch scan skips the throttle once', async () => {
    vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([]));
    scannedAgo(MINUTE);
    await syncDriveLibrary(fake.appService, { launch: true });
    expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
    expect(await syncDriveLibrary(fake.appService, { launch: true })).toMatchObject({
      status: 'ok',
    });
    expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
  });

  test('a launch call that stops at a gate does not use up the launch scan', async () => {
    vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([]));
    scannedAgo(MINUTE);
    vi.mocked(getGoogleConnectionState).mockResolvedValueOnce({ ...CONNECTED, connected: false });
    expect(await syncDriveLibrary(fake.appService, { launch: true })).toEqual({
      status: 'not-connected',
    });
    await syncDriveLibrary(fake.appService, { launch: true });
    expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
  });

  test('a launch call that finds no folder does not use up the launch scan', async () => {
    vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([]));
    h.state.settings = { googleDrive: {} };
    expect(await syncDriveLibrary(fake.appService, { launch: true })).toEqual({
      status: 'no-folder',
    });
    scannedAgo(MINUTE);
    await syncDriveLibrary(fake.appService, { launch: true });
    expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
  });

  test('a new library folder is scanned at once after an attempt on the old one', async () => {
    vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([]));
    await syncDriveLibrary(fake.appService);
    h.state.settings = { googleDrive: { library: { folderId: 'other', folderName: 'Other' } } };
    await syncDriveLibrary(fake.appService);
    expect(scanDriveLibrary).toHaveBeenCalledTimes(2);
    expect(vi.mocked(scanDriveLibrary).mock.calls[1]![1]).toBe('other');
  });

  test('a second run for a removed member saves no settings and aborts nothing', async () => {
    vi.mocked(isVaultMembershipCurrent).mockResolvedValue(false);
    await syncDriveLibrary(fake.appService);
    vi.mocked(saveGoogleDriveSettings).mockClear();
    const abort = vi.spyOn(AbortController.prototype, 'abort');
    try {
      expect(await syncDriveLibrary(fake.appService)).toEqual({ status: 'not-member' });
      expect(saveGoogleDriveSettings).not.toHaveBeenCalled();
      expect(abort).not.toHaveBeenCalled();
    } finally {
      abort.mockRestore();
    }
  });

  test('a throttled run leaves the last outcome alone', async () => {
    const failure = { status: 'error', kind: 'unknown' } as const;
    useDriveLibraryStore.getState().setLastOutcome(failure);
    scannedAgo(MINUTE);
    expect(await syncDriveLibrary(fake.appService)).toMatchObject({ status: 'ok' });
    expect(useDriveLibraryStore.getState().lastOutcome).toBe(failure);
  });

  test('an automatic run waits 30 minutes after a failed scan', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    try {
      vi.mocked(scanDriveLibrary).mockRejectedValue(new Error('Drive root unreachable'));
      await syncDriveLibrary(fake.appService);
      expect(libraryState()['lastScanAt']).toBeUndefined();
      await syncDriveLibrary(fake.appService);
      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
      vi.setSystemTime(Date.now() + 31 * MINUTE);
      await syncDriveLibrary(fake.appService);
      expect(scanDriveLibrary).toHaveBeenCalledTimes(2);
    } finally {
      vi.useRealTimers();
    }
  });

  test('is single-flight', async () => {
    let finish: (value: ReturnType<typeof scanOf>) => void = () => {};
    vi.mocked(scanDriveLibrary).mockReturnValue(new Promise((resolve) => (finish = resolve)));
    const first = syncDriveLibrary(fake.appService, { force: true });
    const second = syncDriveLibrary(fake.appService, { force: true });
    await vi.waitFor(() => expect(scanDriveLibrary).toHaveBeenCalled());
    finish(scanOf([driveBook('f1', 'A')]));
    expect(await first).toBe(await second);
    expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
  });

  const coveredBook = () =>
    driveBook('f1', 'A', { cover: { fileId: 'c1', thumbnailLink: 'https://lh3.x/a=s220' } });

  /** Holds every thumbnail fetch until the returned release() is called. */
  const holdThumbnails = () => {
    const pending: (() => void)[] = [];
    fetchMock.mockImplementation(
      () =>
        new Promise((resolve) =>
          pending.push(() => resolve({ ok: true, arrayBuffer: async () => PNG.slice().buffer })),
        ),
    );
    return () => pending.forEach((release) => release());
  };

  test.each([
    'finishes',
    'is aborted',
  ])('a scan in flight when removeDriveLibrary runs writes nothing afterwards (the scan %s)', async (ending) => {
    const local = book('n1');
    useLibraryStore.getState().setLibrary([local, stub('f0')]);
    let finish = () => {};
    vi.mocked(scanDriveLibrary).mockImplementation(
      (_api, _root, opts) =>
        new Promise((resolve, reject) => {
          finish = () =>
            ending === 'finishes' ? resolve(scanOf([coveredBook()])) : reject(opts?.signal?.reason);
        }),
    );
    const outcome = syncDriveLibrary(fake.appService, { force: true });
    await vi.waitFor(() => expect(scanDriveLibrary).toHaveBeenCalled());

    await removeDriveLibrary(fake.appService);
    const saves = fake.saved.length;
    const scanAborted = vi.mocked(scanDriveLibrary).mock.calls[0]![2]?.signal?.aborted;
    finish();
    const result = await outcome;

    expect(useLibraryStore.getState().library).toEqual([local]);
    expect(fake.saved).toHaveLength(saves);
    expect([...fake.files.keys()]).toEqual([]);
    expect(libraryState()['lastScanAt']).toBeUndefined();
    expect(libraryState()['lastScanError']).toBeUndefined();
    expect(result).toEqual({ status: 'cancelled' });
    expect(scanAborted).toBe(true);
  });

  test('removal while covers download writes no cover, library or scan cache', async () => {
    const release = holdThumbnails();
    vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([coveredBook()]));
    const outcome = syncDriveLibrary(fake.appService, { force: true });
    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalled());

    await removeDriveLibrary(fake.appService);
    const saves = fake.saved.length;
    release();
    const result = await outcome;

    expect(useLibraryStore.getState().library).toEqual([]);
    expect(fake.saved).toHaveLength(saves);
    expect([...fake.files.keys()]).toEqual([]);
    expect(libraryState()['lastScanAt']).toBeUndefined();
    expect(result).toEqual({ status: 'cancelled' });
  });

  test('a hide during the covers writes nothing afterwards', async () => {
    const release = holdThumbnails();
    vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([coveredBook()]));
    const outcome = syncDriveLibrary(fake.appService, { force: true });
    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalled());

    await hideDriveLibrary('disconnected');
    const saves = fake.saved.length;
    const files = [...fake.files];
    release();

    expect(await outcome).toEqual({ status: 'cancelled' });
    expect(fake.saved).toHaveLength(saves);
    expect([...fake.files]).toEqual(files);
    expect(libraryState()['lastScanAt']).toBeUndefined();
  });

  test('a hide while the shelf is being saved writes no scan cache', async () => {
    fake.appService.saveLibraryBooks = () => hideDriveLibrary('disconnected');
    vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([coveredBook()]));

    expect(await syncDriveLibrary(fake.appService, { force: true })).toEqual({
      status: 'cancelled',
    });

    expect([...fake.files.keys()]).toEqual([]);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  test('a cancel during the covers keeps the cache in step with the shelf', async () => {
    const store = appTextStore(fake.appService);
    const vanished = driveBook('f0', 'Gone');
    useLibraryStore.getState().setLibrary([stub('f0')]);
    await saveScanCache(store, cacheOf(scanOf([vanished])));
    const release = holdThumbnails();
    vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([coveredBook()]));
    const outcome = syncDriveLibrary(fake.appService, { force: true });
    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalled());

    cancelDriveScan();
    release();

    expect(await outcome).toEqual({ status: 'cancelled' });
    expect(find(useLibraryStore.getState().library, 'f0').deletedAt).toBeTruthy();
    const cache = (await loadScanCache(store))!;
    expect(cache.scanTombstones).toEqual([driveBookHash('f0')]);
    expect(cache.scan.books.map((b) => b.folderId)).toEqual(['f1']);
    expect(libraryState()['lastScanAt']).toBeUndefined();

    // The vanished book's folder returns: the next scan brings the book back.
    vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([vanished]));
    await syncDriveLibrary(fake.appService, { force: true });
    expect(find(useLibraryStore.getState().library, 'f0').deletedAt).toBeNull();
  });

  const OLD_STAMP = 'cover:c1|2026-01-01T00:00:00Z|md5-old';
  const NEW_STAMP = 'cover:c1|2026-02-02T00:00:00Z|md5-new';
  const NEW_PNG = new Uint8Array([...PNG, 1]);
  const coverKey = () => fake.key(`${driveBookHash('f1')}/cover.png`, 'Books');
  const coverBytes = () => new Uint8Array(fake.files.get(coverKey()) as ArrayBuffer);
  const savedStamp = async () =>
    (await loadScanCache(appTextStore(fake.appService)))?.coverStamps?.['f1'];

  const M4B_ART = new Uint8Array([...PNG, 2]);
  const withM4b = {
    audio: [
      {
        key: 'm1',
        type: 'single' as const,
        label: 'N',
        tracks: [media('m1', 'A.m4b')],
        totalSize: 100,
      },
    ],
  };

  /** A shelf that already has the old cover, and a Drive cover file replaced since. */
  const seedReplacedCover = async (
    coverStamps?: Record<string, string>,
    extra: Parameters<typeof driveBook>[2] = {},
  ) => {
    useLibraryStore.getState().setLibrary([stub('f1', { coverHash: 'old' })]);
    fake.files.set(coverKey(), new Uint8Array([1, 2, 3]).buffer);
    await saveScanCache(appTextStore(fake.appService), cacheOf(scanOf([]), { coverStamps }));
    vi.mocked(scanDriveLibrary).mockResolvedValue(
      scanOf([
        driveBook('f1', 'A', {
          cover: {
            fileId: 'c1',
            thumbnailLink: 'https://lh3.x/a=s220',
            modifiedTime: '2026-02-02T00:00:00Z',
            md5Checksum: 'md5-new',
          },
          ...extra,
        }),
      ]),
    );
  };

  test('a refetched cover overwrites cover.png and records its stamp', async () => {
    await seedReplacedCover();
    fetchMock.mockResolvedValue({ ok: true, arrayBuffer: async () => NEW_PNG.slice().buffer });

    await syncDriveLibrary(fake.appService, { force: true });

    expect(coverBytes()).toEqual(NEW_PNG);
    expect(await savedStamp()).toBe(NEW_STAMP);
  });

  test('a replaced cover is fetched from its file, not its thumbnail', async () => {
    await seedReplacedCover({ f1: OLD_STAMP });
    api.download.mockResolvedValue(NEW_PNG);

    await syncDriveLibrary(fake.appService, { force: true });

    expect(fetchMock).not.toHaveBeenCalled();
    expect(api.download).toHaveBeenCalledWith('c1');
    expect(coverBytes()).toEqual(NEW_PNG);
    expect(await savedStamp()).toBe(NEW_STAMP);
  });

  test('a failed cover fetch keeps the old stamp', async () => {
    await seedReplacedCover({ f1: OLD_STAMP });
    api.download.mockRejectedValue(new Error('offline'));

    await syncDriveLibrary(fake.appService, { force: true });

    expect(coverBytes()).toEqual(new Uint8Array([1, 2, 3]));
    expect(await savedStamp()).toBe(OLD_STAMP);
  });

  test('a cancel during the covers keeps the old stamp, so the next scan fetches the cover', async () => {
    await seedReplacedCover({ f1: OLD_STAMP });
    let release = () => {};
    api.download.mockReturnValueOnce(
      new Promise((resolve) => {
        release = () => resolve(NEW_PNG);
      }),
    );
    const outcome = syncDriveLibrary(fake.appService, { force: true });
    await vi.waitFor(() => expect(api.download).toHaveBeenCalled());

    cancelDriveScan();
    release();

    expect(await outcome).toEqual({ status: 'cancelled' });
    const cache = await loadScanCache(appTextStore(fake.appService));
    expect(cache?.scan.books.map((b) => b.folderId)).toEqual(['f1']);
    expect(cache?.coverStamps).toEqual({ f1: OLD_STAMP });

    api.download.mockResolvedValue(NEW_PNG);
    await syncDriveLibrary(fake.appService, { force: true });
    expect(coverBytes()).toEqual(NEW_PNG);
    expect(await savedStamp()).toBe(NEW_STAMP);
  });

  test('M4B art never takes the place of a cover the stub already has', async () => {
    await seedReplacedCover({ f1: OLD_STAMP }, withM4b);
    api.download.mockRejectedValue(new Error('offline'));
    vi.mocked(extractCoverArt).mockResolvedValue(M4B_ART);

    await syncDriveLibrary(fake.appService, { force: true });

    expect(extractCoverArt).not.toHaveBeenCalled();
    expect(coverBytes()).toEqual(new Uint8Array([1, 2, 3]));
    expect(await savedStamp()).toBe(OLD_STAMP);
  });

  test('M4B art stands in for a missing cover, unstamped, until the image can be fetched', async () => {
    // A stamp left over from a cover the stub no longer has must not survive the stand-in.
    await seedReplacedCover({ f1: NEW_STAMP }, withM4b);
    useLibraryStore.getState().setLibrary([stub('f1')]);
    fake.files.delete(coverKey());
    fetchMock.mockRejectedValue(new Error('offline'));
    api.download.mockRejectedValue(new Error('offline'));
    vi.mocked(extractCoverArt).mockResolvedValue(M4B_ART);

    await syncDriveLibrary(fake.appService, { force: true });

    expect(coverBytes()).toEqual(M4B_ART);
    expect(find(useLibraryStore.getState().library, 'f1').coverHash).toBeTruthy();
    expect(await savedStamp()).toBeUndefined();

    api.download.mockResolvedValue(NEW_PNG);
    await syncDriveLibrary(fake.appService, { force: true });

    expect(coverBytes()).toEqual(NEW_PNG);
    expect(await savedStamp()).toBe(NEW_STAMP);
  });

  test('a scan cancelled after saving a stand-in still lets the next scan fetch the image', async () => {
    await seedReplacedCover({ f1: NEW_STAMP }, withM4b);
    useLibraryStore.getState().setLibrary([stub('f1')]);
    fake.files.delete(coverKey());
    fetchMock.mockRejectedValue(new Error('offline'));
    api.download.mockRejectedValue(new Error('offline'));
    vi.mocked(extractCoverArt).mockResolvedValue(M4B_ART);
    const { saveLibraryBooks } = fake.appService;
    fake.appService.saveLibraryBooks = async (books) => {
      // The save of the covers, not the shelf's: the scan stops before its second cache save.
      if (find(books, 'f1').coverHash) cancelDriveScan();
    };

    expect(await syncDriveLibrary(fake.appService, { force: true })).toEqual({
      status: 'cancelled',
    });
    expect(coverBytes()).toEqual(M4B_ART);
    expect(find(useLibraryStore.getState().library, 'f1').coverHash).toBeTruthy();

    fake.appService.saveLibraryBooks = saveLibraryBooks;
    api.download.mockResolvedValue(NEW_PNG);
    await syncDriveLibrary(fake.appService, { force: true });

    expect(coverBytes()).toEqual(NEW_PNG);
    expect(await savedStamp()).toBe(NEW_STAMP);
  });

  test('a cover picked while the covers download is not overwritten', async () => {
    await seedReplacedCover();
    const release = holdThumbnails();
    const outcome = syncDriveLibrary(fake.appService, { force: true });
    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalled());

    // Book Details writes the picked image, then stamps the stub.
    fake.files.set(coverKey(), new Uint8Array([9]).buffer);
    useLibraryStore.getState().setLibrary([stub('f1', { coverHash: 'picked', coverUpdatedAt: 5 })]);
    release();
    await outcome;

    expect(coverBytes()).toEqual(new Uint8Array([9]));
    expect(find(useLibraryStore.getState().library, 'f1').coverHash).toBe('picked');
  });

  test('a cover picked after its fetch, before the save, keeps its cover fields', async () => {
    await seedReplacedCover();
    // Book Details saves a pick while other books' covers are still downloading.
    fake.appService.generateCoverImageUrl = async () => {
      useLibraryStore
        .getState()
        .setLibrary([stub('f1', { coverHash: 'picked', coverUpdatedAt: 5 })]);
      return 'blob:fetched';
    };

    await syncDriveLibrary(fake.appService, { force: true });

    expect(find(useLibraryStore.getState().library, 'f1').coverHash).toBe('picked');
  });

  test('a book in a folder that failed to list keeps its cover stamp', async () => {
    useLibraryStore.getState().setLibrary([stub('f1'), stub('f2')]);
    const both = scanOf([driveBook('f1', 'A'), driveBook('f2', 'B')]);
    await saveScanCache(
      appTextStore(fake.appService),
      cacheOf(both, { coverStamps: { f1: OLD_STAMP, f2: 'cover:gone||' } }),
    );
    // f1 is out of reach; f2 has vanished.
    vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([], { failedFolderIds: ['f1'] }));

    await syncDriveLibrary(fake.appService, { force: true });

    const cache = await loadScanCache(appTextStore(fake.appService));
    expect(cache?.coverStamps).toEqual({ f1: OLD_STAMP });
  });

  test('keeps the MP4 facts the player cached while the scan was running', async () => {
    const store = appTextStore(fake.appService);
    const early = media('m0', 'Early.m4b');
    const late = media('m1', 'Late.m4b');
    await saveScanCache(store, withMp4Facts(cacheOf(scanOf([])), early, { durationMs: 1000 }));
    const release = holdThumbnails();
    vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([coveredBook()]));
    const outcome = syncDriveLibrary(fake.appService, { force: true });
    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalled());

    // The player opens an audiobook mid-scan and caches what it read.
    const current = (await loadScanCache(store))!;
    await saveScanCache(store, withMp4Facts(current, late, { durationMs: 2000 }));
    release();
    await outcome;

    const cache = (await loadScanCache(store))!;
    expect(cache.scan.books.map((b) => b.folderId)).toEqual(['f1']);
    expect(cachedMp4Facts(cache, early)).toEqual({ durationMs: 1000 });
    expect(cachedMp4Facts(cache, late)).toEqual({ durationMs: 2000 });
  });

  test('a cancel during the covers keeps the MP4 facts cached while the shelf was saved', async () => {
    const store = appTextStore(fake.appService);
    const file = media('m1', 'A.m4b');
    await saveScanCache(store, cacheOf(scanOf([])));
    fake.appService.saveLibraryBooks = async () => {
      const current = (await loadScanCache(store))!;
      await saveScanCache(store, withMp4Facts(current, file, { durationMs: 2000 }));
    };
    const release = holdThumbnails();
    vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([coveredBook()]));
    const outcome = syncDriveLibrary(fake.appService, { force: true });
    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalled());

    cancelDriveScan();
    release();
    await outcome;

    const cache = (await loadScanCache(store))!;
    expect(cache.scan.books.map((b) => b.folderId)).toEqual(['f1']);
    expect(cachedMp4Facts(cache, file)).toEqual({ durationMs: 2000 });
  });

  test('a scan with a failed Sync listing keeps the narration files in the saved cache', async () => {
    const store = appTextStore(fake.appService);
    const syncFiles = [syncFile('f1')];
    await saveScanCache(store, cacheOf(scanOf([driveBook('f1', 'One', { syncFiles })])));
    vi.mocked(scanDriveLibrary).mockResolvedValue(
      scanOf([driveBook('f1', 'One', { syncListingFailed: true })], {
        failedFolderIds: ['sync-f1'],
      }),
    );

    await syncDriveLibrary(fake.appService, { force: true });

    expect((await loadScanCache(store))!.scan.books[0]!.syncFiles).toEqual(syncFiles);
  });

  test('mirrorDriveProgress copies the last edition progress onto each stub', async () => {
    const epubStub = stub('fa');
    const audioStub = stub('fb');
    const copy = book(driveCopyHash('fa-epub'), {
      driveBook: epubStub.hash,
      progress: [5, 100],
      readingStatus: 'reading',
    });
    useLibraryStore.getState().setLibrary([epubStub, audioStub, copy]);
    await setLastEdition(fake.appService, epubStub.hash, { kind: 'epub', key: 'fa-epub' });
    await setLastEdition(fake.appService, audioStub.hash, { kind: 'audio', key: 'm1' });
    await saveAudioPosition(fake.appService, audioStub.hash, 'm1', {
      positionSec: 600.4,
      durationSec: 3600,
    });

    await mirrorDriveProgress(fake.appService);
    const library = useLibraryStore.getState().library;
    expect(find(library, 'fa')).toMatchObject({ progress: [5, 100], readingStatus: 'reading' });
    expect(find(library, 'fb')).toMatchObject({ progress: [600, 3600], duration: 3600 });
    expect(fake.saved).toHaveLength(1);
  });

  test('removeDriveLibrary hard-removes Drive stubs, copies, their folders, cache and state', async () => {
    const local = book('n1');
    const live = stub('f1');
    const tomb = stub('f2', { deletedAt: 5 });
    const copy = book(driveCopyHash('e1'), { driveBook: live.hash });
    useLibraryStore.getState().setLibrary([local, live, tomb, copy]);
    fake.files.set(fake.key('n1/n1.epub', 'Books'), 'x');
    fake.files.set(fake.key(`${live.hash}/cover.png`, 'Books'), 'x');
    fake.files.set(fake.key(`${copy.hash}/copy.epub`, 'Books'), 'x');
    await saveScanCache(appTextStore(fake.appService), cacheOf(scanOf([])));
    await setLastEdition(fake.appService, live.hash, { kind: 'epub', key: 'e1' });
    fake.files.set(fake.key('drive-library/scan.json.corrupt', 'Settings'), '{');
    fake.files.set(fake.key('drive-library/state.json.corrupt', 'Settings'), '{');

    await removeDriveLibrary(fake.appService);
    expect(useLibraryStore.getState().library.map((b) => b.hash)).toEqual(['n1']);
    expect(fake.saved.at(-1)?.map((b) => b.hash)).toEqual(['n1']);
    expect([...fake.files.keys()]).toEqual([fake.key('n1/n1.epub', 'Books')]);
  });

  test.each([
    ['stops a Drive session', driveBookHash('f1'), 1],
    ['leaves the session of another book playing', 'n1', 0],
  ])('removeDriveLibrary %s', async (_label, bookHash, stops) => {
    useLibraryStore.getState().setLibrary([book('n1'), stub('f1')]);
    vi.mocked(ttsSessionManager.getActiveSession).mockReturnValue({ bookHash } as TTSSession);

    await removeDriveLibrary(fake.appService);

    expect(ttsSessionManager.stopActive).toHaveBeenCalledTimes(stops);
    if (stops) expect(ttsSessionManager.stopActive).toHaveBeenCalledWith('deleted');
  });

  test('removeDriveLibrary drops every Drive row from library.json and keeps the other books', async () => {
    // library.json goes through the real libraryService (merge floor) over an in-memory disk.
    const disk = new Map<string, string | ArrayBuffer>();
    const fs = {
      readFile: async (path: string) => {
        const value = disk.get(path);
        if (value === undefined) throw new Error(`not found: ${path}`);
        return value;
      },
      writeFile: async (path: string, _base: string, content: string | ArrayBuffer) => {
        disk.set(path, content);
      },
    } as unknown as FileSystem;
    fake.appService.saveLibraryBooks = (books: Book[], options?: SaveLibraryBooksOptions) =>
      LibrarySvc.saveLibraryBooks(fs, books, options);
    const onDisk = async () =>
      (JSON.parse(disk.get('library.json') as string) as Book[]).map((b) => b.hash).sort();
    const local = book('n1');
    const live = stub('f1');
    const tomb = stub('f2', { deletedAt: 5 });
    const copy = book(driveCopyHash('e1'), { driveBook: live.hash });
    // 'n2' is on disk but missing from the in-memory library: the floor must keep it.
    await fake.appService.saveLibraryBooks([local, book('n2'), live, tomb, copy]);
    useLibraryStore.getState().setLibrary([local, live, tomb, copy]);

    await removeDriveLibrary(fake.appService);

    expect(await onDisk()).toEqual(['n1', 'n2']);
  });

  test('hideDriveLibrary keeps every Drive record and file and hides the shelf', async () => {
    const local = book('n1');
    const live = stub('f0');
    const copy = book('c1', { driveBook: driveBookHash('f0') });
    useLibraryStore.getState().setLibrary([local, live, copy]);
    fake.files.set(fake.key('n1/n1.epub', 'Books'), 'x');
    fake.files.set(fake.key(`${live.hash}/cover.png`, 'Books'), 'x');
    fake.files.set(fake.key(`${copy.hash}/copy.epub`, 'Books'), 'x');
    await saveScanCache(appTextStore(fake.appService), cacheOf(scanOf([])));
    await setLastEdition(fake.appService, live.hash, { kind: 'epub', key: 'e1' });
    const files = [...fake.files.keys()];
    expect(files.length).toBeGreaterThan(0);
    const saves = fake.saved.length;

    await hideDriveLibrary('disconnected');

    expect(useLibraryStore.getState().library.map((b) => b.hash)).toEqual(['n1', live.hash, 'c1']);
    expect([...fake.files.keys()]).toEqual(files);
    expect(fake.saved).toHaveLength(saves);
    expect(h.state.settings.googleDrive?.['libraryHidden']).toBe('disconnected');
    expect(useLibraryStore.getState().visibleLibrary.map((b) => b.hash)).toEqual(['n1']);
  });

  test.each([
    'finishes',
    'is aborted',
  ])('a scan in flight when hideDriveLibrary runs writes nothing afterwards (the scan %s)', async (ending) => {
    const local = book('n1');
    useLibraryStore.getState().setLibrary([local, stub('f0')]);
    let finish = () => {};
    vi.mocked(scanDriveLibrary).mockImplementation(
      (_api, _root, opts) =>
        new Promise((resolve, reject) => {
          finish = () =>
            ending === 'finishes' ? resolve(scanOf([coveredBook()])) : reject(opts?.signal?.reason);
        }),
    );
    const outcome = syncDriveLibrary(fake.appService, { force: true });
    await vi.waitFor(() => expect(scanDriveLibrary).toHaveBeenCalled());

    await hideDriveLibrary('not-member');
    const saves = fake.saved.length;
    const scanAborted = vi.mocked(scanDriveLibrary).mock.calls[0]![2]?.signal?.aborted;
    finish();
    const result = await outcome;

    expect(useLibraryStore.getState().library.map((b) => b.hash)).toEqual(['n1', stub('f0').hash]);
    expect(fake.saved).toHaveLength(saves);
    expect([...fake.files.keys()]).toEqual([]);
    expect(libraryState()['lastScanAt']).toBeUndefined();
    expect(libraryState()['lastScanError']).toBeUndefined();
    expect(result).toEqual({ status: 'cancelled' });
    expect(scanAborted).toBe(true);
  });

  test.each([
    ['stops a Drive session', driveBookHash('f1'), 1],
    ['leaves the session of another book playing', 'n1', 0],
  ])('hideDriveLibrary %s', async (_label, bookHash, stops) => {
    useLibraryStore.getState().setLibrary([book('n1'), stub('f1')]);
    vi.mocked(ttsSessionManager.getActiveSession).mockReturnValue({ bookHash } as TTSSession);

    await hideDriveLibrary('disconnected');

    expect(ttsSessionManager.stopActive).toHaveBeenCalledTimes(stops);
    if (stops) expect(ttsSessionManager.stopActive).toHaveBeenCalledWith('deleted');
  });

  test.each([
    ['a disconnect', () => hideDriveLibrary('disconnected')],
    ['removeDriveLibrary', () => removeDriveLibrary(fake.appService)],
  ])('%s clears the last outcome, so no old failure stays on screen', async (_label, run) => {
    useDriveLibraryStore.getState().setLastOutcome({ status: 'needs-reconnect' });

    await run();

    expect(useDriveLibraryStore.getState().lastOutcome).toBeNull();
  });

  test('showDriveLibrary clears the hidden flag', async () => {
    useLibraryStore.getState().setLibrary([book('n1'), stub('f0')]);
    await hideDriveLibrary('not-member');
    await showDriveLibrary();
    expect(h.state.settings.googleDrive?.['libraryHidden']).toBeUndefined();
    expect(useLibraryStore.getState().visibleLibrary).toHaveLength(2);
  });

  test('showDriveLibrary does nothing when the shelf is not hidden', async () => {
    const { saveGoogleDriveSettings } = await import(
      '@/services/sync/providers/gdrive/googleConnection'
    );
    await showDriveLibrary();
    expect(saveGoogleDriveSettings).not.toHaveBeenCalled();
  });
});
