// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Book } from '@/types/book';
import { useLibraryStore } from '@/store/libraryStore';
import { eventDispatcher } from '@/utils/event';

const removeDriveCopies = vi.hoisted(() => vi.fn(async () => {}));
const openBook = vi.hoisted(() => vi.fn());
// The Linux in-app menu renders the items in the DOM; no native menu needed.
const appService = vi.hoisted(() => ({
  hasContextMenu: true,
  isLinuxApp: true,
  isAndroidApp: false,
  isMobileApp: false,
}));

vi.mock('@/app/library/utils/driveCopies', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/app/library/utils/driveCopies')>()),
  removeDriveCopies,
}));
vi.mock('@tauri-apps/api/menu', () => ({ Menu: { new: vi.fn() }, MenuItem: { new: vi.fn() } }));
vi.mock('@/context/EnvContext', () => ({ useEnv: () => ({ envConfig: {}, appService }) }));
vi.mock('@/store/settingsStore', () => ({ useSettingsStore: () => ({ settings: {} }) }));
vi.mock('@/hooks/useTranslation', () => ({ useTranslation: () => (text: string) => text }));
vi.mock('@/app/library/hooks/useOpenBook', () => ({ useOpenBook: () => ({ openBook }) }));
vi.mock('@/app/library/components/BookItem', () => ({ default: () => null }));
vi.mock('@/app/library/components/GroupItem', () => ({ default: () => null }));

const BookshelfItem = (await import('@/app/library/components/BookshelfItem')).default;

const stub: Book = {
  hash: 'stub',
  format: 'GDRIVE',
  title: 'Dune',
  author: 'Frank Herbert',
  createdAt: 0,
  updatedAt: 0,
};
const copy: Book = { ...stub, hash: 'copy', format: 'EPUB', driveBook: 'stub' };

const rightClick = async () => {
  fireEvent.contextMenu(screen.getByRole('button', { name: 'Dune' }));
  await screen.findByRole('menuitem', { name: 'Delete' });
};
const openMenu = async (item: Book, library: Book[]) => {
  useLibraryStore.getState().setLibrary(library);
  render(
    <BookshelfItem
      mode='grid'
      item={item}
      coverFit='crop'
      isSelectMode={false}
      itemSelected={false}
      transferProgress={null}
      setLoading={vi.fn()}
      toggleSelection={vi.fn()}
      handleGroupBooks={vi.fn()}
      handleBookUpload={vi.fn()}
      handleBookDownload={vi.fn()}
      handleBookDelete={vi.fn()}
      handleSetSelectMode={vi.fn()}
      handleShowDetailsBook={vi.fn()}
      handleLibraryNavigation={vi.fn()}
      handleUpdateReadingStatus={vi.fn()}
      showTimeRemaining={false}
    />,
  );
  await rightClick();
};
const menuItem = () => screen.queryByRole('menuitem', { name: 'Remove offline copies' });
const openConfirm = async () => {
  await openMenu(stub, [stub, copy]);
  fireEvent.click(menuItem()!);
};

beforeEach(() => {
  vi.clearAllMocks();
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('Remove offline copies in the book menu', () => {
  it('is offered only for a Drive book with a live copy', async () => {
    await openMenu(stub, [stub, copy]);
    expect(menuItem()).not.toBeNull();
    cleanup();

    await openMenu(stub, [stub]);
    expect(menuItem()).toBeNull();
    cleanup();

    await openMenu(stub, [stub, { ...copy, deletedAt: 1 }]);
    expect(menuItem()).toBeNull();
    cleanup();

    await openMenu({ ...stub, format: 'EPUB' }, [stub, copy]);
    expect(menuItem()).toBeNull();
  });

  it('removes only after the confirm', async () => {
    await openConfirm();
    expect(screen.getByText('Remove offline copies?')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(screen.queryByText('Remove offline copies?')).toBeNull();
    expect(removeDriveCopies).not.toHaveBeenCalled();

    // The context menu handler is throttled.
    await new Promise((resolve) => setTimeout(resolve, 150));
    await rightClick();
    fireEvent.click(menuItem()!);
    await act(async () => fireEvent.click(screen.getByRole('button', { name: 'Remove' })));

    expect(removeDriveCopies).toHaveBeenCalledWith(appService, stub);
    expect(screen.queryByText('Remove offline copies?')).toBeNull();
  });

  it('shows an error toast when the removal fails', async () => {
    vi.spyOn(console, 'warn').mockImplementation(() => {});
    const dispatch = vi.spyOn(eventDispatcher, 'dispatch');
    removeDriveCopies.mockRejectedValueOnce(new Error('disk'));
    await openConfirm();

    fireEvent.click(screen.getByRole('button', { name: 'Remove' }));

    await waitFor(() =>
      expect(dispatch).toHaveBeenCalledWith('toast', {
        type: 'error',
        message: 'Failed to remove the offline copies',
      }),
    );
  });

  it('ignores Enter on the shelf item while the confirm is open', async () => {
    await openConfirm();

    fireEvent.keyDown(screen.getByRole('button', { name: 'Dune' }), { key: 'Enter' });

    expect(openBook).not.toHaveBeenCalled();
    expect(removeDriveCopies).not.toHaveBeenCalled();
    expect(screen.getByText('Remove offline copies?')).toBeTruthy();
  });
});
