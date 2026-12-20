import type { Book } from '@/types/book';
import type { AppService, BaseDir } from '@/types/system';
import type {
  DriveBook,
  DriveMediaFile,
  DriveScanCache,
  DriveScanResult,
  DriveWatchSet,
} from '@/services/driveLibrary/types';

/** An in-memory AppService covering the file and library calls the Drive library makes. */
export const createFakeAppService = () => {
  const files = new Map<string, string | ArrayBuffer>();
  const saved: Book[][] = [];
  const key = (path: string, base: BaseDir) => `${base}:${path}`;
  const service = {
    readFile: async (path: string, base: BaseDir) => {
      const value = files.get(key(path, base));
      if (value === undefined) throw new Error(`not found: ${path}`);
      return value;
    },
    writeFile: async (path: string, base: BaseDir, content: string | ArrayBuffer) => {
      files.set(key(path, base), content);
    },
    exists: async (path: string, base: BaseDir) =>
      files.has(key(path, base)) ||
      [...files.keys()].some((k) => k.startsWith(`${key(path, base)}/`)),
    deleteFile: async (path: string, base: BaseDir) => {
      files.delete(key(path, base));
    },
    deleteDir: async (path: string, base: BaseDir) => {
      for (const k of [...files.keys()]) if (k.startsWith(`${key(path, base)}/`)) files.delete(k);
    },
    copyFile: async (src: string, srcBase: BaseDir, dst: string, dstBase: BaseDir) => {
      const value = files.get(key(src, srcBase));
      if (value === undefined) throw new Error(`not found: ${src}`);
      files.set(key(dst, dstBase), value);
    },
    createDir: async () => {},
    saveLibraryBooks: async (books: Book[]) => {
      saved.push(books);
    },
    computeCoverHash: async (book: Book) => `cover-${book.hash}`,
    generateCoverImageUrl: async (book: Book) => `blob:${book.hash}`,
  };
  return { appService: service as unknown as AppService, files, saved, key };
};

export const media = (
  fileId: string,
  name: string,
  extra: Partial<DriveMediaFile> = {},
): DriveMediaFile => ({
  fileId,
  name,
  size: 100,
  mimeType: 'application/epub+zip',
  modifiedTime: '2026-01-01T00:00:00Z',
  md5Checksum: `md5-${fileId}`,
  ...extra,
});

export const driveBook = (
  folderId: string,
  title: string,
  overrides: Partial<DriveBook> = {},
): DriveBook => ({
  folderId,
  title,
  rawFolderName: title,
  author: 'Brandon Sanderson',
  seriesPath: [],
  ancestorIds: [],
  seriesSortKey: '',
  bookSortKey: title,
  epubs: [
    {
      key: `${folderId}-epub`,
      label: 'Standard',
      file: media(`${folderId}-epub`, `${title}.epub`),
    },
  ],
  audio: [],
  chapterTxts: [],
  syncFiles: [],
  ...overrides,
});

export const scanOf = (
  books: DriveBook[],
  overrides: Partial<DriveScanResult> = {},
): DriveScanResult => ({
  rootId: 'root',
  rootName: 'Audiobooks',
  books,
  failedFolderIds: [],
  errorMessages: [],
  foldersVisited: books.length + 1,
  ...overrides,
});

/** A watch set; a scan that should store a change token carries one. */
export const watchOf = (
  folders: string[],
  items: Record<string, string> = {},
  rootOwnedByMe = true,
): DriveWatchSet => ({ folders, items, rootOwnedByMe });

export const cacheOf = (
  scan: DriveScanResult,
  overrides: Partial<DriveScanCache> = {},
): DriveScanCache => ({
  version: 1,
  scannedAt: 1,
  scan,
  appliedGroups: {},
  mp4: {},
  ...overrides,
});

export const book = (hash: string, overrides: Partial<Book> = {}): Book => ({
  hash,
  format: 'EPUB',
  title: `Book ${hash}`,
  author: 'A',
  createdAt: 1,
  updatedAt: 1,
  ...overrides,
});
