import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { Book, BookLookupIndex } from '@/types/book';
import type { BaseDir, FileSystem } from '@/types/system';
import { getConfigFilename, getLocalBookFilename, getMetadataHash } from '@/utils/book';
import { driveBookHash, driveCopyHash, isDriveRecord } from '@/utils/drive';
import { book, createFakeAppService } from './driveLibrary/driveTestUtils';

const mockOpen = vi.hoisted(() => vi.fn());
const mockPartialMD5 = vi.hoisted(() => vi.fn());

vi.mock('@/utils/md5', async () => {
  const actual = await vi.importActual<typeof import('@/utils/md5')>('@/utils/md5');
  return { ...actual, partialMD5: mockPartialMD5 };
});
vi.mock('@/libs/document', async () => {
  const actual = await vi.importActual<typeof import('@/libs/document')>('@/libs/document');
  class MockDocumentLoader {
    open() {
      return mockOpen();
    }
  }
  return { ...actual, DocumentLoader: MockDocumentLoader };
});
vi.mock('@/utils/txt', () => ({ TxtToEpubConverter: vi.fn() }));
vi.mock('@/utils/svg', () => ({ svg2png: vi.fn() }));
vi.mock('@tauri-apps/plugin-http', () => ({ fetch: vi.fn() }));
vi.mock('@/services/sync/providers/gdrive/googleConnection', () => ({
  getGoogleConnectionState: vi.fn(),
  isVaultMembershipCurrent: vi.fn(),
}));

import { buildBookLookupIndex, importBook } from '@/services/bookService';
import { removeDriveLibrary } from '@/services/driveLibrary/library';
import { useLibraryStore } from '@/store/libraryStore';

const METADATA = { title: 'Mistborn', author: 'Brandon Sanderson', language: 'en' };
const META_HASH = getMetadataHash(METADATA);
const USER_HASH = 'user-file-hash';

/** importBook's FileSystem over the fake AppService's files, so removeDriveLibrary sees the same disk. */
const memoryFs = (fake: ReturnType<typeof createFakeAppService>): FileSystem => {
  const { appService, files, key } = fake;
  return {
    exists: (path: string, base: BaseDir) => appService.exists(path, base),
    createDir: async () => {},
    writeFile: async (path: string, base: BaseDir, content: string | ArrayBuffer | File) => {
      files.set(key(path, base), typeof content === 'string' ? content : 'bytes');
    },
    readFile: (path: string, base: BaseDir) => appService.readFile(path, base, 'text'),
    copyFile: (src: string, srcBase: BaseDir, dst: string, dstBase: BaseDir) =>
      appService.copyFile(src, srcBase, dst, dstBase),
    removeDir: (path: string, base: BaseDir) => appService.deleteDir(path, base, true),
    getPrefix: async () => '',
  } as unknown as FileSystem;
};

describe('import next to a Drive copy with the same metaHash', () => {
  let fake: ReturnType<typeof createFakeAppService>;
  let fs: FileSystem;
  let stub: Book;
  let copy: Book;
  let books: Book[];

  const importMine = (lookupIndex?: BookLookupIndex) =>
    importBook(fs, new File(['mine'], 'Mistborn.epub'), books, {
      saveBookConfig: async (target, config) =>
        fs.writeFile(getConfigFilename(target), 'Books', JSON.stringify(config)),
      generateCoverImageUrl: async (target) => `blob:${target.hash}`,
      lookupIndex,
    });

  beforeEach(() => {
    vi.clearAllMocks();
    fake = createFakeAppService();
    fs = memoryFs(fake);
    mockPartialMD5.mockResolvedValue(USER_HASH);
    mockOpen.mockResolvedValue({
      book: { metadata: { ...METADATA }, getCover: vi.fn().mockResolvedValue(null) },
      format: 'EPUB',
    });
    stub = book(driveBookHash('f1'), { format: 'GDRIVE', filePath: 'gdrive://f1' });
    // The reader stamps metaHash (and metadata) on a copy when it opens it.
    copy = book(driveCopyHash('e1'), {
      driveBook: stub.hash,
      metaHash: META_HASH,
      metadata: { ...METADATA },
      sourceTitle: 'Mistborn',
      downloadedAt: 1,
      deletedAt: null,
    });
    fake.files.set(fake.key(getLocalBookFilename(copy), 'Books'), 'drive bytes');
    books = [stub, copy];
  });

  describe.each([
    ['the library lookup index', () => buildBookLookupIndex(books)],
    ['no lookup index', () => undefined],
  ])('with %s', (_label, makeIndex) => {
    it('adds a separate, visible book and leaves the copy row unchanged', async () => {
      const copyBefore = structuredClone(copy);
      const imported = await importMine(makeIndex());

      expect(imported).not.toBe(copy);
      expect(imported?.hash).toBe(USER_HASH);
      expect(imported && isDriveRecord(imported)).toBe(false);
      expect(imported?.deletedAt).toBeNull();
      expect(books.map((b) => b.hash)).toEqual([stub.hash, copy.hash, USER_HASH]);
      expect(copy).toEqual(copyBefore);
      expect(fake.files.has(fake.key(getLocalBookFilename(copy), 'Books'))).toBe(true);
    });

    it('re-importing my own book never merges the copy into it', async () => {
      const mine = book(USER_HASH, {
        metaHash: META_HASH,
        metadata: { ...METADATA },
        sourceTitle: 'Mistborn',
        deletedAt: null,
      });
      books.push(mine);
      fake.files.set(fake.key(getLocalBookFilename(mine), 'Books'), 'my bytes');
      const copyBefore = structuredClone(copy);

      expect(await importMine(makeIndex())).toBe(mine);
      expect(copy).toEqual(copyBefore);
      expect(fake.files.has(fake.key(getLocalBookFilename(copy), 'Books'))).toBe(true);
    });

    it('a later removeDriveLibrary keeps the imported book and its folder', async () => {
      const imported = (await importMine(makeIndex()))!;
      useLibraryStore.getState().setLibrary(books);

      await removeDriveLibrary(fake.appService);

      expect(useLibraryStore.getState().library.map((b) => b.hash)).toEqual([USER_HASH]);
      expect(fake.files.has(fake.key(getLocalBookFilename(imported), 'Books'))).toBe(true);
      expect(fake.files.has(fake.key(getConfigFilename(imported), 'Books'))).toBe(true);
      expect(fake.files.has(fake.key(getLocalBookFilename(copy), 'Books'))).toBe(false);
    });
  });

  it('an import that reuses a Drive row anyway takes it off the Drive library', async () => {
    // An index that still lists the copy (built by code that does not filter Drive rows).
    const index = buildBookLookupIndex([]);
    index.byMetaKey.set(`${META_HASH}:EPUB`, [copy]);

    const imported = await importMine(index);

    expect(imported).toBe(copy);
    expect(imported?.hash).toBe(USER_HASH);
    expect(imported?.driveBook).toBeUndefined();
  });
});
