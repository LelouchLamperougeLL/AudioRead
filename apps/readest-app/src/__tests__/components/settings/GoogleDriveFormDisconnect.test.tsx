// @vitest-environment happy-dom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest';

import type { SystemSettings } from '@/types/settings';
import { useFileSyncStore } from '@/store/fileSyncStore';
import { useLibraryStore } from '@/store/libraryStore';
import { useSettingsStore } from '@/store/settingsStore';

/**
 * Regression for #5062: every provider's Disconnect used to call the old
 * exclusive-provider activation helper, which wrote `enabled: false` to ALL
 * FOUR backend slices (that era's "no third-party provider active" meaning).
 * Under multi-select that silently turns off every OTHER mirror too —
 * disconnecting Google Drive would also stop WebDAV.
 *
 * This renders the real GoogleDriveForm component and clicks its actual
 * Disconnect button (not just the underlying `withCloudProviderEnabled`
 * reducer) so a regression in the component's wiring — not only in the
 * shared helper — would be caught.
 */

const saveSettings = vi.fn(async () => {});
const env = vi.hoisted(() => ({ appService: null as unknown }));

vi.mock('@/context/EnvContext', () => ({
  useEnv: () => ({
    envConfig: { getAppService: async () => ({ saveSettings }) },
    appService: env.appService,
  }),
}));

vi.mock('@/services/driveLibrary/library', () => ({
  hideDriveLibrary: vi.fn(async () => {}),
  removeDriveLibrary: vi.fn(async () => {}),
  saveLibrary: vi.fn(async () => {}),
}));

vi.mock('@/hooks/useTranslation', () => ({
  useTranslation: () => (key: string) => key,
}));

vi.mock('@/utils/settingsSync', () => ({
  broadcastGlobalSettings: vi.fn(),
}));

vi.mock('@/services/sync/providers/gdrive/googleDriveConnect', () => ({
  runGoogleDriveConnect: vi.fn(),
  runGoogleDriveDisconnect: vi.fn(async () => {}),
}));

const liveConnection = {
  connected: true,
  needsReconnect: false,
  clientSource: 'built-in',
  driveFile: true,
  driveReadonly: true,
};
const connectionState = vi.hoisted(() => ({ get: vi.fn() }));

vi.mock('@/services/sync/providers/gdrive/googleConnection', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/sync/providers/gdrive/googleConnection')>()),
  getGoogleConnectionState: connectionState.get,
}));

import GoogleDriveForm from '@/components/settings/integrations/GoogleDriveForm';
import { runGoogleDriveDisconnect } from '@/services/sync/providers/gdrive/googleDriveConnect';
import { hideDriveLibrary, removeDriveLibrary, saveLibrary } from '@/services/driveLibrary/library';
import { eventDispatcher } from '@/utils/event';

const bothEnabled = {
  version: 1,
  webdav: {
    enabled: true,
    serverUrl: 'https://dav.example.com',
    username: 'alice',
    password: 'hunter2',
    rootPath: '/',
  },
  googleDrive: { enabled: true, accountLabel: 'alice@example.com' },
} as unknown as SystemSettings;

beforeEach(() => {
  vi.clearAllMocks();
  connectionState.get.mockReset();
  connectionState.get.mockResolvedValue(liveConnection);
  env.appService = null;
  useSettingsStore.setState({ settings: bothEnabled } as never);
  useLibraryStore.setState({ library: [], libraryLoaded: true } as never);
  useFileSyncStore.setState({ byKind: {}, activeKind: null, lastErrorByKind: {} });
});

afterEach(() => {
  cleanup();
});

describe('GoogleDriveForm disconnect (#5062 regression)', () => {
  test('disconnecting Google Drive leaves WebDAV enabled', async () => {
    render(<GoogleDriveForm />);

    fireEvent.click(screen.getByRole('button', { name: 'Disconnect' }));

    await waitFor(() => {
      expect(useSettingsStore.getState().settings.googleDrive.enabled).toBe(false);
    });

    // The bug: the old disconnect call disabled EVERY backend, not just gdrive.
    expect(useSettingsStore.getState().settings.webdav.enabled).toBe(true);
    // WebDAV's config must also survive untouched (only its own Disconnect tears it down).
    expect(useSettingsStore.getState().settings.webdav.serverUrl).toBe('https://dav.example.com');
  });
});

describe('GoogleDriveForm account row (VAULT-02)', () => {
  test('a grant that needs a reconnect offers Reconnect instead of Disconnect', async () => {
    connectionState.get.mockResolvedValue({ ...liveConnection, needsReconnect: true });
    render(<GoogleDriveForm />);

    expect(await screen.findByRole('button', { name: 'Reconnect' })).toBeTruthy();
    expect(screen.getByText('Google sign-in expired. Reconnect Google Drive.')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Disconnect' })).toBeNull();
  });

  test('the row does not flash Reconnect while the connection state is loading', () => {
    connectionState.get.mockReturnValue(new Promise(() => {}));
    render(<GoogleDriveForm />);

    expect(screen.getByRole('button', { name: 'Disconnect' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Reconnect' })).toBeNull();
  });
});

describe('GoogleDriveForm disconnect failure', () => {
  test('a failing disconnect shows an error toast and keeps the account', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    const dispatch = vi.spyOn(eventDispatcher, 'dispatch');
    vi.mocked(runGoogleDriveDisconnect).mockRejectedValueOnce(
      new Error('revoke failed for url (https://a.example/SENTINEL-ID)'),
    );
    render(<GoogleDriveForm />);

    fireEvent.click(screen.getByRole('button', { name: 'Disconnect' }));

    await waitFor(() => {
      expect(dispatch).toHaveBeenCalledWith('toast', {
        type: 'error',
        message: 'Failed to disconnect',
      });
    });
    expect(dispatch).not.toHaveBeenCalledWith(
      'toast',
      expect.objectContaining({
        message: 'Disconnected. Your Drive books are hidden, not deleted.',
      }),
    );
    expect(useSettingsStore.getState().settings.googleDrive.accountLabel).toBe('alice@example.com');
    expect(warn).toHaveBeenCalledWith(
      '[gdrive] disconnect failed',
      'Error: revoke failed for url (<url>)',
    );
  });
});

describe('GoogleDriveForm keeps Drive data on Disconnect (VAULT-03)', () => {
  const REMOVE_LABEL = 'Remove Drive books from this device';
  const DESCRIPTION =
    'Deletes downloaded Vault books with their highlights and notes, and every audiobook position on this device. Your files in Google Drive are not touched.';
  const driveStub = { hash: 'drive-1', format: 'GDRIVE', title: 'A Vault book' };

  const seedDriveBook = () => {
    env.appService = { id: 'app-service' };
    useLibraryStore.setState({ library: [driveStub], libraryLoaded: true } as never);
  };

  test('Disconnect hides the Drive shelf and deletes nothing', async () => {
    seedDriveBook();
    const dispatch = vi.spyOn(eventDispatcher, 'dispatch');
    render(<GoogleDriveForm />);

    fireEvent.click(screen.getByRole('button', { name: 'Disconnect' }));

    await waitFor(() => {
      expect(dispatch).toHaveBeenCalledWith('toast', {
        type: 'info',
        message: 'Disconnected. Your Drive books are hidden, not deleted.',
      });
    });
    expect(hideDriveLibrary).toHaveBeenCalledWith('disconnected');
    expect(removeDriveLibrary).not.toHaveBeenCalled();
  });

  test('Remove Drive books asks first, and Cancel removes nothing', async () => {
    seedDriveBook();
    render(<GoogleDriveForm />);

    fireEvent.click(screen.getByRole('button', { name: REMOVE_LABEL }));

    expect(screen.getByRole('alert').textContent).toContain(
      `${DESCRIPTION} This cannot be undone.`,
    );
    expect(screen.getByText('Remove Drive books from this device?')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));

    expect(screen.queryByRole('alert')).toBeNull();
    expect(removeDriveLibrary).not.toHaveBeenCalled();
  });

  test('Remove Drive books removes them after the confirm', async () => {
    seedDriveBook();
    render(<GoogleDriveForm />);

    fireEvent.click(screen.getByRole('button', { name: REMOVE_LABEL }));
    expect(removeDriveLibrary).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Remove' }));

    await waitFor(() => {
      expect(removeDriveLibrary).toHaveBeenCalledTimes(1);
    });
    expect(removeDriveLibrary).toHaveBeenCalledWith(env.appService);
  });

  test('failures are logged without the URL their errors name', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    warn.mockClear();
    const failure = () => new Error('failed for url (https://a.example/SENTINEL-ID)');
    vi.mocked(removeDriveLibrary).mockRejectedValueOnce(failure());
    vi.mocked(saveLibrary).mockRejectedValueOnce(failure());
    vi.mocked(hideDriveLibrary).mockRejectedValueOnce(failure());
    // Show looks for changes.json before it saves the library.
    env.appService = { id: 'app-service', exists: async () => false };
    const hidden = { ...driveStub, hash: 'drive-2', author: 'A', deletedAt: 5 };
    useLibraryStore.setState({ library: [driveStub, hidden], libraryLoaded: true } as never);
    render(<GoogleDriveForm />);
    const logged = (message: string) =>
      waitFor(() => expect(warn).toHaveBeenCalledWith(message, 'Error: failed for url (<url>)'));

    fireEvent.click(await screen.findByRole('button', { name: 'Show' }));
    await logged('[drive-library] could not show the Vault book');
    fireEvent.click(screen.getByRole('button', { name: REMOVE_LABEL }));
    fireEvent.click(screen.getByRole('button', { name: 'Remove' }));
    await logged('[drive-library] could not remove the Drive library');
    fireEvent.click(screen.getByRole('button', { name: 'Disconnect' }));
    await logged('[drive-library] could not hide the Drive library');
  });

  test('the Remove row stays offered while the Drive shelf is hidden', () => {
    seedDriveBook();
    useLibraryStore.setState({ driveShelfHidden: true } as never);
    render(<GoogleDriveForm />);

    expect(screen.getByRole('button', { name: REMOVE_LABEL })).toBeTruthy();
  });

  test('the Remove row is absent when there are no Drive books', () => {
    env.appService = { id: 'app-service' };
    render(<GoogleDriveForm />);

    expect(screen.queryByRole('button', { name: REMOVE_LABEL })).toBeNull();
  });
});
