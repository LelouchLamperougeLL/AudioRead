// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import type { Book } from '@/types/book';
import type { DrivePickerModel } from '@/services/driveLibrary/editions';
import { useDrivePickerStore } from '@/store/drivePickerStore';
import { useLibraryStore } from '@/store/libraryStore';
import { eventDispatcher } from '@/utils/event';

const loadDrivePickerModel = vi.hoisted(() => vi.fn());
const openDriveEpub = vi.hoisted(() => vi.fn());
const setLastEdition = vi.hoisted(() => vi.fn(async () => {}));
const clearCopyStamps = vi.hoisted(() => vi.fn(async () => {}));
const syncDriveLibrary = vi.hoisted(() => vi.fn());
const getGoogleConnectionState = vi.hoisted(() => vi.fn());
const navigateToReader = vi.hoisted(() => vi.fn());
const routerPush = vi.hoisted(() => vi.fn());

vi.mock('@/services/driveLibrary/editions', () => ({ loadDrivePickerModel }));
vi.mock('@/services/driveLibrary/openDriveEpub', () => ({ openDriveEpub }));
vi.mock('@/services/driveLibrary/state', () => ({ setLastEdition, clearCopyStamps }));
vi.mock('@/services/driveLibrary/library', () => ({ syncDriveLibrary }));
vi.mock('@/services/sync/providers/gdrive/googleConnection', () => ({
  getGoogleConnectionState,
}));
vi.mock('@/utils/nav', () => ({ navigateToReader }));
vi.mock('@/hooks/useAppRouter', () => ({
  useAppRouter: () => ({ push: routerPush, replace: vi.fn() }),
}));

const deleteBook = vi.hoisted(() => vi.fn(async () => {}));

const appService = { isAndroidApp: false, deleteBook, saveLibraryBooks: vi.fn(async () => {}) };
vi.mock('@/context/EnvContext', () => ({
  useEnv: () => ({ envConfig: {}, appService }),
}));

vi.mock('@/hooks/useTranslation', () => ({
  useTranslation: () => (key: string, opts?: Record<string, unknown>) =>
    key.replace(/\{\{(\w+)\}\}/g, (_m, k: string) => String(opts?.[k] ?? '')),
}));

vi.mock('@/components/Dialog', () => ({
  __esModule: true,
  default: ({
    isOpen,
    header,
    onClose,
    children,
  }: {
    isOpen: boolean;
    header?: React.ReactNode;
    onClose: () => void;
    children: React.ReactNode;
  }) =>
    isOpen ? (
      <div role='dialog'>
        <button type='button' onClick={onClose}>
          Dismiss
        </button>
        {header}
        {children}
      </div>
    ) : null,
}));

import DriveEditionPicker from '@/app/library/components/DriveEditionPicker';

const stub: Book = {
  hash: 'stub-hash',
  format: 'GDRIVE',
  title: 'The Way of Kings',
  author: 'Brandon Sanderson',
  createdAt: 1,
  updatedAt: 1,
};

const copy: Book = { ...stub, hash: 'copy-hash', format: 'EPUB', driveBook: 'stub-hash' };

const model = (over: Partial<DrivePickerModel> = {}): DrivePickerModel => ({
  title: 'The Way of Kings',
  author: 'Brandon Sanderson',
  lastEdition: { kind: 'audio', key: 'm4b-1' },
  epubs: [
    { key: 'epub-1', label: 'Standard', size: 2 * 1024 * 1024, offline: true },
    { key: 'epub-2', label: 'Illustrated', size: 5 * 1024 * 1024, offline: false },
  ],
  audio: [
    {
      key: 'm4b-1',
      label: 'Michael Kramer',
      trackCount: 1,
      size: 900 * 1024 * 1024,
      positionSec: 5400,
      durationSec: 160000,
    },
    { key: 'multi_file', label: 'Full cast', trackCount: 42, size: 1024, durationSec: 7200 },
  ],
  available: true,
  ...over,
});

const openPicker = async (onConnect = vi.fn()) => {
  render(<DriveEditionPicker onConnect={onConnect} />);
  act(() => useDrivePickerStore.getState().open(stub));
  await screen.findByText('Read');
  return { onConnect };
};

beforeEach(() => {
  vi.clearAllMocks();
  useDrivePickerStore.setState({ book: null });
  useLibraryStore.getState().setLibrary([]);
  loadDrivePickerModel.mockResolvedValue(model());
  getGoogleConnectionState.mockResolvedValue({
    connected: true,
    clientSource: 'built-in',
    driveFile: true,
    driveReadonly: true,
  });
});

afterEach(() => {
  cleanup();
});

describe('DriveEditionPicker', () => {
  it('renders the header, the Continue row, EPUB and audio editions', async () => {
    await openPicker();

    expect(screen.getByRole('heading', { name: 'The Way of Kings' })).toBeTruthy();
    expect(screen.getByText('Brandon Sanderson')).toBeTruthy();

    const continueRow = screen.getByRole('button', { name: /Continue/ });
    expect(continueRow.textContent).toContain('Michael Kramer');

    const standard = screen.getByRole('button', { name: /Standard/ });
    expect(standard.textContent).toContain('Offline');
    expect(standard.textContent).toContain('2');
    const illustrated = screen.getByRole('button', { name: /Illustrated/ });
    expect(illustrated.textContent).not.toContain('Offline');

    const kramer = screen.getByRole('button', { name: /^Michael Kramer/ });
    expect(kramer.textContent).toContain('1 track');
    expect(kramer.textContent).toContain('Resume at 1h 30m');
    const cast = screen.getByRole('button', { name: /Full cast/ });
    expect(cast.textContent).toContain('42 tracks');
    expect(cast.textContent).toContain('2h');
  });

  it('downloads an EPUB with inline progress, then opens the reader', async () => {
    let finish: (book: Book) => void = () => {};
    openDriveEpub.mockImplementation(
      (_app, _stub, _key, opts: { onProgress?: (l: number, t: number) => void }) =>
        new Promise<Book>((resolve) => {
          opts.onProgress?.(25, 100);
          finish = resolve;
        }),
    );
    await openPicker();

    fireEvent.click(screen.getByRole('button', { name: /Illustrated/ }));
    expect(openDriveEpub).toHaveBeenCalledWith(
      appService,
      stub,
      'epub-2',
      expect.objectContaining({ signal: expect.any(AbortSignal) }),
    );
    const progress = await screen.findByRole('progressbar');
    expect(progress.getAttribute('value')).toBe('25');
    expect(navigateToReader).not.toHaveBeenCalled();

    await act(async () => finish({ ...stub, hash: 'copy-hash', format: 'EPUB' }));
    await waitFor(() =>
      expect(navigateToReader).toHaveBeenCalledWith(expect.anything(), ['copy-hash']),
    );
    expect(useDrivePickerStore.getState().book).toBeNull();
  });

  it('aborts a running download when the picker closes', async () => {
    let signal: AbortSignal | undefined;
    openDriveEpub.mockImplementation((_a, _s, _k, opts: { signal?: AbortSignal }) => {
      signal = opts.signal;
      return new Promise<Book>(() => {});
    });
    await openPicker();
    fireEvent.click(screen.getByRole('button', { name: /Illustrated/ }));
    fireEvent.click(screen.getByRole('button', { name: 'Dismiss' }));
    expect(signal?.aborted).toBe(true);
  });

  it('sets the last edition, then opens the player for audio', async () => {
    await openPicker();
    fireEvent.click(screen.getByRole('button', { name: /Full cast/ }));

    await waitFor(() => expect(routerPush).toHaveBeenCalledWith('/player?id=stub-hash'));
    expect(setLastEdition).toHaveBeenCalledWith(appService, 'stub-hash', {
      kind: 'audio',
      key: 'multi_file',
    });
    expect(setLastEdition.mock.invocationCallOrder[0]!).toBeLessThan(
      routerPush.mock.invocationCallOrder[0]!,
    );
  });

  it('offers Rescan when the book is not in the scan cache', async () => {
    loadDrivePickerModel.mockResolvedValueOnce(model({ available: false, epubs: [], audio: [] }));
    syncDriveLibrary.mockResolvedValue({ status: 'ok', books: 1, hadErrors: false });
    render(<DriveEditionPicker onConnect={vi.fn()} />);
    act(() => useDrivePickerStore.getState().open(stub));

    fireEvent.click(await screen.findByRole('button', { name: /Rescan/ }));
    await waitFor(() => expect(syncDriveLibrary).toHaveBeenCalledWith(appService, { force: true }));
    await waitFor(() => expect(loadDrivePickerModel).toHaveBeenCalledTimes(2));
  });

  it('offers Connect when Google is not connected', async () => {
    getGoogleConnectionState.mockResolvedValue({
      connected: false,
      clientSource: 'built-in',
      driveFile: false,
      driveReadonly: false,
    });
    const onConnect = vi.fn();
    await openPicker(onConnect);

    fireEvent.click(await screen.findByRole('button', { name: /Connect Google Drive/ }));
    expect(onConnect).toHaveBeenCalledTimes(1);
    expect(useDrivePickerStore.getState().book).toBeNull();
  });

  it('removes the offline copies only after the confirm, then reloads', async () => {
    useLibraryStore.getState().setLibrary([stub, copy]);
    await openPicker();

    fireEvent.click(screen.getByRole('button', { name: 'Remove offline copies' }));
    expect(screen.getByText('Remove offline copies?')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(screen.queryByText('Remove offline copies?')).toBeNull();
    expect(deleteBook).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole('button', { name: 'Remove offline copies' }));
    fireEvent.click(screen.getByRole('button', { name: 'Remove' }));

    await waitFor(() => expect(loadDrivePickerModel).toHaveBeenCalledTimes(2));
    expect(deleteBook).toHaveBeenCalledWith(copy, 'purge');
    expect(clearCopyStamps).toHaveBeenCalledWith(appService, 'stub-hash');
    expect(screen.queryByText('Remove offline copies?')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Remove offline copies' })).toBeNull();
  });

  const confirmRemoval = async () => {
    useLibraryStore.getState().setLibrary([stub, copy]);
    await openPicker();
    fireEvent.click(screen.getByRole('button', { name: 'Remove offline copies' }));
    fireEvent.click(screen.getByRole('button', { name: 'Remove' }));
  };

  it('shows an error toast when the removal fails', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    const dispatch = vi.spyOn(eventDispatcher, 'dispatch');
    deleteBook.mockRejectedValueOnce(new Error('disk'));

    await confirmRemoval();

    await waitFor(() =>
      expect(dispatch).toHaveBeenCalledWith('toast', {
        type: 'error',
        message: 'Failed to remove the offline copies',
      }),
    );
    warn.mockRestore();
    dispatch.mockRestore();
  });

  it('logs failures without the URL their errors name', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    const failure = () => new Error('failed for url (https://a.example/SENTINEL-ID)');
    setLastEdition.mockRejectedValueOnce(failure());
    await openPicker();
    fireEvent.click(screen.getByRole('button', { name: /Full cast/ }));
    await waitFor(() => expect(routerPush).toHaveBeenCalled());

    loadDrivePickerModel.mockRejectedValueOnce(failure());
    act(() => useDrivePickerStore.getState().open(stub));
    await waitFor(() => expect(warn).toHaveBeenCalledTimes(2));
    expect(warn.mock.calls).toEqual([
      ['[drive-library] could not save the last edition', 'Error: failed for url (<url>)'],
      ['[drive-library] picker model failed', 'Error: failed for url (<url>)'],
    ]);
    warn.mockRestore();
  });

  it('disables the edition rows and the Remove row while the removal runs', async () => {
    let finish = () => {};
    deleteBook.mockImplementationOnce(
      () =>
        new Promise<void>((resolve) => {
          finish = resolve;
        }),
    );
    await confirmRemoval();

    const rows = [/Continue/, /^Standard/, /Illustrated/, /Full cast/, /Remove offline copies/];
    const disabled = () =>
      rows.map((name) => (screen.getByRole('button', { name }) as HTMLButtonElement).disabled);
    expect(disabled()).toEqual([true, true, true, true, true]);

    await act(async () => finish());
    await waitFor(() =>
      expect(screen.queryByRole('button', { name: 'Remove offline copies' })).toBeNull(),
    );
    const standard = screen.getByRole('button', { name: /^Standard/ }) as HTMLButtonElement;
    await waitFor(() => expect(standard.disabled).toBe(false));
  });

  it('offers removal for a copy whose EPUB is no longer in the scan', async () => {
    useLibraryStore.getState().setLibrary([stub, copy]);
    loadDrivePickerModel.mockResolvedValue(model({ epubs: [] }));
    await openPicker();

    expect(screen.getByRole('button', { name: 'Remove offline copies' })).toBeTruthy();
  });
});
