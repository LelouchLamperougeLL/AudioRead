// @vitest-environment node
import { afterEach, beforeEach, describe, test, expect, vi } from 'vitest';
import type { EnvConfigType } from '@/services/environment';
import type { Book } from '@/types/book';

vi.mock('@/services/environment', () => ({
  isTauriAppPlatform: () => false,
}));

import { useLibraryStore } from '@/store/libraryStore';
import { driveBookHash } from '@/utils/drive';
import { book } from '../services/driveLibrary/driveTestUtils';

const local = book('n1');
const stubBook = book(driveBookHash('f0'), { format: 'GDRIVE', filePath: 'gdrive://f0' });
const copy = book('c1', { driveBook: driveBookHash('f0') });
const visible = () => useLibraryStore.getState().visibleLibrary.map((b) => b.hash);

describe('libraryStore Drive shelf visibility', () => {
  test('a hidden Drive shelf keeps Drive books and copies off visibleLibrary, across reloads', () => {
    useLibraryStore.getState().setDriveShelfHidden(false);
    useLibraryStore.getState().setLibrary([local, stubBook, copy]);
    expect(visible()).toEqual(['n1', stubBook.hash]);

    useLibraryStore.getState().setDriveShelfHidden(true);
    expect(visible()).toEqual(['n1']);
    useLibraryStore.getState().setLibrary([local, stubBook, copy]);
    expect(visible()).toEqual(['n1']);
    expect(useLibraryStore.getState().library).toHaveLength(3);

    useLibraryStore.getState().setDriveShelfHidden(false);
    expect(visible()).toEqual(['n1', stubBook.hash]);
  });

  test('driveShelfHidden defaults to false', () => {
    expect(useLibraryStore.getInitialState().driveShelfHidden).toBe(false);
  });

  describe('with the Drive shelf hidden, every library write keeps Drive books off visibleLibrary', () => {
    const envConfig = {
      getAppService: async () => ({ saveLibraryBooks: async () => {} }),
    } as unknown as EnvConfigType;
    beforeEach(() => {
      useLibraryStore.getState().setDriveShelfHidden(true);
      useLibraryStore.getState().setLibrary([local, stubBook, copy]);
    });
    afterEach(() => useLibraryStore.getState().setDriveShelfHidden(false));

    test('updateBookProgress', () => {
      useLibraryStore.getState().updateBookProgress(stubBook.hash, [1, 10], 'reading');
      useLibraryStore.getState().updateBookProgress('n1', [1, 10], 'reading');
      expect(visible()).toEqual(['n1']);
      expect(useLibraryStore.getState().library).toHaveLength(3);
    });

    test('updateBook', async () => {
      await useLibraryStore.getState().updateBook(envConfig, { ...stubBook, title: 'Renamed' });
      await useLibraryStore.getState().updateBook(envConfig, { ...local, title: 'Renamed' });
      expect(visible()).toEqual(['n1']);
      expect(useLibraryStore.getState().library).toHaveLength(3);
    });

    test('updateBooks', async () => {
      await useLibraryStore
        .getState()
        .updateBooks(envConfig, [{ ...stubBook, title: 'Renamed' }, book('n2')]);
      expect(visible()).toEqual(['n1', 'n2']);
      expect(useLibraryStore.getState().library).toHaveLength(4);
    });
  });

  test('the group list leaves out the groups only hidden Drive books carry, and gets them back', () => {
    const grouped = (hash: string, groupName: string, extra: Partial<Book> = {}) =>
      book(hash, { groupName, ...extra });
    useLibraryStore.getState().setDriveShelfHidden(false);
    useLibraryStore
      .getState()
      .setLibrary([
        grouped('n1', 'Mine'),
        grouped(stubBook.hash, 'Cosmere/Stormlight', { format: 'GDRIVE' }),
        grouped('c1', 'Cosmere/Stormlight', { driveBook: stubBook.hash }),
      ]);
    const names = () =>
      useLibraryStore
        .getState()
        .getGroups()
        .map((g) => g.name);
    expect(names()).toEqual(['Cosmere', 'Cosmere/Stormlight', 'Mine']);

    useLibraryStore.getState().setDriveShelfHidden(true);
    expect(names()).toEqual(['Mine']);

    useLibraryStore.getState().setDriveShelfHidden(false);
    expect(names()).toEqual(['Cosmere', 'Cosmere/Stormlight', 'Mine']);
  });
});
