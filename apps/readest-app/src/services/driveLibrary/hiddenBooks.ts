/**
 * Delete on a Vault book hides its stub instead of removing anything: the book
 * stays in Google Drive and its downloaded copies keep their notes. Settings
 * lists the hidden stubs and brings them back.
 */
import { useLibraryStore } from '@/store/libraryStore';
import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';
import { isDriveBook } from '@/utils/drive';
import { loadDriveChanges, saveDriveChanges } from './changes';
import { saveLibrary } from './library';
import { appTextStore } from './scanCache';

/** The stub marked deleted. Touches no file, so the downloaded copies stay. */
export const hideVaultBook = (book: Book, now: number): Book => ({
  ...book,
  deletedAt: now,
  updatedAt: now,
});

/**
 * The Vault stubs the user hid. A stub the scan itself tombstoned (the book left
 * Drive) is left out: Show would bring back a book that is gone.
 */
export const listHiddenVaultBooks = (library: Book[], scanTombstones: string[]): Book[] => {
  const gone = new Set(scanTombstones);
  return library.filter((b) => isDriveBook(b) && !!b.deletedAt && !gone.has(b.hash));
};

/**
 * Scans skip a hidden book, so its title and cover may be out of date. The changes token goes
 * first: without it, the next automatic run scans instead of finding nothing changed.
 */
export const showVaultBook = async (appService: AppService, hash: string): Promise<void> => {
  const isHidden = (b: Book) => b.hash === hash && isDriveBook(b) && !!b.deletedAt;
  if (!useLibraryStore.getState().library.some(isHidden)) return;
  const store = appTextStore(appService);
  const changes = await loadDriveChanges(store);
  if (changes) await saveDriveChanges(store, { ...changes, token: null });
  const now = Date.now();
  await saveLibrary(
    appService,
    useLibraryStore
      .getState()
      .library.map((b) => (isHidden(b) ? { ...b, deletedAt: null, updatedAt: now } : b)),
  );
};
