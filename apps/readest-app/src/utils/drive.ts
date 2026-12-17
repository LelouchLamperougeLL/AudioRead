import type { Book } from '@/types/book';
import { isAudiobook } from '@/utils/audiobook';
import { md5 } from '@/utils/md5';

/** filePath scheme of a Google Drive library book (format 'GDRIVE'). */
export const DRIVE_BOOK_SCHEME = 'gdrive://';
const DRIVE_FILE_SCHEME = 'gdrive-file://';

export const makeDriveBookFilePath = (folderId: string): string =>
  `${DRIVE_BOOK_SCHEME}${folderId}`;

export const parseDriveBookFilePath = (filePath: string | undefined): string | null =>
  filePath?.startsWith(DRIVE_BOOK_SCHEME) ? filePath.slice(DRIVE_BOOK_SCHEME.length) || null : null;

/** Stable hash of a Drive library book, the same on every device. */
export const driveBookHash = (folderId: string): string => md5(makeDriveBookFilePath(folderId));

/** Stable hash of a downloaded Drive EPUB edition (its own record and BookConfig). */
export const driveCopyHash = (fileId: string): string => md5(`${DRIVE_FILE_SCHEME}${fileId}`);

/** A Google Drive library book stub: opens the edition picker, never has a local file. */
export const isDriveBook = (book: Pick<Book, 'format'>): boolean => book.format === 'GDRIVE';

/** A downloaded Drive EPUB edition: hidden from the shelf, opened through its Drive book. */
export const isDriveCopy = (book: Pick<Book, 'driveBook'>): boolean => !!book.driveBook;

/** Any record the Drive library owns; file sync never touches these. */
export const isDriveRecord = (book: Pick<Book, 'format' | 'driveBook'>): boolean =>
  isDriveBook(book) || isDriveCopy(book);

/** Off every shelf: a hidden EPUB copy always, a Drive book while the Drive shelf is hidden. */
export const isOffShelfDriveRecord = (book: Book, driveShelfHidden: boolean): boolean =>
  isDriveCopy(book) || (driveShelfHidden && isDriveBook(book));

/** A record with no local book file to upload, download or probe. */
export const isRemoteStub = (book: Pick<Book, 'format' | 'metadata'>): boolean =>
  isAudiobook(book) || isDriveBook(book);
