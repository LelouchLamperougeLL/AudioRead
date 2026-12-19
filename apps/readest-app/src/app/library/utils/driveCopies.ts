import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';
import { useBookDataStore } from '@/store/bookDataStore';
import { useLibraryStore } from '@/store/libraryStore';
import { clearCopyStamps } from '@/services/driveLibrary/state';

/** Whether any edition of a Drive library book is downloaded, current or stale. */
export const hasDriveCopies = (library: Book[], stubHash: string): boolean =>
  library.some((book) => book.driveBook === stubHash && !book.deletedAt);

/**
 * "Remove offline copies": purge a Drive book's downloads and forget their
 * version stamps. The stub, its saved positions and the Drive files stay.
 */
export const removeDriveCopies = async (appService: AppService, stub: Book): Promise<void> => {
  await purgeDriveCopies(appService, stub);
  await clearCopyStamps(appService, stub.hash);
};

/**
 * Hard-remove every downloaded copy of a Drive library book: purge its files,
 * then drop the rows. Copies never reach file sync, so they get no tombstone.
 */
export const purgeDriveCopies = async (appService: AppService, stub: Book): Promise<void> => {
  const { library, setLibrary } = useLibraryStore.getState();
  const copies = library.filter((book) => book.driveBook === stub.hash);
  if (copies.length === 0) return;
  for (const copy of copies) {
    await appService.deleteBook(copy, 'purge');
    // A re-download gets the same hash: drop the parsed book and config.
    useBookDataStore.getState().clearBookData(copy.hash);
  }
  const remaining = useLibraryStore
    .getState()
    .library.filter((book) => book.driveBook !== stub.hash);
  setLibrary(remaining);
  await appService.saveLibraryBooks(remaining, { remove: copies.map((copy) => copy.hash) });
};
