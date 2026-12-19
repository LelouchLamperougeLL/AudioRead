// @vitest-environment happy-dom
import { describe, expect, it, vi } from 'vitest';
import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';
import { removeDriveCopies } from '@/app/library/utils/driveCopies';
import {
  getAudioPosition,
  getCopyStamp,
  saveAudioPosition,
  setCopyStamp,
} from '@/services/driveLibrary/state';
import { type BookData, useBookDataStore } from '@/store/bookDataStore';
import { useLibraryStore } from '@/store/libraryStore';
import { createFakeAppService } from '../../services/driveLibrary/driveTestUtils';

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
const copy = make('copy-a', { driveBook: 'stub' });

describe('removeDriveCopies', () => {
  it('removeDriveCopies removes the copies, keeps the stub and the audio positions', async () => {
    const fake = createFakeAppService();
    const deleteBook = vi.fn(async (_book: Book, _action: string) => {});
    const appService = { ...fake.appService, deleteBook } as unknown as AppService;
    useLibraryStore.getState().setLibrary([stub, copy]);
    await saveAudioPosition(appService, 'stub', 'm4b-1', { positionSec: 30, durationSec: 100 });
    await setCopyStamp(appService, 'stub', 'epub-1', { md5Checksum: 'md5-1' });

    await removeDriveCopies(appService, stub);

    expect(deleteBook.mock.calls.map(([book, action]) => [book.hash, action])).toEqual([
      ['copy-a', 'purge'],
    ]);
    expect(useLibraryStore.getState().library.map((b) => b.hash)).toEqual(['stub']);
    expect(await getAudioPosition(appService, 'stub', 'm4b-1')).toMatchObject({
      positionSec: 30,
      durationSec: 100,
    });
    expect(await getCopyStamp(appService, 'stub', 'epub-1')).toBeNull();
  });

  // A re-download gets the same hash, so a parsed book left in the store would
  // serve the new file.
  it('drops the cached book data of each purged copy', async () => {
    const appService = {
      ...createFakeAppService().appService,
      deleteBook: vi.fn(async () => {}),
    } as unknown as AppService;
    // No dash in the hash: the store keys on what comes before one.
    useLibraryStore.getState().setLibrary([stub, make('cached', { driveBook: 'stub' })]);
    useBookDataStore.setState({
      booksData: { cached: {} as BookData, other: {} as BookData },
    });

    await removeDriveCopies(appService, stub);

    expect(useBookDataStore.getState().getBookData('cached')).toBeNull();
    expect(useBookDataStore.getState().getBookData('other')).not.toBeNull();
  });
});
