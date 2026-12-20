/**
 * Open a Drive EPUB edition: download it if there is no current copy, keep the
 * hidden copy record (format EPUB, driveBook = the stub's hash), and return it
 * for the reader (`navigateToReader(router, [copy.hash])`).
 */
import { useBookDataStore } from '@/store/bookDataStore';
import { useLibraryStore } from '@/store/libraryStore';
import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';
import { getCoverFilename, getLocalBookFilename } from '@/utils/book';
import { driveCopyHash, parseDriveBookFilePath } from '@/utils/drive';
import { createDriveApi } from './client';
import { loggableError } from './driveApi';
import { findCurrentCopy } from './editions';
import { appTextStore, loadScanCache } from './scanCache';
import { getDriveBookState, setCopyStamp, setLastEdition } from './state';

/** Best effort: the copy shows the stub's cover wherever the reader shows one. */
const copyStubCover = async (appService: AppService, stub: Book, copy: Book): Promise<void> => {
  try {
    if (!(await appService.exists(getCoverFilename(stub), 'Books'))) return;
    await appService.copyFile(getCoverFilename(stub), 'Books', getCoverFilename(copy), 'Books');
    copy.coverHash = await appService.computeCoverHash(copy);
    copy.coverImageUrl = await appService.generateCoverImageUrl(copy);
  } catch (error) {
    console.warn('[DriveLibrary] copy cover failed', loggableError(error));
  }
};

export const openDriveEpub = async (
  appService: AppService,
  stub: Book,
  epubKey: string,
  opts?: { onProgress?: (loaded: number, total: number) => void; signal?: AbortSignal },
): Promise<Book> => {
  const cache = await loadScanCache(appTextStore(appService));
  const folderId = parseDriveBookFilePath(stub.filePath);
  const edition = cache?.scan.books
    .find((b) => b.folderId === folderId)
    ?.epubs.find((e) => e.key === epubKey);
  if (!edition) throw new Error('This edition is no longer in the Drive library. Rescan it.');

  const state = await getDriveBookState(appService, stub.hash);
  let copy = await findCurrentCopy(appService, epubKey, state.copies?.[epubKey], edition.file);
  if (!copy) {
    const hash = driveCopyHash(epubKey);
    const existing = useLibraryStore.getState().library.find((b) => b.hash === hash);
    const now = Date.now();
    // A newer Drive version overwrites the same record and file, so its BookConfig is kept.
    const record: Book = {
      ...existing,
      hash,
      format: 'EPUB',
      title: stub.title,
      sourceTitle: existing?.sourceTitle ?? stub.title,
      author: stub.author,
      driveBook: stub.hash,
      createdAt: existing?.createdAt ?? now,
      updatedAt: now,
      deletedAt: null,
      downloadedAt: now,
    };
    const bytes = await createDriveApi().download(epubKey, {
      onProgress: opts?.onProgress,
      signal: opts?.signal,
    });
    const buffer = bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength);
    await appService.writeFile(getLocalBookFilename(record), 'Books', buffer as ArrayBuffer);
    // An overwritten copy keeps its hash: the old parsed book must not serve it.
    useBookDataStore.getState().clearBookData(hash);
    await copyStubCover(appService, stub, record);
    await setCopyStamp(appService, stub.hash, epubKey, {
      modifiedTime: edition.file.modifiedTime,
      md5Checksum: edition.file.md5Checksum,
    });
    copy = record;
  }
  await setLastEdition(appService, stub.hash, { kind: 'epub', key: epubKey });

  const opened = copy;
  const now = Date.now();
  const library = useLibraryStore.getState().library;
  const books = library.map((b) =>
    b.hash === opened.hash ? opened : b.hash === stub.hash ? { ...b, updatedAt: now } : b,
  );
  if (!library.some((b) => b.hash === opened.hash)) books.push(opened);
  useLibraryStore.getState().setLibrary(books);
  await appService.saveLibraryBooks(books);
  return opened;
};
