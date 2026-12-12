// @vitest-environment node
import { describe, expect, test } from 'vitest';

import type { Book } from '@/types/book';
import { FileSyncEngine } from '@/services/sync/file/engine';
import type { FileEntry, FileSyncProvider } from '@/services/sync/file/provider';
import type { LocalStore } from '@/services/sync/file/localStore';
import type { RemoteLibraryIndex } from '@/services/sync/file/wire';
import { driveBookHash, driveCopyHash } from '@/utils/drive';

/**
 * Drive library records (GDRIVE stubs and their downloaded EPUB copies) are
 * rebuilt on every device from its own Drive scan, so file sync never pushes,
 * publishes or adopts them (design R1).
 */

const makeBook = (hash: string, overrides: Partial<Book> = {}): Book => ({
  hash,
  format: 'EPUB',
  title: `Book ${hash}`,
  sourceTitle: `Book ${hash}`,
  author: 'A',
  createdAt: 1,
  updatedAt: 100,
  ...overrides,
});

const stub = makeBook(driveBookHash('f1'), { format: 'GDRIVE', filePath: 'gdrive://f1' });
const copy = makeBook(driveCopyHash('e1'), { driveBook: stub.hash, downloadedAt: 5 });

const setup = (remoteBooks: Book[], entries: Record<string, FileEntry[]> = {}) => {
  const writes: { path: string; body: string }[] = [];
  const touched: string[] = [];
  const touch = async (b: Book) => {
    touched.push(b.hash);
  };
  const index: RemoteLibraryIndex = { schemaVersion: 1, updatedAt: 1, books: remoteBooks };
  const provider: FileSyncProvider = {
    rootPath: '/',
    readText: async (p) => (p.endsWith('library.json') ? JSON.stringify(index) : null),
    readBinary: async () => new ArrayBuffer(8),
    head: async () => null,
    list: async (p) => entries[p.split('/').pop()!] ?? [],
    writeText: async (path, body) => {
      writes.push({ path, body });
    },
    writeBinary: async (path) => {
      writes.push({ path, body: '' });
    },
    ensureDir: async () => {},
    deleteDir: async () => {},
  };
  const store: LocalStore = {
    loadConfig: async (b) => {
      touched.push(b.hash);
      return { updatedAt: 1, booknotes: [] };
    },
    saveBookConfig: touch,
    loadBookFile: async (b) => {
      touched.push(b.hash);
      return null;
    },
    resolveLocalBookPath: async (b) => {
      touched.push(b.hash);
      return { path: '/local/book.epub', size: 4 };
    },
    saveBookFile: touch,
    prepareLocalBookPath: async () => '/local/dst',
    loadBookCover: async (b) => {
      touched.push(b.hash);
      return null;
    },
    saveBookCover: touch,
    addBookToLibrary: touch,
    updateBookMetadata: touch,
    deleteBookLocally: touch,
    markBooksUploaded: async (hashes) => {
      touched.push(...hashes);
    },
  };
  return { engine: new FileSyncEngine(provider, store), writes, touched };
};

describe('FileSyncEngine and Drive library records', () => {
  test('a Drive stub and copy survive a full sync untouched and keep the index clean', async () => {
    const books = [stub, copy];
    const before = structuredClone(books);
    const { engine, writes, touched } = setup([]);
    await engine.syncLibrary(books, {
      strategy: 'silent',
      syncBooks: true,
      fullSync: true,
      deviceId: 'd1',
    });
    expect(touched).toEqual([]);
    expect(books).toEqual(before);
    expect(writes.filter((w) => w.path.endsWith('library.json'))).toEqual([]);
  });

  test('the published index leaves Drive records out', async () => {
    const { engine, writes } = setup([]);
    await engine.syncLibrary([makeBook('h1'), stub, copy], {
      strategy: 'silent',
      syncBooks: false,
      deviceId: 'd1',
    });
    const write = writes.find((w) => w.path.endsWith('library.json'));
    const published = JSON.parse(write!.body) as RemoteLibraryIndex;
    expect(published.books.map((b) => b.hash)).toEqual(['h1']);
  });

  test('remote rows that are Drive records are ignored', async () => {
    const file = (name: string): FileEntry[] => [{ name, path: `/${name}`, isDirectory: false }];
    const remoteStub = makeBook('rstub', { format: 'GDRIVE' });
    const remoteCopy = makeBook('rcopy', { driveBook: 'rstub' });
    const { engine, touched } = setup([remoteStub, remoteCopy], {
      rstub: file('a.epub'),
      rcopy: file('b.epub'),
    });
    await engine.syncLibrary([], { strategy: 'silent', syncBooks: false, deviceId: 'd1' });
    expect(touched).not.toContain('rstub');
    expect(touched).not.toContain('rcopy');
  });

  test('pushBookFile never uploads a Drive copy', async () => {
    const { engine, writes, touched } = setup([]);
    expect(await engine.pushBookFile(copy)).toEqual({ uploaded: false, reason: 'no-source' });
    expect(touched).toEqual([]);
    expect(writes).toEqual([]);
  });
});
