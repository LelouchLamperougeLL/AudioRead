import { beforeEach, describe, expect, test, vi } from 'vitest';

import type { Book } from '@/types/book';
import { DriveApiError, type DriveApi } from '@/services/driveLibrary/driveApi';
import { FileSyncError } from '@/services/sync/file/provider';
import { md5Fingerprint } from '@/utils/md5';
import { driveBookHash, driveCopyHash } from '@/utils/drive';
import {
  book,
  cacheOf,
  createFakeAppService,
  driveBook,
  media,
  scanOf,
  watchOf,
} from './driveTestUtils';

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
import {
  DRIVE_CHANGES_PATH,
  DRIVE_SCANNER_VERSION,
  loadDriveChanges,
  saveDriveChanges,
} from '@/services/driveLibrary/changes';
import type { DriveChangesFile, DriveSyncFile } from '@/services/driveLibrary/types';
import {
  appTextStore,
  cachedMp4Facts,
  DRIVE_LIBRARY_BASE_DIR,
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
  const api = {
    download: vi.fn(),
    readRange: vi.fn(),
    getStartPageToken: vi.fn(async () => 'start-1'),
    listChanges: vi.fn(),
  };
  const fetchMock = vi.fn();
  let fake: ReturnType<typeof createFakeAppService>;

  beforeEach(() => {
    vi.clearAllMocks();
    api.listChanges.mockReset();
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

    // changes.json was there first: its token is cleared before the shelf changes.
    expect([...fake.files.keys()].filter((k) => !k.includes(DRIVE_CHANGES_PATH))).toEqual([]);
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

  /** A stub with no cover and this previous stamp, whose image can't be fetched: only M4B art can. */
  const seedStandIn = async (previousStamp: string) => {
    await seedReplacedCover({ f1: previousStamp }, withM4b);
    useLibraryStore.getState().setLibrary([stub('f1')]);
    fake.files.delete(coverKey());
    fetchMock.mockRejectedValue(new Error('offline'));
    api.download.mockRejectedValue(new Error('offline'));
    vi.mocked(extractCoverArt).mockResolvedValue(M4B_ART);
  };

  test('M4B art stands in for a missing cover, unstamped, until the image can be fetched', async () => {
    // A stamp left over from a cover the stub no longer has must not survive the stand-in.
    await seedStandIn(NEW_STAMP);

    await syncDriveLibrary(fake.appService, { force: true });

    expect(coverBytes()).toEqual(M4B_ART);
    expect(find(useLibraryStore.getState().library, 'f1').coverHash).toBeTruthy();
    expect(await savedStamp()).toBeUndefined();

    api.download.mockResolvedValue(NEW_PNG);
    await syncDriveLibrary(fake.appService, { force: true });

    expect(coverBytes()).toEqual(NEW_PNG);
    expect(await savedStamp()).toBe(NEW_STAMP);
  });

  test('a stand-in for a replaced image keeps the old stamp, so its thumbnail stays unused', async () => {
    await seedStandIn(OLD_STAMP);

    expect(await syncDriveLibrary(fake.appService, { force: true })).toMatchObject({
      status: 'ok',
    });

    expect(coverBytes()).toEqual(M4B_ART);
    expect(await savedStamp()).toBe(OLD_STAMP);

    // Drive still serves the thumbnail of the old image.
    fetchMock.mockClear();
    fetchMock.mockResolvedValue({ ok: true, arrayBuffer: async () => PNG.slice().buffer });
    api.download.mockClear();
    api.download.mockResolvedValue(NEW_PNG);
    await syncDriveLibrary(fake.appService, { force: true });

    expect(coverBytes()).toEqual(NEW_PNG);
    expect(fetchMock).not.toHaveBeenCalled();
    expect(api.download).toHaveBeenCalledWith('c1');
    expect(await savedStamp()).toBe(NEW_STAMP);
  });

  /** A stub with no cover and this previous stamp gets a stand-in from a scan then cancelled. */
  const cancelAfterStandIn = async (previousStamp: string) => {
    await seedStandIn(previousStamp);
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
  };

  test('a scan cancelled after saving a stand-in still lets the next scan fetch the image', async () => {
    await cancelAfterStandIn(NEW_STAMP);

    api.download.mockResolvedValue(NEW_PNG);
    await syncDriveLibrary(fake.appService, { force: true });

    expect(coverBytes()).toEqual(NEW_PNG);
    expect(await savedStamp()).toBe(NEW_STAMP);
  });

  test('a scan cancelled after a stand-in for a replaced image leaves its thumbnail unused', async () => {
    await cancelAfterStandIn(OLD_STAMP);

    // Drive still serves the thumbnail of the old image.
    fetchMock.mockClear();
    fetchMock.mockResolvedValue({ ok: true, arrayBuffer: async () => PNG.slice().buffer });
    api.download.mockClear();
    api.download.mockResolvedValue(NEW_PNG);
    await syncDriveLibrary(fake.appService, { force: true });

    expect(coverBytes()).toEqual(NEW_PNG);
    expect(fetchMock).not.toHaveBeenCalled();
    expect(api.download).toHaveBeenCalledWith('c1');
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

  describe('the changes check', () => {
    const DAY = 24 * 60 * MINUTE;
    const NOTHING = { changes: [], newStartPageToken: 't2' };
    const RELEVANT = {
      changes: [{ changeType: 'file', fileId: 'new', file: { parents: ['root'] } }],
      newStartPageToken: 't2',
    };
    const MISSED = '[drive-library] the changes list missed a change; full scans from now on';
    const oldBook = driveBook('f0', 'Old');

    const storedChanges = () => loadDriveChanges(appTextStore(fake.appService));

    /** A library scanned before, with a token to check from and an automatic run due. */
    const seedChanges = async (
      overrides: Partial<DriveChangesFile> = {},
    ): Promise<DriveChangesFile> => {
      const store = appTextStore(fake.appService);
      await saveScanCache(store, cacheOf(scanOf([oldBook]), { scannedAt: 5 }));
      const file: DriveChangesFile = {
        version: 1,
        token: 't1',
        accountKey: md5Fingerprint('member@example.com'),
        rootKey: 'root',
        scannerVersion: DRIVE_SCANNER_VERSION,
        scannedAt: 5,
        fullScanAt: Date.now(),
        watch: watchOf(['root']),
        ...overrides,
      };
      await saveDriveChanges(store, file);
      useLibraryStore.getState().setLibrary([book('n1'), stub('f0')]);
      vi.mocked(scanDriveLibrary).mockResolvedValue(
        scanOf([oldBook], { watch: watchOf(['root']) }),
      );
      scannedAgo(31 * MINUTE);
      return file;
    };

    /** As after a restart half an hour later. */
    const laterAutomaticRun = () => {
      _resetDriveLaunchScan();
      scannedAgo(31 * MINUTE);
      return syncDriveLibrary(fake.appService);
    };

    /** Runs `before(n)` ahead of the nth write of changes.json itself (not its backup). */
    const onChangesWrite = (before: (n: number) => Promise<void>) => {
      const { writeFile } = fake.appService;
      let n = 0;
      fake.appService.writeFile = async (path, base, content) => {
        if (path === DRIVE_CHANGES_PATH) await before(++n);
        await writeFile(path, base, content);
      };
    };

    /** Holds the next call of the mock until the returned function gives it a value. */
    const hold = <T>(mock: { mockReturnValueOnce: (value: Promise<T>) => unknown }) => {
      let release: (value: T) => void = () => {};
      mock.mockReturnValueOnce(new Promise<T>((resolve) => (release = resolve)));
      return (value: T) => release(value);
    };

    const replaceFolder = () => {
      h.state.settings = { googleDrive: { library: { folderId: 'other', folderName: 'Other' } } };
    };

    test("an automatic run with no relevant change doesn't scan", async () => {
      const file = await seedChanges();
      api.listChanges.mockResolvedValue(NOTHING);
      const scanning: boolean[] = [];
      const unsubscribe = useDriveLibraryStore.subscribe((s) => scanning.push(s.scanning));
      const before = Date.now();

      const outcome = await syncDriveLibrary(fake.appService);
      unsubscribe();

      expect(outcome).toEqual({ status: 'ok', books: 1, hadErrors: false });
      expect(useDriveLibraryStore.getState().lastOutcome).toBe(outcome);
      expect(api.listChanges.mock.calls).toEqual([['t1']]);
      expect(scanDriveLibrary).not.toHaveBeenCalled();
      expect(scanning).not.toContain(true);
      expect(await storedChanges()).toEqual({ ...file, token: 't2' });
      expect(libraryState()['lastScanAt']).toBeGreaterThanOrEqual(before);
      expect(fake.saved).toEqual([]);
    });

    test('a launch run checks instead of scanning', async () => {
      await seedChanges();
      scannedAgo(MINUTE);
      api.listChanges.mockResolvedValue(NOTHING);
      expect(await syncDriveLibrary(fake.appService, { launch: true })).toMatchObject({
        status: 'ok',
      });
      expect(api.listChanges).toHaveBeenCalledTimes(1);
      expect(scanDriveLibrary).not.toHaveBeenCalled();
    });

    test('a relevant change runs the full scan and stores the token read before it', async () => {
      await seedChanges();
      api.listChanges.mockResolvedValue(RELEVANT);
      const watch = watchOf(['root'], { new: 'New' });
      vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([oldBook], { watch }));
      const before = Date.now();

      await syncDriveLibrary(fake.appService);

      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
      expect(api.getStartPageToken.mock.invocationCallOrder[0]!).toBeLessThan(
        vi.mocked(scanDriveLibrary).mock.invocationCallOrder[0]!,
      );
      const cache = (await loadScanCache(appTextStore(fake.appService)))!;
      const stored = (await storedChanges())!;
      expect(stored).toMatchObject({ token: 'start-1', scannedAt: cache.scannedAt, watch });
      expect(stored.fullScanAt).toBeGreaterThanOrEqual(before);
      expect(cache.scan).not.toHaveProperty('watch');
    });

    test('a first scan stores a token that the next automatic run checks from', async () => {
      vi.mocked(scanDriveLibrary).mockResolvedValue(
        scanOf([oldBook], { watch: watchOf(['root']) }),
      );
      api.listChanges.mockResolvedValue(NOTHING);
      await syncDriveLibrary(fake.appService);
      await laterAutomaticRun();
      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
      expect(api.listChanges.mock.calls).toEqual([['start-1']]);
    });

    test('a forced run always scans', async () => {
      await seedChanges();
      await syncDriveLibrary(fake.appService, { force: true });
      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
      expect(api.listChanges).not.toHaveBeenCalled();
    });

    test('a forced scan keeps checksOff', async () => {
      await seedChanges({ checksOff: true });
      await syncDriveLibrary(fake.appService, { force: true });
      expect(await storedChanges()).toMatchObject({ token: 'start-1', checksOff: true });

      await laterAutomaticRun();
      expect(scanDriveLibrary).toHaveBeenCalledTimes(2);
      expect(api.listChanges).not.toHaveBeenCalled();
    });

    test('a new scanner version drops checksOff', async () => {
      await seedChanges({ checksOff: true, scannerVersion: DRIVE_SCANNER_VERSION - 1 });
      await syncDriveLibrary(fake.appService);
      const stored = (await storedChanges())!;
      expect(stored).toMatchObject({ token: 'start-1', scannerVersion: DRIVE_SCANNER_VERSION });
      expect(stored.checksOff).toBeUndefined();
    });

    test('a failed save on the unchanged path runs the full scan', async () => {
      await seedChanges();
      api.listChanges.mockResolvedValue(NOTHING);
      onChangesWrite(async (n) => {
        if (n === 1) throw new Error('disk full');
      });
      expect(await syncDriveLibrary(fake.appService)).toMatchObject({ status: 'ok' });
      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
    });

    test('any check failure runs the full scan', async () => {
      await seedChanges();
      api.listChanges.mockRejectedValue(new DriveApiError(400, 'Drive changes failed (400)'));
      expect(await syncDriveLibrary(fake.appService)).toMatchObject({ status: 'ok' });
      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
      expect((await storedChanges())?.token).toBe('start-1');
    });

    test.each<[string, Partial<DriveChangesFile>]>([
      ['accountKey', { accountKey: 'other' }],
      ['rootKey', { rootKey: 'other' }],
      ['scannerVersion', { scannerVersion: DRIVE_SCANNER_VERSION + 1 }],
      ['scannedAt', { scannedAt: 4 }],
    ])("a key that doesn't match runs the full scan (%s)", async (_key, overrides) => {
      await seedChanges(overrides);
      await syncDriveLibrary(fake.appService);
      expect(api.listChanges).not.toHaveBeenCalled();
      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
    });

    test('an account without a label never checks and stores no token', async () => {
      await seedChanges({ accountKey: '' });
      vi.mocked(getGoogleConnectionState).mockResolvedValue({
        ...CONNECTED,
        accountLabel: undefined,
      });
      await syncDriveLibrary(fake.appService);
      expect(api.listChanges).not.toHaveBeenCalled();
      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
      expect((await storedChanges())?.token).toBeNull();
    });

    test("members don't check unless CHANGES_FOR_MEMBERS is on", async () => {
      await seedChanges({ watch: watchOf(['root'], {}, false) });
      await syncDriveLibrary(fake.appService);
      expect(api.listChanges).not.toHaveBeenCalled();
      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
    });

    const DAILY = { fullScanAt: Date.now() - 25 * 60 * MINUTE };
    const scanWithOneMoreItem = (failedFolderIds: string[] = []) =>
      vi
        .mocked(scanDriveLibrary)
        .mockResolvedValue(
          scanOf([oldBook], { watch: watchOf(['root'], { x: 'X' }), failedFolderIds }),
        );

    test('the daily scan turns checks off when it finds a change the check missed', async () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
      await seedChanges(DAILY);
      scanWithOneMoreItem();
      api.listChanges
        .mockResolvedValueOnce(NOTHING)
        .mockResolvedValueOnce({ changes: [], newStartPageToken: 't3' });

      await syncDriveLibrary(fake.appService);

      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
      expect(api.listChanges.mock.calls).toEqual([['t1'], ['t2']]);
      expect(await storedChanges()).toMatchObject({ token: 'start-1', checksOff: true });
      expect(warn.mock.calls).toEqual([[MISSED]]);

      await laterAutomaticRun();
      expect(scanDriveLibrary).toHaveBeenCalledTimes(2);
      expect(api.listChanges).toHaveBeenCalledTimes(2);
    });

    test.each([
      [
        'finds it',
        () =>
          api.listChanges.mockResolvedValueOnce({
            changes: [{ changeType: 'file', fileId: 'x' }],
            newStartPageToken: 't3',
          }),
      ],
      ['fails', () => api.listChanges.mockRejectedValueOnce(new Error('offline'))],
    ])("a change between the daily check and its scan doesn't turn checks off (the second check %s)", async (_label, secondCheck) => {
      await seedChanges(DAILY);
      scanWithOneMoreItem();
      api.listChanges.mockResolvedValueOnce(NOTHING);
      secondCheck();

      expect(await syncDriveLibrary(fake.appService)).toMatchObject({ status: 'ok' });

      expect(api.listChanges).toHaveBeenCalledTimes(2);
      const stored = (await storedChanges())!;
      expect(stored.token).toBe('start-1');
      expect(stored.checksOff).toBeUndefined();
    });

    test("a partial daily scan doesn't turn checks off", async () => {
      await seedChanges(DAILY);
      scanWithOneMoreItem(['bad']);
      api.listChanges.mockResolvedValue(NOTHING);

      await syncDriveLibrary(fake.appService);

      expect(api.listChanges).toHaveBeenCalledTimes(1);
      const stored = (await storedChanges())!;
      expect(stored.token).toBeNull();
      expect(stored.checksOff).toBeUndefined();
    });

    test('a hide during the second daily check saves no token and no checksOff', async () => {
      await seedChanges(DAILY);
      scanWithOneMoreItem();
      api.listChanges.mockResolvedValueOnce(NOTHING);
      const release = hold(api.listChanges);
      const outcome = syncDriveLibrary(fake.appService);
      await vi.waitFor(() => expect(api.listChanges).toHaveBeenCalledTimes(2));

      await hideDriveLibrary('disconnected');
      release(NOTHING);

      expect(await outcome).toEqual({ status: 'cancelled' });
      const stored = (await storedChanges())!;
      expect(stored.token).toBeNull();
      expect(stored.checksOff).toBeUndefined();
    });

    test('a daily scan with no change keeps checks on', async () => {
      await seedChanges(DAILY);
      api.listChanges.mockResolvedValue(NOTHING);

      await syncDriveLibrary(fake.appService);

      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
      expect(api.listChanges).toHaveBeenCalledTimes(1);
      const stored = (await storedChanges())!;
      expect(stored.token).toBe('start-1');
      expect(stored.checksOff).toBeUndefined();
      expect(Date.now() - stored.fullScanAt).toBeLessThan(DAY);
    });

    test('a scan that fails before the shelf changes keeps changes.json', async () => {
      vi.spyOn(console, 'warn').mockImplementation(() => {});
      const file = await seedChanges();
      api.listChanges.mockResolvedValue(RELEVANT);
      vi.mocked(scanDriveLibrary).mockRejectedValue(new Error('Drive root unreachable'));
      expect(await syncDriveLibrary(fake.appService)).toMatchObject({ status: 'error' });
      expect(await storedChanges()).toEqual(file);
    });

    test('a partial scan stores no token', async () => {
      await seedChanges();
      vi.mocked(scanDriveLibrary).mockResolvedValue(
        scanOf([oldBook], { watch: watchOf(['root']), failedFolderIds: ['bad'] }),
      );
      await syncDriveLibrary(fake.appService, { force: true });
      expect((await storedChanges())?.token).toBeNull();
    });

    test('a start token that could not be read stores none and does not stop the scan', async () => {
      await seedChanges();
      api.getStartPageToken.mockRejectedValueOnce(new Error('offline'));
      expect(await syncDriveLibrary(fake.appService, { force: true })).toMatchObject({
        status: 'ok',
      });
      expect((await storedChanges())?.token).toBeNull();
    });

    test("a cover that wasn't written doesn't stop the token", async () => {
      await seedChanges();
      fetchMock.mockRejectedValue(new Error('offline'));
      api.download.mockRejectedValue(new Error('offline'));
      vi.mocked(scanDriveLibrary).mockResolvedValue(
        scanOf([coveredBook()], { watch: watchOf(['root']) }),
      );
      await syncDriveLibrary(fake.appService, { force: true });
      expect(fetchMock).toHaveBeenCalled();
      expect((await storedChanges())?.token).toBe('start-1');
    });

    test('the token is cleared before the shelf changes', async () => {
      const file = await seedChanges();
      const atSave: (DriveChangesFile | null)[] = [];
      fake.appService.saveLibraryBooks = async () => {
        atSave.push(await storedChanges());
      };
      await syncDriveLibrary(fake.appService, { force: true });
      expect(atSave[0]).toEqual({ ...file, token: null });
    });

    test('a token that cannot be cleared stops the scan before the shelf changes', async () => {
      const file = await seedChanges();
      const shelf = useLibraryStore.getState().library;
      vi.mocked(scanDriveLibrary).mockResolvedValue(
        scanOf([driveBook('f9', 'New')], { watch: watchOf(['root']) }),
      );
      onChangesWrite(async () => {
        throw new Error('disk full');
      });
      expect(await syncDriveLibrary(fake.appService, { force: true })).toMatchObject({
        status: 'error',
      });
      expect(useLibraryStore.getState().library).toBe(shelf);
      expect(fake.saved).toEqual([]);
      expect(await storedChanges()).toEqual(file);
    });

    test('a cancel during the covers stores no token', async () => {
      await seedChanges();
      const release = holdThumbnails();
      vi.mocked(scanDriveLibrary).mockResolvedValue(
        scanOf([coveredBook()], { watch: watchOf(['root']) }),
      );
      const outcome = syncDriveLibrary(fake.appService, { force: true });
      await vi.waitFor(() => expect(fetchMock).toHaveBeenCalled());
      cancelDriveScan();
      release();
      expect(await outcome).toEqual({ status: 'cancelled' });
      expect((await storedChanges())?.token).toBeNull();
    });

    test('a removal during the token-clearing write puts no Drive book back', async () => {
      await seedChanges();
      let release = () => {};
      const reached = new Promise<void>((resolveReached) => {
        onChangesWrite((n) => {
          if (n > 1) return Promise.resolve();
          resolveReached();
          return new Promise((resolve) => (release = resolve));
        });
      });
      const outcome = syncDriveLibrary(fake.appService, { force: true });
      await reached;

      await removeDriveLibrary(fake.appService);
      release();

      expect(await outcome).toEqual({ status: 'cancelled' });
      expect(useLibraryStore.getState().library.map((b) => b.hash)).toEqual(['n1']);
      expect(fake.saved.at(-1)!.map((b) => b.hash)).toEqual(['n1']);
    });

    test('a failed final save keeps the outcome ok and logs no response body', async () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
      await seedChanges();
      onChangesWrite(async (n) => {
        if (n === 2) throw new DriveApiError(500, 'Drive failed (500)', { detail: 'SENTINEL' });
      });
      expect(await syncDriveLibrary(fake.appService, { force: true })).toMatchObject({
        status: 'ok',
      });
      expect((await storedChanges())?.token).toBeNull();
      expect(warn.mock.calls).toEqual([
        ['[drive-library] changes.json not saved', 'Drive failed (500)'],
      ]);
    });

    test('a check saves nothing after the library was hidden', async () => {
      const file = await seedChanges();
      const lastScanAt = libraryState()['lastScanAt'];
      const release = hold(api.listChanges);
      const outcome = syncDriveLibrary(fake.appService);
      await vi.waitFor(() => expect(api.listChanges).toHaveBeenCalled());

      await hideDriveLibrary('disconnected');
      release(NOTHING);

      expect(await outcome).toEqual({ status: 'cancelled' });
      expect(await storedChanges()).toEqual(file);
      expect(libraryState()['lastScanAt']).toBe(lastScanAt);
      expect(scanDriveLibrary).not.toHaveBeenCalled();
    });

    test('a Rescan during a check still scans', async () => {
      await seedChanges();
      const release = hold(api.listChanges);
      const automatic = syncDriveLibrary(fake.appService);
      await vi.waitFor(() => expect(api.listChanges).toHaveBeenCalled());

      const rescan = syncDriveLibrary(fake.appService, { force: true });
      release(NOTHING);
      await Promise.all([automatic, rescan]);

      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
    });

    test('a second Rescan and an automatic run join the chained scan', async () => {
      await seedChanges();
      const releaseCheck = hold(api.listChanges);
      const finishScan = hold(vi.mocked(scanDriveLibrary));
      const automatic = syncDriveLibrary(fake.appService);
      await vi.waitFor(() => expect(api.listChanges).toHaveBeenCalled());

      const rescan = syncDriveLibrary(fake.appService, { force: true });
      releaseCheck(NOTHING);
      await vi.waitFor(() => expect(scanDriveLibrary).toHaveBeenCalled());
      const second = syncDriveLibrary(fake.appService, { force: true });
      const joined = syncDriveLibrary(fake.appService);
      finishScan(scanOf([oldBook, driveBook('f1', 'New')], { watch: watchOf(['root']) }));

      const outcome = await rescan;
      expect(outcome).toEqual({ status: 'ok', books: 2, hadErrors: false });
      expect(await second).toBe(outcome);
      expect(await joined).toBe(outcome);
      expect(await automatic).toEqual({ status: 'ok', books: 1, hadErrors: false });
      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
    });

    test('a Rescan during an automatic full scan joins it', async () => {
      await seedChanges();
      api.listChanges.mockResolvedValue(RELEVANT);
      const finishScan = hold(vi.mocked(scanDriveLibrary));
      const automatic = syncDriveLibrary(fake.appService);
      await vi.waitFor(() => expect(scanDriveLibrary).toHaveBeenCalled());

      const rescan = syncDriveLibrary(fake.appService, { force: true });
      finishScan(scanOf([oldBook], { watch: watchOf(['root']) }));

      expect(await rescan).toBe(await automatic);
      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
    });

    test('a Rescan joins the scan that is running, not a launch call waiting behind it', async () => {
      vi.spyOn(console, 'warn').mockImplementation(() => {});
      await seedChanges();
      api.listChanges.mockResolvedValue(RELEVANT);
      const passGate = hold(vi.mocked(getGoogleConnectionState));
      let failScan = () => {};
      vi.mocked(scanDriveLibrary).mockReturnValueOnce(
        new Promise((_resolve, reject) => {
          failScan = () => reject(new Error('Drive root unreachable'));
        }),
      );
      const automatic = syncDriveLibrary(fake.appService);
      const launch = syncDriveLibrary(fake.appService, { launch: true });
      passGate(CONNECTED);
      await vi.waitFor(() => expect(scanDriveLibrary).toHaveBeenCalled());

      const rescan = syncDriveLibrary(fake.appService, { force: true });
      failScan();

      const outcome = await rescan;
      expect(outcome).toEqual({ status: 'error', kind: 'unknown' });
      expect(outcome).toBe(await automatic);
      await launch;
      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
    });

    test('a Rescan right after Cancel runs a scan of its own', async () => {
      await seedChanges();
      const finishScan = hold(vi.mocked(scanDriveLibrary));
      const first = syncDriveLibrary(fake.appService, { force: true });
      await vi.waitFor(() => expect(scanDriveLibrary).toHaveBeenCalled());

      cancelDriveScan();
      const second = syncDriveLibrary(fake.appService, { force: true });
      finishScan(scanOf([oldBook], { watch: watchOf(['root']) }));

      expect(await first).toEqual({ status: 'cancelled' });
      expect(await second).toEqual({ status: 'ok', books: 1, hadErrors: false });
      expect(scanDriveLibrary).toHaveBeenCalledTimes(2);
    });

    test('an automatic call right after Cancel is throttled and leaves the last outcome', async () => {
      await seedChanges();
      const finishScan = hold(vi.mocked(scanDriveLibrary));
      const first = syncDriveLibrary(fake.appService, { force: true });
      await vi.waitFor(() => expect(scanDriveLibrary).toHaveBeenCalled());

      cancelDriveScan();
      const automatic = syncDriveLibrary(fake.appService);
      finishScan(scanOf([oldBook], { watch: watchOf(['root']) }));

      const cancelled = await first;
      expect(cancelled).toEqual({ status: 'cancelled' });
      expect(await automatic).toEqual({ status: 'ok', books: 1, hadErrors: false });
      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
      expect(api.listChanges).not.toHaveBeenCalled();
      expect(useDriveLibraryStore.getState().lastOutcome).toBe(cancelled);
    });

    test('a Rescan after Cancel does not join a cancelled one still waiting behind a check', async () => {
      await seedChanges();
      const release = hold(api.listChanges);
      const launch = syncDriveLibrary(fake.appService, { launch: true });
      await vi.waitFor(() => expect(api.listChanges).toHaveBeenCalled());
      const first = syncDriveLibrary(fake.appService, { force: true });

      cancelDriveScan();
      const second = syncDriveLibrary(fake.appService, { force: true });
      release(NOTHING);

      expect(await launch).toEqual({ status: 'cancelled' });
      expect(await first).toEqual({ status: 'cancelled' });
      expect(await second).toEqual({ status: 'ok', books: 1, hadErrors: false });
      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
    });

    test('a second Rescan joins the first one while it waits behind a check', async () => {
      await seedChanges();
      const release = hold(api.listChanges);
      const launch = syncDriveLibrary(fake.appService, { launch: true });
      await vi.waitFor(() => expect(api.listChanges).toHaveBeenCalled());

      const first = syncDriveLibrary(fake.appService, { force: true });
      const second = syncDriveLibrary(fake.appService, { force: true });
      release(NOTHING);

      await launch;
      const outcome = await first;
      expect(outcome).toEqual({ status: 'ok', books: 1, hadErrors: false });
      expect(await second).toBe(outcome);
      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
    });

    test('a Rescan waiting behind a check does not run after the library was removed', async () => {
      await seedChanges();
      const release = hold(api.listChanges);
      const automatic = syncDriveLibrary(fake.appService);
      await vi.waitFor(() => expect(api.listChanges).toHaveBeenCalled());
      const rescan = syncDriveLibrary(fake.appService, { force: true });

      await removeDriveLibrary(fake.appService);
      release(NOTHING);

      expect(await automatic).toEqual({ status: 'cancelled' });
      expect(await rescan).toEqual({ status: 'cancelled' });
      expect(scanDriveLibrary).not.toHaveBeenCalled();
      expect(useLibraryStore.getState().library.map((b) => b.hash)).toEqual(['n1']);
    });

    test('a launch call during a throttled automatic run runs its own check', async () => {
      await seedChanges();
      scannedAgo(MINUTE);
      api.listChanges.mockResolvedValue(NOTHING);

      const automatic = syncDriveLibrary(fake.appService);
      const launch = syncDriveLibrary(fake.appService, { launch: true });

      expect(await automatic).toMatchObject({ status: 'ok' });
      expect(await launch).toMatchObject({ status: 'ok' });
      expect(api.listChanges).toHaveBeenCalledTimes(1);
      expect(scanDriveLibrary).not.toHaveBeenCalled();
    });

    test('a launch call that joins a running full scan leaves no second scan for the next mount', async () => {
      await seedChanges();
      api.listChanges.mockResolvedValue(RELEVANT);
      const finishScan = hold(vi.mocked(scanDriveLibrary));
      const automatic = syncDriveLibrary(fake.appService);
      await vi.waitFor(() => expect(scanDriveLibrary).toHaveBeenCalled());
      const launch = syncDriveLibrary(fake.appService, { launch: true });
      finishScan(scanOf([oldBook], { watch: watchOf(['root']) }));
      expect(await launch).toBe(await automatic);

      await syncDriveLibrary(fake.appService, { launch: true });

      expect(scanDriveLibrary).toHaveBeenCalledTimes(1);
      expect(api.listChanges).toHaveBeenCalledTimes(1);
    });

    test('a folder picked during a scan is scanned by the next automatic run', async () => {
      await seedChanges();
      const finishScan = hold(vi.mocked(scanDriveLibrary));
      const outcome = syncDriveLibrary(fake.appService, { force: true });
      await vi.waitFor(() => expect(scanDriveLibrary).toHaveBeenCalled());

      replaceFolder();
      finishScan(scanOf([oldBook], { watch: watchOf(['root']), failedFolderIds: ['bad'] }));
      await outcome;

      expect(libraryState()).toEqual({ folderId: 'other', folderName: 'Other' });
      expect((await storedChanges())?.token).toBeNull();

      await syncDriveLibrary(fake.appService);
      expect(scanDriveLibrary).toHaveBeenCalledTimes(2);
      expect(vi.mocked(scanDriveLibrary).mock.calls[1]![1]).toBe('other');
    });

    test('a complete scan of a folder replaced meanwhile stores no token', async () => {
      await seedChanges();
      const finishScan = hold(vi.mocked(scanDriveLibrary));
      const outcome = syncDriveLibrary(fake.appService, { force: true });
      await vi.waitFor(() => expect(scanDriveLibrary).toHaveBeenCalled());
      replaceFolder();
      finishScan(scanOf([oldBook], { watch: watchOf(['root']) }));
      await outcome;
      expect(libraryState()).toEqual({ folderId: 'other', folderName: 'Other' });
      expect((await storedChanges())?.token).toBeNull();
    });

    test('a failed scan of a folder replaced meanwhile saves no error', async () => {
      vi.spyOn(console, 'warn').mockImplementation(() => {});
      await seedChanges();
      vi.mocked(scanDriveLibrary).mockImplementation(async () => {
        replaceFolder();
        throw new Error('Drive root unreachable');
      });
      await syncDriveLibrary(fake.appService, { force: true });
      expect(libraryState()).toEqual({ folderId: 'other', folderName: 'Other' });
    });

    test('a check of a folder replaced meanwhile saves nothing', async () => {
      const file = await seedChanges();
      const release = hold(api.listChanges);
      const outcome = syncDriveLibrary(fake.appService);
      await vi.waitFor(() => expect(api.listChanges).toHaveBeenCalled());
      replaceFolder();
      release(NOTHING);
      await outcome;
      expect(libraryState()).toEqual({ folderId: 'other', folderName: 'Other' });
      expect(await storedChanges()).toEqual(file);
    });

    test('a run started while a removal deletes the books writes nothing after it', async () => {
      await seedChanges();
      const finishScan = hold(vi.mocked(scanDriveLibrary));
      let outcome: ReturnType<typeof syncDriveLibrary> | undefined;
      fake.appService.deleteDir = async () => {
        outcome = syncDriveLibrary(fake.appService, { force: true });
        await vi.waitFor(() => expect(scanDriveLibrary).toHaveBeenCalled());
      };

      await removeDriveLibrary(fake.appService);
      finishScan(scanOf([oldBook], { watch: watchOf(['root']) }));

      expect(await outcome).toEqual({ status: 'cancelled' });
      expect([...fake.files.keys()]).toEqual([]);
      expect(useLibraryStore.getState().library.map((b) => b.hash)).toEqual(['n1']);
    });

    test('removeDriveLibrary deletes changes.json and its backups', async () => {
      await seedChanges();
      fake.files.set(fake.key(`${DRIVE_CHANGES_PATH}.corrupt`, DRIVE_LIBRARY_BASE_DIR), '{');
      const names = () => [...fake.files.keys()].filter((k) => k.includes(DRIVE_CHANGES_PATH));
      expect(names()).toHaveLength(3);
      await removeDriveLibrary(fake.appService);
      expect(names()).toEqual([]);
    });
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
