import { afterEach, describe, expect, it, vi } from 'vitest';
import type { TranslationFunc } from '@/hooks/useTranslation';
import type { AppService } from '@/types/system';

vi.mock('@/services/driveLibrary/library', () => ({ syncDriveLibrary: vi.fn() }));

import { syncDriveLibrary } from '@/services/driveLibrary/library';
import {
  canScanDriveLibrary,
  describeDriveSyncOutcome,
  runDriveLibrarySync,
} from '@/components/settings/integrations/driveLibraryActions';
import { eventDispatcher } from '@/utils/event';

describe('canScanDriveLibrary', () => {
  it('scans whenever Google is connected with drive.readonly, whether or not a folder is chosen', () => {
    expect(canScanDriveLibrary({ connected: true, driveReadonly: true })).toBe(true);
  });

  it('asks for the account when not connected, drive.readonly is missing or the state is unknown', () => {
    expect(canScanDriveLibrary({ connected: false, driveReadonly: false })).toBe(false);
    expect(canScanDriveLibrary({ connected: true, driveReadonly: false })).toBe(false);
    expect(canScanDriveLibrary(null)).toBe(false);
  });
});

const OFFLINE_LINE = 'Could not reach Google Drive. Check your connection and try again.';
const identity = ((key: string) => key) as TranslationFunc;

describe('describeDriveSyncOutcome', () => {
  it('warns that the sign-in expired for needs-reconnect', () => {
    expect(describeDriveSyncOutcome(identity, { status: 'needs-reconnect' })).toEqual({
      type: 'warning',
      message: 'Google sign-in expired. Reconnect Google Drive.',
    });
  });

  it('says the books are hidden, not deleted, for not-member', () => {
    expect(describeDriveSyncOutcome(identity, { status: 'not-member' })).toEqual({
      type: 'warning',
      message:
        "This Google account is not on this build's Vault list. Your Drive books are hidden, not deleted.",
    });
  });

  it('gives an error its kind as a short line', () => {
    expect(describeDriveSyncOutcome(identity, { status: 'error', kind: 'offline' })).toEqual({
      type: 'error',
      message: OFFLINE_LINE,
    });
  });
});

describe('runDriveLibrarySync', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('toasts the offline line when the scan rejects with a network error', async () => {
    vi.spyOn(console, 'warn').mockImplementation(() => {});
    vi.mocked(syncDriveLibrary).mockRejectedValue(new TypeError('Failed to fetch'));
    const dispatch = vi.spyOn(eventDispatcher, 'dispatch').mockResolvedValue(undefined);

    const outcome = await runDriveLibrarySync({} as AppService, identity);

    expect(outcome).toEqual({ status: 'error', kind: 'offline' });
    const messages = dispatch.mock.calls.map(
      ([, detail]) => (detail as { message: string }).message,
    );
    expect(messages).toEqual(['Scanning Google Drive…', OFFLINE_LINE]);
  });

  it('shows no outcome toast for a scan cancelled by a disconnect', async () => {
    vi.mocked(syncDriveLibrary).mockResolvedValue({ status: 'cancelled' });
    const dispatch = vi.spyOn(eventDispatcher, 'dispatch').mockResolvedValue(undefined);
    const _ = ((key: string) => key) as TranslationFunc;

    const outcome = await runDriveLibrarySync({} as AppService, _);

    expect(outcome).toEqual({ status: 'cancelled' });
    const messages = dispatch.mock.calls.map(
      ([, detail]) => (detail as { message: string }).message,
    );
    expect(messages).toEqual(['Scanning Google Drive…']);
  });
});
