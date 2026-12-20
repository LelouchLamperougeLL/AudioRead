// @vitest-environment happy-dom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import type { SystemSettings } from '@/types/settings';
import { useDriveLibraryStore } from '@/store/driveLibraryStore';
import { useFileSyncStore } from '@/store/fileSyncStore';
import { useLibraryStore } from '@/store/libraryStore';
import { useSettingsStore } from '@/store/settingsStore';

const saveSettings = vi.hoisted(() => vi.fn(async () => {}));
const runGoogleDriveDisconnect = vi.hoisted(() => vi.fn(async () => {}));
const removeDriveLibrary = vi.hoisted(() => vi.fn(async () => {}));
const hideDriveLibrary = vi.hoisted(() => vi.fn(async () => {}));
const cancelDriveScan = vi.hoisted(() => vi.fn());
const getFile = vi.hoisted(() => vi.fn());
const syncDriveLibrary = vi.hoisted(() => vi.fn());
const setSecureItem = vi.hoisted(() => vi.fn(async () => ({ success: true })));
const clearSecureItem = vi.hoisted(() => vi.fn(async () => ({ success: true })));
const env = vi.hoisted(() => ({ isAndroidApp: false }));
const getGoogleConnectionState = vi.hoisted(() => vi.fn());
const isBuiltInGoogleClientId = vi.hoisted(() => vi.fn((_id: string) => false));
const dispatch = vi.hoisted(() => vi.fn());

const appService = {
  saveSettings,
  get isAndroidApp() {
    return env.isAndroidApp;
  },
};

vi.mock('@/context/EnvContext', () => ({
  useEnv: () => ({
    envConfig: { getAppService: async () => appService },
    appService,
  }),
}));

vi.mock('@/hooks/useTranslation', () => ({
  useTranslation: () => (key: string, opts?: Record<string, unknown>) =>
    key.replace(/\{\{(\w+)\}\}/g, (_m, k: string) => String(opts?.[k] ?? '')),
}));

vi.mock('@/utils/settingsSync', () => ({ broadcastGlobalSettings: vi.fn() }));

vi.mock('@/services/sync/providers/gdrive/googleDriveConnect', () => ({
  runGoogleDriveConnect: vi.fn(),
  runGoogleDriveDisconnect,
}));

vi.mock('@/services/sync/providers/gdrive/googleConnection', () => ({
  GOOGLE_CUSTOM_CLIENT_SECRET_KEY: 'gdrive_custom_client_secret',
  runGoogleConnect: vi.fn(),
  getGoogleConnectionState,
  isBuiltInGoogleClientId,
}));

vi.mock('@/utils/event', async (importOriginal) => {
  const original = await importOriginal<typeof import('@/utils/event')>();
  return { ...original, eventDispatcher: { ...original.eventDispatcher, dispatch } };
});

vi.mock('@/services/driveLibrary/library', () => ({
  syncDriveLibrary,
  hideDriveLibrary,
  removeDriveLibrary,
  cancelDriveScan,
}));

vi.mock('@/services/driveLibrary/client', () => ({ createDriveApi: () => ({ getFile }) }));

vi.mock('@/utils/bridge', () => ({ setSecureItem, clearSecureItem }));

vi.mock('@/components/settings/settingsSubPageBack', () => ({
  useSettingsSubPageBack: () => {},
}));

import GoogleDriveForm from '@/components/settings/integrations/GoogleDriveForm';
import GoogleClientIdPage from '@/components/settings/integrations/GoogleClientIdPage';

const setGoogleDrive = (googleDrive: Partial<SystemSettings['googleDrive']>) =>
  useSettingsStore.setState({
    settings: { version: 1, googleDrive: { enabled: false, ...googleDrive } } as never,
  } as never);

beforeEach(() => {
  vi.clearAllMocks();
  getGoogleConnectionState.mockResolvedValue({
    connected: false,
    clientSource: 'built-in',
    driveFile: false,
    driveReadonly: false,
  });
  isBuiltInGoogleClientId.mockReturnValue(false);
  env.isAndroidApp = false;
  useLibraryStore.setState({ library: [], libraryLoaded: true } as never);
  useFileSyncStore.setState({ byKind: {}, activeKind: null, lastErrorByKind: {} });
  useDriveLibraryStore.setState({ scanning: false, foldersVisited: 0, lastOutcome: null });
});

afterEach(() => {
  cleanup();
});

describe('Google Drive settings page', () => {
  it('renders Account, Library, Sync and the Client ID row', () => {
    setGoogleDrive({
      enabled: true,
      accountLabel: 'reader@gmail.com',
      library: { folderId: 'f1', folderName: 'Audiobooks', lastScanAt: Date.now() },
    });
    const onOpenClientId = vi.fn();
    render(<GoogleDriveForm onOpenClientId={onOpenClientId} />);

    expect(screen.getByText('Account')).toBeTruthy();
    expect(screen.getByText('reader@gmail.com')).toBeTruthy();
    expect(screen.getByText('Library')).toBeTruthy();
    expect(screen.getByText('Audiobooks')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Rescan' })).toBeTruthy();
    expect(screen.getByText('Sync')).toBeTruthy();
    expect(screen.getByText('Sync with Google Drive')).toBeTruthy();
    // The existing file-sync controls stay on the page while sync is on.
    expect(screen.getByText('Upload Book Files')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: /Google OAuth Client ID/ }));
    expect(onOpenClientId).toHaveBeenCalledTimes(1);
  });

  it('labels the client from the connection, not from a stale saved id', async () => {
    getGoogleConnectionState.mockResolvedValue({
      connected: true,
      clientSource: 'built-in',
      driveFile: true,
      driveReadonly: true,
    });
    setGoogleDrive({ accountLabel: 'reader@gmail.com', customClientId: '123-abc' });
    render(<GoogleDriveForm onOpenClientId={vi.fn()} />);

    expect(await screen.findByText('Built-in client')).toBeTruthy();
    expect(screen.queryByText('Your own client')).toBeNull();
  });

  it('labels a custom connection as your own client after the saved id was cleared', async () => {
    getGoogleConnectionState.mockResolvedValue({
      connected: true,
      clientSource: 'custom',
      driveFile: true,
      driveReadonly: true,
    });
    setGoogleDrive({ accountLabel: 'reader@gmail.com' });
    render(<GoogleDriveForm onOpenClientId={vi.fn()} />);

    expect(await screen.findByText('Your own client')).toBeTruthy();
  });

  it('shows Not connected and a Connect button without an account', () => {
    setGoogleDrive({});
    render(<GoogleDriveForm onOpenClientId={vi.fn()} />);
    expect(screen.getByText('Not connected')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Connect' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Disconnect' })).toBeNull();
  });

  it('shows the scan status from the store and the last scan error', () => {
    setGoogleDrive({
      accountLabel: 'reader@gmail.com',
      library: { folderId: 'f1', folderName: 'Audiobooks', lastScanError: 'offline' },
    });
    const { rerender } = render(<GoogleDriveForm onOpenClientId={vi.fn()} />);
    expect(screen.getByText(/Could not reach Google Drive/)).toBeTruthy();

    useDriveLibraryStore.setState({ scanning: true, foldersVisited: 7 });
    rerender(<GoogleDriveForm onOpenClientId={vi.fn()} />);
    expect(screen.getByText(/Scanning/).textContent).toContain('7');
  });

  it('shows the generic line for a raw error text saved by an older build', () => {
    setGoogleDrive({
      accountLabel: 'reader@gmail.com',
      library: { folderId: 'f1', folderName: 'Audiobooks', lastScanError: 'Quota exceeded' },
    });
    render(<GoogleDriveForm onOpenClientId={vi.fn()} />);
    expect(screen.getByText('Google Drive scan failed. Try again later.')).toBeTruthy();
    expect(screen.queryByText(/Quota exceeded/)).toBeNull();
  });

  it('Disconnect forgets the Google connection and hides the Drive library, deleting nothing', async () => {
    setGoogleDrive({
      enabled: true,
      accountLabel: 'reader@gmail.com',
      library: { folderId: 'f1', folderName: 'Audiobooks' },
    });
    render(<GoogleDriveForm onOpenClientId={vi.fn()} />);

    fireEvent.click(screen.getByRole('button', { name: 'Disconnect' }));

    await waitFor(() => expect(hideDriveLibrary).toHaveBeenCalledWith('disconnected'));
    expect(runGoogleDriveDisconnect).toHaveBeenCalledTimes(1);
    expect(runGoogleDriveDisconnect.mock.invocationCallOrder[0]!).toBeLessThan(
      hideDriveLibrary.mock.invocationCallOrder[0]!,
    );
    expect(removeDriveLibrary).not.toHaveBeenCalled();
    await waitFor(() =>
      expect(useSettingsStore.getState().settings.googleDrive.enabled).toBe(false),
    );
  });

  describe('setting the library folder', () => {
    /** Sets the folder in the form; gives the folder that was saved when a scan was cancelled. */
    const setFolder = async (folderId: string) => {
      let folderAtCancel: string | undefined;
      cancelDriveScan.mockImplementation(() => {
        folderAtCancel = useSettingsStore.getState().settings.googleDrive.library?.folderId;
      });
      getFile.mockResolvedValue({
        id: folderId,
        name: 'Picked',
        mimeType: 'application/vnd.google-apps.folder',
      });
      setGoogleDrive({
        accountLabel: 'reader@gmail.com',
        customClientId: '123-abc',
        library: { folderId: 'current_folder', folderName: 'Audiobooks' },
      });
      render(<GoogleDriveForm onOpenClientId={vi.fn()} />);
      fireEvent.change(screen.getByLabelText('Folder link or ID'), {
        target: { value: folderId },
      });
      fireEvent.click(screen.getByRole('button', { name: 'Set' }));
      await waitFor(() =>
        expect(useSettingsStore.getState().settings.googleDrive.library).toEqual({
          folderId,
          folderName: 'Picked',
        }),
      );
      return folderAtCancel;
    };

    it('cancels the running scan before it saves a different folder', async () => {
      expect(await setFolder('another_folder')).toBe('current_folder');
      expect(cancelDriveScan).toHaveBeenCalledTimes(1);
    });

    it('leaves the running scan alone when the folder is the same', async () => {
      await setFolder('current_folder');
      expect(cancelDriveScan).not.toHaveBeenCalled();
    });
  });
});

describe('Google OAuth Client ID page', () => {
  it('Save writes the client id to settings and the secret to the keychain', async () => {
    setGoogleDrive({});
    render(<GoogleClientIdPage onBack={vi.fn()} />);

    fireEvent.change(screen.getByLabelText('Client ID'), {
      target: { value: ' 123-abc.apps.googleusercontent.com ' },
    });
    fireEvent.change(screen.getByLabelText('Client Secret'), {
      target: { value: 'GOCSPX-secret' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));

    await waitFor(() =>
      expect(useSettingsStore.getState().settings.googleDrive.customClientId).toBe(
        '123-abc.apps.googleusercontent.com',
      ),
    );
    expect(setSecureItem).toHaveBeenCalledWith({
      key: 'gdrive_custom_client_secret',
      value: 'GOCSPX-secret',
    });
    expect(saveSettings).toHaveBeenCalled();
  });

  it('Use the built-in client clears both', async () => {
    setGoogleDrive({ customClientId: '123-abc.apps.googleusercontent.com' });
    render(<GoogleClientIdPage onBack={vi.fn()} />);

    fireEvent.click(screen.getByRole('button', { name: 'Use the built-in client' }));

    await waitFor(() =>
      expect(useSettingsStore.getState().settings.googleDrive.customClientId).toBeUndefined(),
    );
    expect(clearSecureItem).toHaveBeenCalledWith({ key: 'gdrive_custom_client_secret' });
  });

  it('disables the fields on Android and says why', () => {
    env.isAndroidApp = true;
    setGoogleDrive({});
    render(<GoogleClientIdPage onBack={vi.fn()} />);

    expect((screen.getByLabelText('Client ID') as HTMLInputElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: 'Save' }) as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getAllByText(/Android/).length).toBeGreaterThan(0);
  });

  it('refuses the built-in client id as a custom client and saves nothing', async () => {
    isBuiltInGoogleClientId.mockReturnValue(true);
    setGoogleDrive({});
    render(<GoogleClientIdPage onBack={vi.fn()} />);

    fireEvent.change(screen.getByLabelText('Client ID'), {
      target: { value: 'BUILTIN.apps.googleusercontent.com' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));

    expect((await screen.findByRole('alert')).textContent).toBe(
      "This is AudioRead's built-in client. Enter your own Google Cloud client ID.",
    );
    expect(isBuiltInGoogleClientId).toHaveBeenCalledWith('BUILTIN.apps.googleusercontent.com');
    expect(useSettingsStore.getState().settings.googleDrive.customClientId).toBeUndefined();
    expect(setSecureItem).not.toHaveBeenCalled();
    expect(clearSecureItem).not.toHaveBeenCalled();
    expect(saveSettings).not.toHaveBeenCalled();
  });

  it('clears the refusal once the id is edited', async () => {
    isBuiltInGoogleClientId.mockReturnValue(true);
    setGoogleDrive({});
    render(<GoogleClientIdPage onBack={vi.fn()} />);
    fireEvent.change(screen.getByLabelText('Client ID'), { target: { value: 'builtin' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await screen.findByRole('alert');

    fireEvent.change(screen.getByLabelText('Client ID'), { target: { value: 'mine' } });

    expect(screen.queryByRole('alert')).toBeNull();
  });

  it('labels the current client from the connection, not from the saved id', async () => {
    getGoogleConnectionState.mockResolvedValue({
      connected: true,
      clientSource: 'built-in',
      driveFile: true,
      driveReadonly: true,
    });
    setGoogleDrive({ customClientId: '123-abc.apps.googleusercontent.com' });
    render(<GoogleClientIdPage onBack={vi.fn()} />);

    expect(await screen.findByText('Built-in client')).toBeTruthy();
    expect(screen.queryByText('Your own client')).toBeNull();
  });

  it('labels a custom connection as your own client', async () => {
    getGoogleConnectionState.mockResolvedValue({
      connected: true,
      clientSource: 'custom',
      driveFile: true,
      driveReadonly: true,
    });
    setGoogleDrive({ customClientId: '123-abc.apps.googleusercontent.com' });
    render(<GoogleClientIdPage onBack={vi.fn()} />);

    expect(await screen.findByText('Your own client')).toBeTruthy();
  });

  it('tells a connected user to disconnect and connect again after Save or reset', async () => {
    getGoogleConnectionState.mockResolvedValue({
      connected: true,
      clientSource: 'built-in',
      driveFile: true,
      driveReadonly: true,
    });
    setGoogleDrive({});
    render(<GoogleClientIdPage onBack={vi.fn()} />);
    fireEvent.change(screen.getByLabelText('Client ID'), {
      target: { value: '123-abc.apps.googleusercontent.com' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));

    await waitFor(() =>
      expect(dispatch).toHaveBeenCalledWith('toast', {
        type: 'info',
        message: 'Saved. Disconnect and connect Google Drive again for this client to take effect.',
      }),
    );

    fireEvent.click(await screen.findByRole('button', { name: 'Use the built-in client' }));

    await waitFor(() =>
      expect(dispatch).toHaveBeenCalledWith('toast', {
        type: 'info',
        message:
          'Using the built-in client. Disconnect and connect Google Drive again for it to take effect.',
      }),
    );
  });

  it('keeps the plain messages when not connected', async () => {
    setGoogleDrive({});
    render(<GoogleClientIdPage onBack={vi.fn()} />);
    fireEvent.change(screen.getByLabelText('Client ID'), {
      target: { value: '123-abc.apps.googleusercontent.com' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));

    await waitFor(() =>
      expect(dispatch).toHaveBeenCalledWith('toast', {
        type: 'info',
        message: 'Saved. Connect Google Drive again to use this client.',
      }),
    );
  });

  it('logs a keychain failure without the URL its error names', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    const failure = () => new Error('failed for url (https://a.example/SENTINEL-ID)');
    setGoogleDrive({ customClientId: '123-abc.apps.googleusercontent.com' });
    render(<GoogleClientIdPage onBack={vi.fn()} />);

    setSecureItem.mockRejectedValueOnce(failure());
    fireEvent.change(screen.getByLabelText('Client Secret'), {
      target: { value: 'GOCSPX-secret' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() =>
      expect(warn).toHaveBeenCalledWith(
        '[gdrive] could not save the custom client',
        'Error: failed for url (<url>)',
      ),
    );

    clearSecureItem.mockRejectedValueOnce(failure());
    const reset = screen.getByRole('button', { name: 'Use the built-in client' });
    await waitFor(() => expect((reset as HTMLButtonElement).disabled).toBe(false));
    fireEvent.click(reset);
    await waitFor(() =>
      expect(warn).toHaveBeenCalledWith(
        '[gdrive] could not clear the custom client secret',
        'Error: failed for url (<url>)',
      ),
    );
    warn.mockRestore();
  });
});
