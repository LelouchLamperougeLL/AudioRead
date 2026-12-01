import { describe, expect, it, vi } from 'vitest';

import { searchLibraryBooks } from '@/services/librarySearchService';
import type { Book, LibrarySearchConfig } from '@/types/book';
import type { AppService } from '@/types/system';

const stub: Book = {
  hash: 'drive-stub',
  format: 'GDRIVE',
  filePath: 'gdrive://folder',
  title: 'Drive Book',
  author: 'Writer',
  createdAt: 1,
  updatedAt: 1,
};

const config: LibrarySearchConfig = {
  scope: 'book',
  mode: 'contains',
  matchCase: false,
  matchDiacritics: false,
};

describe('searchLibraryBooks with a Drive stub', () => {
  it('skips the stub without probing for a file or an index', async () => {
    const service = {
      getBookFileSize: vi.fn(async () => 123),
      databaseExists: vi.fn(async () => true),
      loadBookContent: vi.fn(),
      resolveNativeBookFilePath: vi.fn(),
      loadBookNav: vi.fn(),
      deleteDatabase: vi.fn(),
      openDatabase: vi.fn(),
    } as unknown as Pick<
      AppService,
      | 'databaseExists'
      | 'deleteDatabase'
      | 'getBookFileSize'
      | 'loadBookContent'
      | 'resolveNativeBookFilePath'
      | 'loadBookNav'
      | 'openDatabase'
    >;
    const events = [];
    for await (const event of searchLibraryBooks(service, [stub], 'needle', { config })) {
      events.push(event);
    }

    expect(events).toContainEqual(
      expect.objectContaining({ type: 'book-skipped', book: stub, reason: 'unavailable' }),
    );
    expect(events.at(-1)).toMatchObject({ type: 'completed', skippedBooks: 1, searchedBooks: 0 });
    expect(service.getBookFileSize).not.toHaveBeenCalled();
    expect(service.loadBookContent).not.toHaveBeenCalled();
  });
});
