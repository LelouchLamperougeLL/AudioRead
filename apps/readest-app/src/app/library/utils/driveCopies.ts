import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';
import { useLibraryStore } from '@/store/libraryStore';

/**
 * Hard-remove every downloaded copy of a Drive library book: purge its files,
 * then drop the rows. Copies never reach file sync, so they get no tombstone.
 */
export const purgeDriveCopies = async (appService: AppService, stub: Book): Promise<void> => {
  const { library, setLibrary } = useLibraryStore.getState();
  const copies = library.filter((book) => book.driveBook === stub.hash);
  if (copies.length === 0) return;
  for (const copy of copies) await appService.deleteBook(copy, 'purge');
  const remaining = useLibraryStore
    .getState()
    .library.filter((book) => book.driveBook !== stub.hash);
  setLibrary(remaining);
  await appService.saveLibraryBooks(remaining, { remove: copies.map((copy) => copy.hash) });
};
