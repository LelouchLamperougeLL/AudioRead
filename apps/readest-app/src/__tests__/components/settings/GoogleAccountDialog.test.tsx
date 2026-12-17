// @vitest-environment happy-dom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import type { SystemSettings } from '@/types/settings';
import { DriveApiError } from '@/services/driveLibrary/driveApi';
import { useSettingsStore } from '@/store/settingsStore';

const runGoogleConnect = vi.hoisted(() => vi.fn());
const syncDriveLibrary = vi.hoisted(() => vi.fn());
const persistCloudProviderEnabled = vi.hoisted(() => vi.fn(async () => {}));

vi.mock('@/services/sync/providers/gdrive/googleConnection', () => ({
  DRIVE_READONLY: 'https://www.googleapis.com/auth/drive.readonly',
  runGoogleConnect,
}));

vi.mock('@/services/driveLibrary/library', () => ({
  syncDriveLibrary,
}));

vi.mock('@/services/sync/cloudSyncActivation', () => ({
  persistCloudProviderEnabled,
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
    title,
    children,
  }: {
    isOpen: boolean;
    title: string;
    children: React.ReactNode;
  }) =>
    isOpen ? (
      <div role='dialog' aria-label={title}>
        {children}
      </div>
    ) : null,
}));

import GoogleAccountDialog from '@/components/settings/integrations/GoogleAccountDialog';

const setSettings = (googleDrive: Partial<SystemSettings['googleDrive']>) =>
  useSettingsStore.setState({
    settings: { version: 1, googleDrive: { enabled: false, ...googleDrive } } as never,
    requestedPanel: null,
    requestedSubPage: null,
    isSettingsDialogOpen: false,
  } as never);

const renderDialog = (intent: 'library' | 'sync' = 'library', initialEmail?: string) => {
  const onClose = vi.fn();
  const onConnected = vi.fn();
  render(
    <GoogleAccountDialog
      isOpen
      intent={intent}
      onClose={onClose}
      onConnected={onConnected}
      initialEmail={initialEmail}
    />,
  );
  return { onClose, onConnected };
};

const typeEmailAndContinue = (email = 'reader@gmail.com') => {
  fireEvent.change(screen.getByLabelText('Gmail address'), { target: { value: email } });
  fireEvent.click(screen.getByRole('button', { name: 'Continue' }));
};

beforeEach(() => {
  vi.clearAllMocks();
  setSettings({});
  syncDriveLibrary.mockResolvedValue({ status: 'ok', books: 3, hadErrors: false });
});

afterEach(() => {
  cleanup();
});

describe('GoogleAccountDialog', () => {
  it('collects the Gmail first and passes it with the intent', async () => {
    runGoogleConnect.mockResolvedValue({ status: 'own-client' });
    renderDialog('library');

    const field = screen.getByLabelText('Gmail address') as HTMLInputElement;
    expect(field.type).toBe('email');
    // Continue waits for a plausible address.
    expect((screen.getByRole('button', { name: 'Continue' }) as HTMLButtonElement).disabled).toBe(
      true,
    );
    typeEmailAndContinue(' reader@gmail.com ');

    await waitFor(() =>
      expect(runGoogleConnect).toHaveBeenCalledWith({
        intent: 'library',
        email: 'reader@gmail.com',
      }),
    );
  });

  it('initialEmail fills the address field', () => {
    renderDialog('library', 'member@example.com');
    expect(screen.getByDisplayValue('member@example.com')).toBeTruthy();
  });

  it('an initialEmail without an @ leaves the field empty', () => {
    renderDialog('library', 'Member Name');
    expect((screen.getByLabelText('Gmail address') as HTMLInputElement).value).toBe('');
  });

  it('routes own-client to the Google OAuth Client ID page without an error', async () => {
    runGoogleConnect.mockResolvedValue({ status: 'own-client' });
    const { onClose } = renderDialog('library');
    typeEmailAndContinue();

    await waitFor(() => expect(onClose).toHaveBeenCalled());
    const state = useSettingsStore.getState();
    expect(state.requestedPanel).toBe('Integrations');
    expect(state.requestedSubPage).toBe('gdrive-client');
    expect(state.isSettingsDialogOpen).toBe(true);
    expect(screen.queryByRole('status')).toBeNull();
  });

  it('explains which box to tick when Drive access was unticked (sync kept)', async () => {
    runGoogleConnect.mockResolvedValue({ status: 'needs-drive-access', syncKept: true });
    const { onClose } = renderDialog('library');
    typeEmailAndContinue();

    const note = await screen.findByRole('status');
    expect(note.textContent).toContain('See and download all your Google Drive files');
    expect(note.textContent).toContain('Sync with Google Drive was kept');
    expect(onClose).not.toHaveBeenCalled();
    expect(useSettingsStore.getState().requestedSubPage).toBeNull();
  });

  it('explains which box to tick when Drive access was unticked (nothing kept)', async () => {
    runGoogleConnect.mockResolvedValue({ status: 'needs-drive-access', syncKept: false });
    renderDialog('library');
    typeEmailAndContinue();

    const note = await screen.findByRole('status');
    expect(note.textContent).toContain('See and download all your Google Drive files');
    expect(note.textContent).not.toContain('Sync with Google Drive was kept');
  });

  it('logs a rate-limited Drive error without its response body', async () => {
    const SENTINEL = 'SENTINEL-VAULT-FOLDER-ID';
    runGoogleConnect.mockRejectedValue(
      new DriveApiError(403, 'Drive list failed (403)', {
        detail: `{"error":"${SENTINEL}"}`,
        rateLimited: true,
      }),
    );
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    try {
      renderDialog('library');
      typeEmailAndContinue();

      await waitFor(() => expect(warn).toHaveBeenCalled());
      expect(warn.mock.calls.length).toBeGreaterThan(0);
      for (const args of warn.mock.calls) {
        expect(JSON.stringify(args)).not.toContain(SENTINEL);
        expect(args.some((arg) => arg instanceof DriveApiError)).toBe(false);
      }
    } finally {
      warn.mockRestore();
    }
  });

  it('closes and scans the library after connected', async () => {
    const result = { status: 'connected', accountLabel: 'reader@gmail.com', scopes: [] };
    runGoogleConnect.mockResolvedValue(result);
    const { onClose, onConnected } = renderDialog('library');
    typeEmailAndContinue();

    await waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(onConnected).toHaveBeenCalledWith(result);
    await waitFor(() => expect(syncDriveLibrary).toHaveBeenCalledWith(appService, { force: true }));
  });

  it('turns sync on after connected with intent sync', async () => {
    runGoogleConnect.mockResolvedValue({
      status: 'connected',
      accountLabel: 'reader@gmail.com',
      scopes: [],
    });
    const { onClose } = renderDialog('sync');
    typeEmailAndContinue();

    await waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(persistCloudProviderEnabled).toHaveBeenCalledWith({}, 'gdrive', true);
    expect(syncDriveLibrary).not.toHaveBeenCalled();
  });

  it('also scans the library after a sync-intent connect that granted drive.readonly with a library root', async () => {
    runGoogleConnect.mockResolvedValue({
      status: 'connected',
      accountLabel: 'reader@gmail.com',
      scopes: ['https://www.googleapis.com/auth/drive.readonly'],
      libraryRoot: { folderId: 'root', folderName: 'Audiobooks' },
    });
    const { onClose } = renderDialog('sync');
    typeEmailAndContinue();

    await waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(persistCloudProviderEnabled).toHaveBeenCalledWith({}, 'gdrive', true);
    await waitFor(() => expect(syncDriveLibrary).toHaveBeenCalledWith(appService, { force: true }));
  });

  it('does not scan after a sync-intent connect without a library root', async () => {
    runGoogleConnect.mockResolvedValue({
      status: 'connected',
      accountLabel: 'reader@gmail.com',
      scopes: ['https://www.googleapis.com/auth/drive.readonly'],
    });
    const { onClose } = renderDialog('sync');
    typeEmailAndContinue();

    await waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(syncDriveLibrary).not.toHaveBeenCalled();
  });

  it('keeps Cancel enabled while signing in; it closes and ignores the late result', async () => {
    let finish: (value: unknown) => void = () => {};
    runGoogleConnect.mockReturnValue(new Promise((resolve) => (finish = resolve)));
    const { onClose, onConnected } = renderDialog('library');
    typeEmailAndContinue();

    await screen.findByText('Waiting for sign-in…');
    const cancel = screen.getByRole('button', { name: 'Cancel' }) as HTMLButtonElement;
    expect(cancel.disabled).toBe(false);
    fireEvent.click(cancel);
    expect(onClose).toHaveBeenCalledTimes(1);

    finish({ status: 'connected', accountLabel: 'reader@gmail.com', scopes: [] });
    await new Promise((resolve) => setTimeout(resolve, 0));
    expect(onClose).toHaveBeenCalledTimes(1);
    expect(onConnected).not.toHaveBeenCalled();
    expect(syncDriveLibrary).not.toHaveBeenCalled();
  });

  it('skips the email field for a custom client', async () => {
    setSettings({ customClientId: 'abc.apps.googleusercontent.com' });
    runGoogleConnect.mockResolvedValue({ status: 'custom-client-unsupported' });
    renderDialog('library');

    expect(screen.queryByLabelText('Gmail address')).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Continue' }));

    await waitFor(() =>
      expect(runGoogleConnect).toHaveBeenCalledWith({ intent: 'library', email: undefined }),
    );
    expect((await screen.findByRole('status')).textContent).toContain('Use the built-in client');
  });

  it('shows a quiet inline message when sign-in fails or is cancelled', async () => {
    runGoogleConnect.mockRejectedValue(new Error('user cancelled'));
    const { onClose } = renderDialog('sync');
    typeEmailAndContinue();

    expect((await screen.findByRole('status')).textContent).toContain('Sign-in did not finish');
    expect(onClose).not.toHaveBeenCalled();
    // The form is usable again.
    expect((screen.getByRole('button', { name: 'Continue' }) as HTMLButtonElement).disabled).toBe(
      false,
    );
  });
});
