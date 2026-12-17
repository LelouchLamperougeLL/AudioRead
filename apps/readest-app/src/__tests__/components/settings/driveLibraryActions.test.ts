import { afterEach, describe, expect, it, vi } from 'vitest';
import type { TranslationFunc } from '@/hooks/useTranslation';
import type { AppService } from '@/types/system';

vi.mock('@/services/driveLibrary/library', () => ({ syncDriveLibrary: vi.fn() }));

import { DriveApiError } from '@/services/driveLibrary/driveApi';
import { syncDriveLibrary } from '@/services/driveLibrary/library';
import {
  canScanDriveLibrary,
  describeDriveSyncOutcome,
  drivePickerConnectRow,
  googleAccountRow,
  runDriveLibrarySync,
} from '@/components/settings/integrations/driveLibraryActions';
import { eventDispatcher } from '@/utils/event';

describe('canScanDriveLibrary', () => {
  it('scans whenever Google is connected with drive.readonly, whether or not a folder is chosen', () => {
    expect(
      canScanDriveLibrary({ connected: true, driveReadonly: true, needsReconnect: false }),
    ).toBe(true);
  });

  it('asks for the account when not connected, drive.readonly is missing or the state is unknown', () => {
    expect(
      canScanDriveLibrary({ connected: false, driveReadonly: false, needsReconnect: false }),
    ).toBe(false);
    expect(
      canScanDriveLibrary({ connected: true, driveReadonly: false, needsReconnect: false }),
    ).toBe(false);
    expect(canScanDriveLibrary(null)).toBe(false);
  });

  it('a grant that needs a reconnect cannot scan', () => {
    expect(
      canScanDriveLibrary({ connected: true, driveReadonly: true, needsReconnect: true }),
    ).toBe(false);
  });
});

describe('googleAccountRow', () => {
  const live = { connected: true, needsReconnect: false };
  const row = (p: Partial<Parameters<typeof googleAccountRow>[0]>) =>
    googleAccountRow({ connection: live, webSessionExpired: false, ...p });

  it('no account offers Connect', () => {
    expect(row({})).toEqual({ kind: 'connect' });
  });
  it('an expired grant offers Reconnect', () => {
    expect(
      row({
        accountLabel: 'm@example.com',
        connection: { connected: true, needsReconnect: true },
      }),
    ).toEqual({ kind: 'reconnect', reason: 'expired' });
  });
  it('an account name with no stored grant offers Reconnect', () => {
    expect(
      row({
        accountLabel: 'm@example.com',
        connection: { connected: false, needsReconnect: false },
      }),
    ).toEqual({ kind: 'reconnect', reason: 'no-grant' });
  });
  it('a hidden not-member shelf offers Reconnect', () => {
    expect(row({ accountLabel: 'm@example.com', libraryHidden: 'not-member' })).toEqual({
      kind: 'reconnect',
      reason: 'not-member',
    });
  });
  it('the web build keeps its own session check', () => {
    expect(
      row({ accountLabel: 'm@example.com', connection: null, webSessionExpired: true }),
    ).toEqual({ kind: 'reconnect', reason: 'expired' });
    expect(row({ accountLabel: 'm@example.com', connection: null })).toEqual({
      kind: 'connected',
    });
  });
  it('a live grant is connected', () => {
    expect(row({ accountLabel: 'm@example.com' })).toEqual({ kind: 'connected' });
  });
});

describe('drivePickerConnectRow', () => {
  it.each([
    [null, 'connect'],
    [{ connected: false, needsReconnect: false }, 'connect'],
    [{ connected: true, needsReconnect: true }, 'reconnect'],
    [{ connected: true, needsReconnect: false }, 'none'],
  ] as const)('the picker connect row for %o is %s', (state, kind) => {
    expect(drivePickerConnectRow(state)).toBe(kind);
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

  it('logs a rate-limited Drive error without its response body', async () => {
    const SENTINEL = 'SENTINEL-VAULT-FOLDER-ID';
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    vi.mocked(syncDriveLibrary).mockRejectedValue(
      new DriveApiError(403, 'Drive list failed (403)', {
        detail: `{"error":"${SENTINEL}"}`,
        rateLimited: true,
      }),
    );
    vi.spyOn(eventDispatcher, 'dispatch').mockResolvedValue(undefined);

    await runDriveLibrarySync({} as AppService, identity);

    expect(warn.mock.calls.length).toBeGreaterThan(0);
    for (const args of warn.mock.calls) {
      expect(JSON.stringify(args)).not.toContain(SENTINEL);
      expect(args.some((arg) => arg instanceof DriveApiError)).toBe(false);
    }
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
