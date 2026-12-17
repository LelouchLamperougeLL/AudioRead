// @vitest-environment node
import { describe, test, expect, vi } from 'vitest';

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
    useLibraryStore.getState().setDriveShelfHidden(false);
    expect(useLibraryStore.getState().driveShelfHidden).toBe(false);
  });
});
