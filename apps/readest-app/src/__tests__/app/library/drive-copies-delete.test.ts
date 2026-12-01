// @vitest-environment happy-dom
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';
import { useLibraryStore } from '@/store/libraryStore';
import { purgeDriveCopies } from '@/app/library/utils/driveCopies';

const make = (hash: string, extra: Partial<Book> = {}): Book => ({
  hash,
  title: `Book ${hash}`,
  author: 'Writer',
  format: 'EPUB',
  createdAt: 1,
  updatedAt: 1,
  ...extra,
});

const stub = make('stub', { format: 'GDRIVE', filePath: 'gdrive://folder' });
const copyA = make('copy-a', { driveBook: 'stub' });
const copyB = make('copy-b', { driveBook: 'stub' });
const otherCopy = make('other-copy', { driveBook: 'other-stub' });
const plain = make('plain');

const deleteBook = vi.fn(async (_book: Book, _action: string) => {});
const saveLibraryBooks = vi.fn(async (_books: Book[]) => {});
const appService = { deleteBook, saveLibraryBooks } as unknown as AppService;

beforeEach(() => {
  deleteBook.mockClear();
  saveLibraryBooks.mockClear();
  useLibraryStore.getState().setLibrary([stub, copyA, copyB, otherCopy, plain]);
});

describe('purgeDriveCopies', () => {
  it('purges the files of every copy of the stub and drops their rows', async () => {
    await purgeDriveCopies(appService, stub);

    expect(deleteBook.mock.calls.map(([book, action]) => [book.hash, action])).toEqual([
      ['copy-a', 'purge'],
      ['copy-b', 'purge'],
    ]);
    const hashes = useLibraryStore.getState().library.map((b) => b.hash);
    expect(hashes).toEqual(['stub', 'other-copy', 'plain']);
    expect(saveLibraryBooks).toHaveBeenCalledOnce();
    expect(saveLibraryBooks.mock.calls[0]![0].map((b) => b.hash)).toEqual([
      'stub',
      'other-copy',
      'plain',
    ]);
  });

  it('leaves the library alone when the stub has no copies', async () => {
    await purgeDriveCopies(appService, plain);

    expect(deleteBook).not.toHaveBeenCalled();
    expect(saveLibraryBooks).not.toHaveBeenCalled();
    expect(useLibraryStore.getState().library).toHaveLength(5);
  });
});
