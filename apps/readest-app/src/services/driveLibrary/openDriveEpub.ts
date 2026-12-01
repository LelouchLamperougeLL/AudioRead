/**
 * Open a Drive EPUB edition: download it if there is no current copy, keep the
 * hidden copy record (format EPUB, driveBook = the stub's hash), and return it
 * for the reader (`navigateToReader(router, [copy.hash])`).
 *
 * CONTRACT STUB written by the lead: the integration engineer implements it.
 */
import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';

export const openDriveEpub = async (
  _appService: AppService,
  _stub: Book,
  _epubKey: string,
  _opts?: { onProgress?: (loaded: number, total: number) => void; signal?: AbortSignal },
): Promise<Book> => {
  throw new Error('openDriveEpub: not implemented');
};
