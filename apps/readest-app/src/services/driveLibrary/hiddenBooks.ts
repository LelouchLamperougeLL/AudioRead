/**
 * Delete on a Vault book hides its stub instead of removing anything: the book
 * stays in Google Drive and its downloaded copies keep their notes. Settings
 * lists the hidden stubs and brings them back.
 */
import { useLibraryStore } from '@/store/libraryStore';
import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';
import { isDriveBook } from '@/utils/drive';
import { saveLibrary } from './library';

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

export const showVaultBook = async (appService: AppService, hash: string): Promise<void> => {
  const { library } = useLibraryStore.getState();
  const hidden = library.find((b) => b.hash === hash && isDriveBook(b) && !!b.deletedAt);
  if (!hidden) return;
  const now = Date.now();
  await saveLibrary(
    appService,
    library.map((b) => (b === hidden ? { ...b, deletedAt: null, updatedAt: now } : b)),
  );
};
