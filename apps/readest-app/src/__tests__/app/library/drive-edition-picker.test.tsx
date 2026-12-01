// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import type { Book } from '@/types/book';
import type { DrivePickerModel } from '@/services/driveLibrary/editions';
import { useDrivePickerStore } from '@/store/drivePickerStore';

const loadDrivePickerModel = vi.hoisted(() => vi.fn());
const openDriveEpub = vi.hoisted(() => vi.fn());
const setLastEdition = vi.hoisted(() => vi.fn(async () => {}));
const syncDriveLibrary = vi.hoisted(() => vi.fn());
const getGoogleConnectionState = vi.hoisted(() => vi.fn());
const navigateToReader = vi.hoisted(() => vi.fn());
const routerPush = vi.hoisted(() => vi.fn());

vi.mock('@/services/driveLibrary/editions', () => ({ loadDrivePickerModel }));
vi.mock('@/services/driveLibrary/openDriveEpub', () => ({ openDriveEpub }));
vi.mock('@/services/driveLibrary/state', () => ({ setLastEdition }));
vi.mock('@/services/driveLibrary/library', () => ({ syncDriveLibrary }));
vi.mock('@/services/sync/providers/gdrive/googleConnection', () => ({
  getGoogleConnectionState,
}));
vi.mock('@/utils/nav', () => ({ navigateToReader }));
vi.mock('@/hooks/useAppRouter', () => ({
  useAppRouter: () => ({ push: routerPush, replace: vi.fn() }),
}));

const appService = { isAndroidApp: false };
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
});
