// @vitest-environment node
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { DriveVaultBook } from '@/services/driveVault/types';
import { makeDriveAudioFilePath } from '@/services/driveVault/types';
import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';

const mockState = vi.hoisted(() => ({
  library: [] as Book[],
  savedLibraries: [] as Book[][],
}));

vi.mock('@/store/libraryStore', () => ({
  useLibraryStore: {
    getState: () => ({
      library: mockState.library,
      setLibrary: (next: Book[]) => {
        mockState.library = next;
      },
    }),
  },
}));

import {
  driveVaultAudioHash,
  removeDriveVaultBooksFromMainLibrary,
  syncDriveVaultBooksIntoMainLibrary,
} from '@/services/driveVault/driveVaultBookshelf';

const makeVaultBook = (overrides: Partial<DriveVaultBook> = {}): DriveVaultBook => ({
  bookId: 'folder-1',
  rawFolderName: 'The Way of Kings',
  title: 'The Way of Kings',
  author: 'Brandon Sanderson',
  year: null,
  seriesPath: 'Cosmere / Stormlight Archive',
  seriesSortKey: '',
  bookSortKey: '',
  coverDriveFileId: null,
  coverThumbnailLink: null,
  audioType: 'single_m4b',
  audioDurationSec: 162000,
  lastAudioPositionSec: 420,
  hasSyncFolder: true,
  hasMapsSubfolder: true,
  selectedEpubFileId: null,
  selectedAudioKey: null,
  importedEpubHash: null,
  mediaFiles: [],
  syncedAt: 1000,
  ...overrides,
});

const makeAppService = (): AppService =>
  ({
    saveLibraryBooks: vi.fn(async (books: Book[]) => {
      mockState.savedLibraries.push(books);
    }),
  }) as unknown as AppService;

describe('driveVaultBookshelf', () => {
  beforeEach(() => {
    mockState.library = [];
    mockState.savedLibraries = [];
  });

  it('merges Drive books into main library with normalized series groupName and folder cover', async () => {
    const appService = makeAppService();
    const localBook: Book = {
      hash: 'local-hash',
      format: 'EPUB',
      title: 'Local Book',
      author: 'Local Author',
      createdAt: 100,
      updatedAt: 100,
      lastUpdated: 100,
    };
    mockState.library = [localBook];

    const result = await syncDriveVaultBooksIntoMainLibrary(appService, [makeVaultBook()], {
      pruneMissing: true,
      coverUrls: { 'folder-1': 'file:///covers/folder-1.jpg' },
    });

    expect(result).toHaveLength(2);
    const synced = result.find((b) => b.hash === driveVaultAudioHash('folder-1'));
    expect(synced).toBeDefined();
    expect(synced?.format).toBe('GDRIVEAUDIO');
    expect(synced?.filePath).toBe(makeDriveAudioFilePath('folder-1'));
    expect(synced?.groupName).toBe('Cosmere/Stormlight Archive');
    expect(synced?.coverImageUrl).toBe('file:///covers/folder-1.jpg');
    expect(synced?.progress).toEqual([420, 162000]);
    expect(result.some((b) => b.hash === 'local-hash')).toBe(true);
    expect(mockState.savedLibraries).toHaveLength(1);
  });

  it('prunes removed Drive folder cards when pruneMissing is true while preserving local EPUBs', async () => {
    const appService = makeAppService();
    const staleDriveHash = driveVaultAudioHash('removed-folder');
    mockState.library = [
      {
        hash: staleDriveHash,
        format: 'GDRIVEAUDIO',
        title: 'Removed Book',
        author: 'Someone',
        filePath: makeDriveAudioFilePath('removed-folder'),
        createdAt: 50,
        updatedAt: 50,
        lastUpdated: 50,
      },
      {
        hash: 'downloaded-epub-hash',
        format: 'EPUB',
        title: 'Offline EPUB',
        author: 'Author',
        createdAt: 60,
        updatedAt: 60,
        lastUpdated: 60,
      },
    ];

    const result = await syncDriveVaultBooksIntoMainLibrary(appService, [makeVaultBook()], {
      pruneMissing: true,
    });

    expect(result.some((b) => b.hash === staleDriveHash)).toBe(false);
    expect(result.some((b) => b.hash === driveVaultAudioHash('folder-1'))).toBe(true);
    expect(result.some((b) => b.hash === 'downloaded-epub-hash')).toBe(true);
  });

  it('removes all Drive folder cards cleanly on disconnect without removing local books', async () => {
    const appService = makeAppService();
    mockState.library = [
      {
        hash: driveVaultAudioHash('folder-1'),
        format: 'GDRIVEAUDIO',
        title: 'Drive Book',
        author: 'Author',
        filePath: makeDriveAudioFilePath('folder-1'),
        createdAt: 50,
        updatedAt: 50,
        lastUpdated: 50,
      },
      {
        hash: 'local-hash',
        format: 'EPUB',
        title: 'Local Book',
        author: 'Local Author',
        createdAt: 60,
        updatedAt: 60,
        lastUpdated: 60,
      },
    ];

    await removeDriveVaultBooksFromMainLibrary(appService);

    expect(mockState.library).toEqual([
      expect.objectContaining({
        hash: 'local-hash',
      }),
    ]);
    expect(mockState.savedLibraries).toHaveLength(1);
  });
});
