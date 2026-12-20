import clsx from 'clsx';
import React, { useEffect, useState } from 'react';
import { RiKey2Line } from 'react-icons/ri';
import { useEnv } from '@/context/EnvContext';
import { useTranslation } from '@/hooks/useTranslation';
import { isWebAppPlatform } from '@/services/environment';
import { useDriveLibraryStore } from '@/store/driveLibraryStore';
import { useSettingsStore } from '@/store/settingsStore';
import { eventDispatcher } from '@/utils/event';
import {
  runGoogleDriveConnect,
  runGoogleDriveDisconnect,
} from '@/services/sync/providers/gdrive/googleDriveConnect';
import { hasValidWebDriveToken } from '@/services/sync/providers/gdrive/auth/webTokenStore';
import {
  getGoogleConnectionState,
  type GoogleConnectionState,
} from '@/services/sync/providers/gdrive/googleConnection';
import { driveScanErrorMessage } from '@/services/driveLibrary/errors';
import {
  cancelDriveScan,
  hideDriveLibrary,
  removeDriveLibrary,
} from '@/services/driveLibrary/library';
import { listHiddenVaultBooks, showVaultBook } from '@/services/driveLibrary/hiddenBooks';
import { appTextStore, loadScanCache } from '@/services/driveLibrary/scanCache';
import { isDriveBook, isDriveRecord } from '@/utils/drive';
import Alert, { destructiveConfirmClass } from '@/components/Alert';
import ModalPortal from '@/components/ModalPortal';
import { useLibraryStore } from '@/store/libraryStore';
import { createDriveApi } from '@/services/driveLibrary/client';
import { loggableError, parseFolderIdFromInput } from '@/services/driveLibrary/driveApi';
import { effectiveId, isDriveFolder } from '@/services/driveLibrary/types';
import { BoxedList, NavigationRow, SettingsRow, SettingsSwitchRow } from '../primitives';
import SettingsInput from '../primitives/SettingsInput';
import FileSyncForm from './FileSyncForm';
import GoogleAccountDialog from './GoogleAccountDialog';
import { persistCloudProviderEnabled } from './cloudSync';
import { googleAccountRow, runDriveLibrarySync } from './driveLibraryActions';

const disconnectButtonClass = clsx(
  'eink-bordered shrink-0',
  'h-9 rounded-lg px-4 text-sm font-medium',
  'text-error hover:bg-error/10',
  'transition-colors duration-150',
  'focus-visible:ring-error/40 focus-visible:outline-hidden focus-visible:ring-2',
);

const primaryButtonClass = clsx(
  'btn btn-contrast shrink-0',
  'h-9 min-h-9 rounded-lg border-0 px-4 text-sm font-medium',
  'focus-visible:ring-base-content/40 focus-visible:outline-hidden focus-visible:ring-2',
);

const secondaryButtonClass = clsx(
  'btn btn-ghost eink-bordered shrink-0',
  'h-9 min-h-9 rounded-lg px-4 text-sm font-medium',
  'focus-visible:ring-base-content/40 focus-visible:outline-hidden focus-visible:ring-2',
);

interface GoogleDriveFormProps {
  /** Drill into Google OAuth Client ID (the panel owns sub-page state). */
  onOpenClientId?: () => void;
}

/**
 * The Google Drive page body, embedded in the Integrations Google Drive
 * sub-page (which owns the header and Tips). One Google connection serves both
 * features:
 *
 * - **Account**: the signed-in email, Connect (the Google account prompt with
 *   intent `sync`) and Disconnect (revoke, forget the token, remove the Drive
 *   library from this device).
 * - **Library**: the Drive library folder and Rescan with its last-scan status;
 *   a custom-client user can paste a folder link.
 * - **Sync**: the Drive file-sync switch and the shared {@link FileSyncForm}.
 *   Turning sync on or off leaves every other provider as it was (#5062).
 * - **Google OAuth Client ID**: the own-client sub-page.
 */
const GoogleDriveForm: React.FC<GoogleDriveFormProps> = ({ onOpenClientId }) => {
  const _ = useTranslation();
  const { settings, setSettings, saveSettings } = useSettingsStore();
  const { envConfig, appService } = useEnv();
  const scanning = useDriveLibraryStore((s) => s.scanning);
  const foldersVisited = useDriveLibraryStore((s) => s.foldersVisited);

  const stored = settings.googleDrive;
  const isActive = !!stored?.enabled;
  const isConnected = !!stored?.accountLabel;
  const [connection, setConnection] = useState<GoogleConnectionState | null>(null);
  // The client that issued the stored token; the saved custom id can be stale.
  const isCustomClient = connection?.connected
    ? connection.clientSource === 'custom'
    : !!stored?.customClientId;
  const library = stored?.library;
  const isWeb = isWebAppPlatform();
  const [isConnecting, setIsConnecting] = useState(false);
  const [showAccountDialog, setShowAccountDialog] = useState(false);
  const [folderInput, setFolderInput] = useState('');
  const [isSettingFolder, setIsSettingFolder] = useState(false);
  const [confirmRemove, setConfirmRemove] = useState(false);
  // The full library, not the visible one: with the shelf hidden the Drive books
  // are still on this device and removing them stays on offer.
  const libraryBooks = useLibraryStore((s) => s.library);
  const hasDriveBooks = libraryBooks.some(isDriveRecord);
  // Books the scan itself tombstoned (they left Drive) are not the user's to show.
  // `null` until the scan cache is read, so none of them flashes into the list.
  const [scanTombstones, setScanTombstones] = useState<string[] | null>(null);
  const hasDeletedDriveBook = libraryBooks.some((b) => isDriveBook(b) && !!b.deletedAt);
  useEffect(() => {
    if (!appService || !hasDeletedDriveBook) return;
    let cancelled = false;
    void loadScanCache(appTextStore(appService))
      .then((cache) => !cancelled && setScanTombstones(cache?.scanTombstones ?? []))
      .catch(() => !cancelled && setScanTombstones([]));
    return () => {
      cancelled = true;
    };
  }, [appService, hasDeletedDriveBook, libraryBooks]);
  const hiddenVaultBooks = scanTombstones ? listHiddenVaultBooks(libraryBooks, scanTombstones) : [];

  // On web the access token is short-lived (no refresh token) and lives in
  // sessionStorage, so an active connection can sit with an expired/absent
  // token. When that happens, swap Disconnect → Reconnect and disable Sync now;
  // the user-facing "session expired" notice is a one-time toast in the reader
  // (see useFileSync), not a hint here.
  const sessionExpired = isActive && isWeb && !hasValidWebDriveToken();

  // Re-read on connect and disconnect, which change the account label, and when
  // the account dialog closes: a Reconnect keeps the label but renews the grant.
  useEffect(() => {
    if (showAccountDialog) return;
    void getGoogleConnectionState()
      .then(setConnection)
      .catch(() => setConnection(null));
  }, [stored?.accountLabel, showAccountDialog]);

  const persistGDrive = async (patch: Partial<typeof stored>) => {
    const latest = useSettingsStore.getState().settings;
    const next = { ...latest, googleDrive: { ...latest.googleDrive, ...patch } };
    setSettings(next);
    await saveSettings(envConfig, next);
  };

  // Web keeps its full-page redirect flow; native asks for the Gmail first.
  const handleConnect = async () => {
    if (!isWeb) {
      setShowAccountDialog(true);
      return;
    }
    if (isConnecting) return;
    setIsConnecting(true);
    try {
      const result = await runGoogleDriveConnect();
      if (result.status !== 'connected') throw new Error(`Google connect: ${result.status}`);
      await persistCloudProviderEnabled(envConfig, 'gdrive', true, (s) =>
        result.accountLabel
          ? { ...s, googleDrive: { ...s.googleDrive, accountLabel: result.accountLabel } }
          : s,
      );
      eventDispatcher.dispatch('toast', { type: 'info', message: _('Connected') });
    } catch (e) {
      console.warn('[gdrive] connect failed', loggableError(e));
      eventDispatcher.dispatch('toast', { type: 'error', message: _('Failed to connect') });
    } finally {
      setIsConnecting(false);
    }
  };

  const handleDisconnect = async () => {
    try {
      await runGoogleDriveDisconnect();
      // Hide the Drive shelf; its books stay on the device until the user
      // removes them with the confirmed row in the Library list.
      try {
        await hideDriveLibrary('disconnected');
      } catch (e) {
        console.warn('[drive-library] could not hide the Drive library', loggableError(e));
      }
      // Switch Drive sync off and forget the account and library folder (a full
      // teardown). Other providers keep syncing.
      await persistCloudProviderEnabled(envConfig, 'gdrive', false, (s) => ({
        ...s,
        googleDrive: { ...s.googleDrive, accountLabel: undefined, library: undefined },
      }));
      eventDispatcher.dispatch('toast', {
        type: 'info',
        message: _('Disconnected. Your Drive books are hidden, not deleted.'),
      });
    } catch (e) {
      console.warn('[gdrive] disconnect failed', loggableError(e));
      eventDispatcher.dispatch('toast', { type: 'error', message: _('Failed to disconnect') });
    }
  };

  const handleRemoveDriveBooks = async () => {
    try {
      if (appService) await removeDriveLibrary(appService);
    } catch (e) {
      console.warn('[drive-library] could not remove the Drive library', loggableError(e));
      eventDispatcher.dispatch('toast', {
        type: 'error',
        message: _('Failed to remove the Drive books'),
      });
    } finally {
      setConfirmRemove(false);
    }
  };

  const handleShowVaultBook = async (hash: string) => {
    try {
      if (appService) await showVaultBook(appService, hash);
    } catch (e) {
      console.warn('[drive-library] could not show the Vault book', loggableError(e));
      eventDispatcher.dispatch('toast', {
        type: 'error',
        message: _('Failed to show the book'),
      });
    }
  };

  const handleToggleSync = async () => {
    await persistCloudProviderEnabled(envConfig, 'gdrive', !isActive);
  };

  const handleSetFolder = async () => {
    if (isSettingFolder) return;
    const folderId = parseFolderIdFromInput(folderInput);
    if (!folderId) {
      eventDispatcher.dispatch('toast', {
        type: 'error',
        message: _('Enter a Google Drive folder link or ID'),
      });
      return;
    }
    setIsSettingFolder(true);
    try {
      const file = await createDriveApi().getFile(folderId);
      if (!isDriveFolder(file)) {
        eventDispatcher.dispatch('toast', {
          type: 'error',
          message: _('That link is not a Google Drive folder'),
        });
        return;
      }
      const pickedId = effectiveId(file);
      // A scan of the old folder must not put its books on the shelf, nor be joined by a Rescan.
      if (pickedId !== useSettingsStore.getState().settings.googleDrive?.library?.folderId) {
        cancelDriveScan();
      }
      await persistGDrive({ library: { folderId: pickedId, folderName: file.name } });
      setFolderInput('');
      eventDispatcher.dispatch('toast', {
        type: 'info',
        message: _('Library folder set to {{folder}}', { folder: file.name }),
      });
    } catch (e) {
      console.warn('[drive-library] could not read the folder', loggableError(e));
      eventDispatcher.dispatch('toast', {
        type: 'error',
        message: _('Could not open that folder with this Google account'),
      });
    } finally {
      setIsSettingFolder(false);
    }
  };

  const scanStatus = scanning
    ? _('Scanning… {{count}} folders', { count: foldersVisited })
    : library?.lastScanError
      ? driveScanErrorMessage(_, library.lastScanError)
      : library?.lastScanAt
        ? _('Last scan {{time}}', { time: new Date(library.lastScanAt).toLocaleString() })
        : _('Not scanned yet');

  const removeLabel = _('Remove Drive books from this device');
  const removeDescription = _(
    'Deletes downloaded Vault books with their highlights and notes, and every audiobook position on this device. Your files in Google Drive are not touched.',
  );

  const row = googleAccountRow({
    accountLabel: stored?.accountLabel,
    libraryHidden: stored?.libraryHidden,
    connection: isWeb ? null : connection,
    webSessionExpired: sessionExpired,
  });
  const reconnectDescription = {
    expired: _('Google sign-in expired. Reconnect Google Drive.'),
    'not-member': _(
      "This account is not on this build's Vault list. Your Drive books are hidden, not deleted.",
    ),
    'no-grant': _('Sign in again to use Google Drive on this device.'),
  };

  const connectButton = (
    <button
      type='button'
      onClick={() => void handleConnect()}
      disabled={isConnecting}
      className={clsx(primaryButtonClass, isConnecting && 'opacity-60')}
    >
      {isConnecting ? (
        <>
          <span className='loading loading-spinner loading-sm' />
          {_('Waiting for sign-in…')}
        </>
      ) : row.kind === 'reconnect' ? (
        _('Reconnect')
      ) : (
        _('Connect')
      )}
    </button>
  );

  return (
    <div className='space-y-5'>
      <BoxedList title={_('Account')}>
        <SettingsRow
          label={isConnected ? stored.accountLabel : _('Not connected')}
          description={
            row.kind === 'reconnect'
              ? reconnectDescription[row.reason]
              : isConnected
                ? isCustomClient
                  ? _('Signed in with your own client')
                  : _('Signed in with Google')
                : _('Sign-in opens in your browser')
          }
        >
          {row.kind !== 'connected' ? (
            connectButton
          ) : (
            <button
              type='button'
              onClick={() => void handleDisconnect()}
              className={disconnectButtonClass}
            >
              {_('Disconnect')}
            </button>
          )}
        </SettingsRow>
      </BoxedList>

      {!isWeb && (
        <BoxedList title={_('Library')}>
          <SettingsRow label={_('Folder')}>
            <span className='text-base-content/70 min-w-0 truncate text-end'>
              {library?.folderName ?? _('Not set')}
            </span>
          </SettingsRow>
          {isCustomClient && isConnected && (
            <SettingsRow
              label={<label htmlFor='gdrive-folder-link'>{_('Folder link or ID')}</label>}
            >
              <div className='flex min-w-0 flex-1 items-center justify-end gap-2'>
                <SettingsInput
                  id='gdrive-folder-link'
                  type='text'
                  dir='ltr'
                  autoComplete='off'
                  spellCheck={false}
                  placeholder='drive.google.com/drive/folders/…'
                  value={folderInput}
                  disabled={isSettingFolder}
                  onChange={(e) => setFolderInput(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter') void handleSetFolder();
                  }}
                />
                <button
                  type='button'
                  className={secondaryButtonClass}
                  onClick={() => void handleSetFolder()}
                  disabled={isSettingFolder || !folderInput.trim()}
                >
                  {_('Set')}
                </button>
              </div>
            </SettingsRow>
          )}
          <SettingsRow label={_('Last Scan')} description={scanStatus}>
            <button
              type='button'
              className={secondaryButtonClass}
              onClick={() => void runDriveLibrarySync(appService, _)}
              disabled={!isConnected || !library?.folderId || scanning}
            >
              {scanning && <span className='loading loading-spinner loading-xs' />}
              {_('Rescan')}
            </button>
          </SettingsRow>
          {hasDriveBooks && (
            <SettingsRow label={removeLabel} description={removeDescription}>
              <button
                type='button'
                aria-label={removeLabel}
                onClick={() => setConfirmRemove(true)}
                className={disconnectButtonClass}
              >
                {_('Remove')}
              </button>
            </SettingsRow>
          )}
        </BoxedList>
      )}

      {!isWeb && hiddenVaultBooks.length > 0 && (
        <BoxedList title={_('Hidden Vault books')}>
          {hiddenVaultBooks.map((hidden) => (
            <SettingsRow key={hidden.hash} label={hidden.title} description={hidden.author}>
              <button
                type='button'
                className={secondaryButtonClass}
                onClick={() => void handleShowVaultBook(hidden.hash)}
              >
                {_('Show')}
              </button>
            </SettingsRow>
          ))}
        </BoxedList>
      )}

      {confirmRemove && (
        <ModalPortal>
          <Alert
            title={_('Remove Drive books from this device?')}
            message={`${removeDescription} ${_('This cannot be undone.')}`}
            confirmLabel={_('Remove')}
            confirmButtonClassName={destructiveConfirmClass}
            onCancel={() => setConfirmRemove(false)}
            onConfirm={() => void handleRemoveDriveBooks()}
          />
        </ModalPortal>
      )}

      <BoxedList title={_('Sync')}>
        <SettingsSwitchRow
          label={_('Sync with Google Drive')}
          description={_('Library, reading progress, and highlights')}
          checked={isActive}
          disabled={!isConnected && !isActive}
          onChange={() => void handleToggleSync()}
        />
      </BoxedList>
      {isActive && (
        <FileSyncForm
          kind='gdrive'
          stored={stored}
          persist={persistGDrive}
          syncNowDisabled={sessionExpired}
        />
      )}

      {!isWeb && onOpenClientId && (
        <BoxedList>
          <NavigationRow
            icon={RiKey2Line}
            title={_('Google OAuth Client ID')}
            status={isCustomClient ? _('Your own client') : _('Built-in client')}
            onClick={onOpenClientId}
          />
        </BoxedList>
      )}

      <GoogleAccountDialog
        isOpen={showAccountDialog}
        intent='sync'
        initialEmail={stored?.accountLabel}
        onClose={() => setShowAccountDialog(false)}
      />
    </div>
  );
};

export default GoogleDriveForm;
