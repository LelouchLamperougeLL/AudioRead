// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('@/services/driveLibrary/library', () => ({ cancelDriveScan: vi.fn() }));
vi.mock('@/hooks/useTranslation', () => ({
  useTranslation: () => (key: string, options?: Record<string, number | string>) =>
    key.replace('{{count}}', String(options?.['count'])),
}));

import DriveScanBanner, { driveScanBanner } from '@/app/library/components/DriveScanBanner';
import type { TranslationFunc } from '@/hooks/useTranslation';
import { cancelDriveScan, type DriveSyncOutcome } from '@/services/driveLibrary/library';
import { useDriveLibraryStore } from '@/store/driveLibraryStore';

const _: TranslationFunc = (key, options) => key.replace('{{count}}', String(options?.['count']));

const EXPIRED_LINE = 'Google sign-in expired. Reconnect Google Drive.';
const OFFLINE_LINE = 'Could not reach Google Drive. Check your connection and try again.';
const BUSY_LINE = 'Google Drive is busy. Try again in a few minutes.';

const model = (lastOutcome: DriveSyncOutcome | null, scanning = false, foldersVisited = 0) =>
  driveScanBanner({ scanning, foldersVisited, lastOutcome }, _);

describe('driveScanBanner', () => {
  it('counts the folders while scanning, over an earlier failure', () => {
    expect(model({ status: 'needs-reconnect' }, true, 42)).toEqual({
      kind: 'scanning',
      text: 'Scanning Google Drive… 42 folders',
    });
  });

  it('offers a reconnect for an expired sign-in', () => {
    expect(model({ status: 'needs-reconnect' })).toEqual({
      kind: 'failed',
      text: EXPIRED_LINE,
      action: 'reconnect',
    });
  });

  it('offers a retry with the line of the error kind', () => {
    expect(model({ status: 'error', kind: 'offline' })).toEqual({
      kind: 'failed',
      text: OFFLINE_LINE,
      action: 'retry',
    });
  });

  it.each<DriveSyncOutcome | null>([
    { status: 'ok', books: 3, hadErrors: false },
    { status: 'ok', books: 3, hadErrors: true },
    { status: 'cancelled' },
    { status: 'not-member' },
    { status: 'no-folder' },
    null,
  ])('shows nothing for %o', (outcome) => {
    expect(model(outcome)).toBeNull();
  });
});

describe('DriveScanBanner', () => {
  const onReconnect = vi.fn();
  const onRetry = vi.fn();
  const renderBanner = () =>
    render(<DriveScanBanner onReconnect={onReconnect} onRetry={onRetry} />);
  const record = (outcome: DriveSyncOutcome) =>
    act(() => useDriveLibraryStore.getState().setLastOutcome(outcome));
  const press = (name: string) => fireEvent.click(screen.getByRole('button', { name }));
  // The failure line is also in the hidden live region; this finds the visible one.
  const shown = (line: string) => screen.queryByText(line, { ignore: '[role="status"]' });

  beforeEach(() => {
    vi.clearAllMocks();
    useDriveLibraryStore.setState({
      scanning: false,
      foldersVisited: 0,
      lastOutcome: null,
      dismissedOutcomeKey: null,
    });
  });

  afterEach(cleanup);

  it('cancels the running scan', () => {
    useDriveLibraryStore.setState({ scanning: true, foldersVisited: 7 });
    renderBanner();

    expect(screen.getByText('Scanning Google Drive… 7 folders')).toBeTruthy();
    press('Cancel');

    expect(cancelDriveScan).toHaveBeenCalledTimes(1);
  });

  it('reconnects from an expired sign-in', () => {
    renderBanner();
    record({ status: 'needs-reconnect' });

    press('Reconnect');

    expect(onReconnect).toHaveBeenCalledTimes(1);
    expect(onRetry).not.toHaveBeenCalled();
  });

  it('retries after an error', () => {
    renderBanner();
    record({ status: 'error', kind: 'offline' });

    press('Try again');

    expect(onRetry).toHaveBeenCalledTimes(1);
    expect(onReconnect).not.toHaveBeenCalled();
  });

  it('stays dismissed when the same failure is recorded again', () => {
    renderBanner();
    record({ status: 'error', kind: 'offline' });
    press('Dismiss');
    expect(shown(OFFLINE_LINE)).toBeNull();

    record({ status: 'error', kind: 'offline' });

    expect(shown(OFFLINE_LINE)).toBeNull();
  });

  it('stays dismissed when the library page mounts again', () => {
    const first = renderBanner();
    record({ status: 'needs-reconnect' });
    press('Dismiss');
    first.unmount();

    renderBanner();
    expect(shown(EXPIRED_LINE)).toBeNull();

    record({ status: 'error', kind: 'offline' });
    expect(shown(OFFLINE_LINE)).toBeTruthy();
  });

  it('ends a dismissal for another outcome recorded while the page is away', () => {
    const first = renderBanner();
    record({ status: 'needs-reconnect' });
    press('Dismiss');
    first.unmount();

    record({ status: 'ok', books: 3, hadErrors: false });
    record({ status: 'needs-reconnect' });
    renderBanner();

    expect(shown(EXPIRED_LINE)).toBeTruthy();
  });

  it('announces a failure through a live region that was there before it', () => {
    renderBanner();
    const live = screen.getByRole('status');
    expect(live.textContent).toBe('');

    // The folder count changes at every folder, so a scan announces nothing.
    act(() => useDriveLibraryStore.getState().setScanning(true));
    act(() => useDriveLibraryStore.getState().setFoldersVisited(7));
    expect(live.textContent).toBe('');

    record({ status: 'needs-reconnect' });
    act(() => useDriveLibraryStore.getState().setScanning(false));
    // getByRole also fails if the visible text has a live role of its own.
    expect(screen.getByRole('status')).toBe(live);
    expect(live.textContent).toBe(EXPIRED_LINE);

    press('Dismiss');
    expect(live.textContent).toBe('');
  });

  it('shows again for an outcome with another key', () => {
    renderBanner();
    record({ status: 'error', kind: 'offline' });
    press('Dismiss');

    record({ status: 'error', kind: 'rate-limited' });
    expect(shown(BUSY_LINE)).toBeTruthy();

    // The other outcome ended the dismissal, so the first failure shows too.
    record({ status: 'error', kind: 'offline' });
    expect(shown(OFFLINE_LINE)).toBeTruthy();
  });

  it('shows a scan after a dismissal, and keeps the same failure hidden after it', () => {
    renderBanner();
    record({ status: 'needs-reconnect' });
    press('Dismiss');

    act(() => useDriveLibraryStore.getState().setScanning(true));
    expect(screen.getByText('Scanning Google Drive… 0 folders')).toBeTruthy();

    record({ status: 'needs-reconnect' });
    act(() => useDriveLibraryStore.getState().setScanning(false));
    expect(shown(EXPIRED_LINE)).toBeNull();
  });
});
