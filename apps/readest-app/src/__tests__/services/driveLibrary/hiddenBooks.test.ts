import { beforeEach, describe, expect, test, vi } from 'vitest';

vi.mock('@/store/settingsStore', () => ({
  useSettingsStore: { getState: () => ({ settings: {}, setSettings: () => {} }) },
}));
vi.mock('@/services/sync/providers/gdrive/googleConnection', () => ({
  getGoogleConnectionState: vi.fn(),
  isVaultMembershipCurrent: vi.fn(),
  saveGoogleDriveSettings: vi.fn(async () => {}),
}));
vi.mock('@/services/tts/TTSSessionManager', () => ({
  ttsSessionManager: { getActiveSession: vi.fn(() => null), stopActive: vi.fn(async () => {}) },
}));
vi.mock('@/services/driveLibrary/client', () => ({ createDriveApi: vi.fn() }));
vi.mock('@/services/driveLibrary/scanner', () => ({ scanDriveLibrary: vi.fn() }));

import {
  hideVaultBook,
  listHiddenVaultBooks,
  showVaultBook,
} from '@/services/driveLibrary/hiddenBooks';
import { applyDriveScan } from '@/services/driveLibrary/library';
import { useLibraryStore } from '@/store/libraryStore';
import { driveBookHash } from '@/utils/drive';
import { book, cacheOf, createFakeAppService, driveBook, scanOf } from './driveTestUtils';

const stubOf = (folderId: string) =>
  applyDriveScan(scanOf([driveBook(folderId, `Title ${folderId}`)]), [], 10).books[0]!;

describe('hideVaultBook', () => {
  test('hideVaultBook marks the stub hidden and leaves its copies alone', () => {
    const stub = stubOf('f0');
    const hidden = hideVaultBook(stub, 5);
    expect(hidden.deletedAt).toBe(5);
    expect(hidden.updatedAt).toBe(5);
    expect(hidden.hash).toBe(stub.hash);
    expect(hidden.format).toBe('GDRIVE');
    // The input record is not mutated.
    expect(stub.deletedAt).toBeFalsy();
  });
});

describe('listHiddenVaultBooks', () => {
  test('listHiddenVaultBooks lists user-hidden stubs only', () => {
    const userHidden = hideVaultBook(stubOf('f0'), 5);
    const scanGone = hideVaultBook(stubOf('f1'), 6);
    const live = stubOf('f2');
    const localDeleted = book('local', { deletedAt: 7 });

    const listed = listHiddenVaultBooks(
      [userHidden, scanGone, live, localDeleted],
      [scanGone.hash],
    );

    expect(listed.map((b) => b.hash)).toEqual([userHidden.hash]);
  });
});

describe('showVaultBook', () => {
  beforeEach(() => {
    useLibraryStore.getState().setLibrary([]);
  });

  test('showVaultBook clears deletedAt and the next scan keeps it', async () => {
    const { appService, saved } = createFakeAppService();
    const scan = scanOf([driveBook('f0', 'Title f0')]);
    const created = applyDriveScan(scan, [], 10);
    const hidden = hideVaultBook(created.books[0]!, 20);
    useLibraryStore.getState().setLibrary([hidden]);

    await showVaultBook(appService, driveBookHash('f0'));

    const shown = useLibraryStore.getState().library[0]!;
    expect(shown.deletedAt).toBeFalsy();
    expect(shown.updatedAt).toBeGreaterThanOrEqual(20);
    expect(saved.at(-1)?.[0]?.deletedAt).toBeFalsy();

    const next = applyDriveScan(
      scanOf([driveBook('f0', 'Title f0')]),
      useLibraryStore.getState().library,
      30,
      cacheOf(scan, { appliedGroups: created.appliedGroups }),
    );
    const stub = next.books.find((b) => b.hash === driveBookHash('f0'))!;
    expect(stub.deletedAt).toBeFalsy();
  });

  test('showVaultBook leaves other books alone and ignores an unknown hash', async () => {
    const { appService, saved } = createFakeAppService();
    const other = book('other', { deletedAt: 3 });
    useLibraryStore.getState().setLibrary([other]);

    await showVaultBook(appService, 'missing');

    expect(useLibraryStore.getState().library).toEqual([other]);
    expect(saved).toHaveLength(0);
  });
});
