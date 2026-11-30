import clsx from 'clsx';
import React, { useCallback, useEffect, useState } from 'react';
import { MdCloudSync, MdFolderOpen, MdRefresh, MdWarningAmber } from 'react-icons/md';
import { useEnv } from '@/context/EnvContext';
import { useTranslation } from '@/hooks/useTranslation';
import { parseFolderIdFromInput } from '@/services/driveVault/driveApi';
import {
  driveVaultAuth,
  getConfiguredExplicitVaultFolderId,
} from '@/services/driveVault/driveVaultAuth';
import {
  connectGoogleDriveWithAutoVaultCheck,
  disconnectGoogleDriveAll,
  scanGoogleDriveFolderAndSave,
} from '@/services/driveVault/driveVaultSession';
import type { DriveVaultRootCandidate } from '@/services/driveVault/types';
import { isTauriAppPlatform, isWebAppPlatform } from '@/services/environment';
import { hasValidWebDriveToken } from '@/services/sync/providers/gdrive/auth/webTokenStore';
import {
  runGoogleDriveConnect,
  runGoogleDriveDisconnect,
} from '@/services/sync/providers/gdrive/googleDriveConnect';
import { useDriveVaultStore } from '@/store/driveVaultStore';
import { useSettingsStore } from '@/store/settingsStore';
import { eventDispatcher } from '@/utils/event';
import { BoxedList, SettingsInput, SettingsRow, Tips } from '../primitives';
import FileSyncForm from './FileSyncForm';
import GoogleOAuthClientForm from './GoogleOAuthClientForm';
import { persistCloudProviderEnabled } from './cloudSync';

const disconnectButtonClass = clsx(
  'eink-bordered',
  'h-10 rounded-lg px-4 text-sm font-medium',
  'text-error hover:bg-error/10',
  'transition-colors duration-150',
  'focus-visible:ring-error/40 focus-visible:outline-hidden focus-visible:ring-2',
);

const primaryButtonClass = clsx(
  'btn btn-contrast',
  'h-10 min-h-10 rounded-lg border-0 px-5 text-sm font-medium',
  'focus-visible:ring-base-content/40 focus-visible:outline-hidden focus-visible:ring-2',
);

const secondaryButtonClass = clsx(
  'eink-bordered',
  'border-base-300 bg-base-100 text-base-content h-9 rounded-lg border px-3 text-sm font-medium',
  'inline-flex items-center justify-center gap-1.5',
  'hover:bg-base-200/70 transition-colors duration-150',
  'focus-visible:ring-base-content/20 focus-visible:outline-hidden focus-visible:ring-2',
);

const rootKindLabel = (kind: DriveVaultRootCandidate['kind'], _: (k: string) => string): string => {
  switch (kind) {
    case 'the_vault':
      return _('Auto-detected');
    case 'shared_with_me':
      return _('Shared with me');
    case 'shared_drive':
      return _('Shared drive');
    case 'my_drive':
      return _('My Drive');
    default:
      return _('Custom');
  }
};

/**
 * Unified Google Drive panel for both File Sync and Drive Library scanning.
 */
const GoogleDriveForm: React.FC = () => {
  const _ = useTranslation();
  const { settings, setSettings, saveSettings } = useSettingsStore();
  const { envConfig, appService } = useEnv();

  const stored = settings.googleDrive;
  const dv = settings.driveVault;
  const isTauri = isTauriAppPlatform();
  const isWebOnly = isWebAppPlatform() && !isTauri;

  const isActive = Boolean(stored?.enabled || dv?.enabled);
  const isConfigured = Boolean(stored?.accountLabel || dv?.accountLabel);

  const {
    books,
    scanning,
    scanProgress,
    scanError,
    failedFolderIds,
    rootCandidates,
    loadingRoots,
    loadCatalog,
    refreshRootCandidates,
  } = useDriveVaultStore();

  const [isConnecting, setIsConnecting] = useState(false);
  const [showCustomClientForm, setShowCustomClientForm] = useState(false);
  const [sessionReady, setSessionReady] = useState<boolean | null>(null);
  const [customFolderInput, setCustomFolderInput] = useState('');
  const [libraryError, setLibraryError] = useState<string | null>(null);

  const sessionExpired = isActive && isWebOnly && !hasValidWebDriveToken();

  useEffect(() => {
    if (isWebOnly) return;
    void loadCatalog();
  }, [isWebOnly, loadCatalog]);

  useEffect(() => {
    if (isWebOnly) return;
    let active = true;
    if (!dv?.enabled) {
      setSessionReady(false);
      return;
    }
    void driveVaultAuth
      .restore(dv.customClientId, dv.customClientSecret)
      .then((ok) => {
        if (!active) return;
        setSessionReady(ok);
        if (ok && useDriveVaultStore.getState().rootCandidates.length === 0) {
          void refreshRootCandidates(getConfiguredExplicitVaultFolderId()).catch(() => {});
        }
      })
      .catch(() => {
        if (active) setSessionReady(false);
      });
    return () => {
      active = false;
    };
  }, [isWebOnly, dv?.enabled, dv?.customClientId, dv?.customClientSecret, refreshRootCandidates]);

  const persistGDrive = async (patch: Partial<typeof stored>) => {
    const latest = useSettingsStore.getState().settings;
    const next = { ...latest, googleDrive: { ...latest.googleDrive, ...patch } };
    setSettings(next);
    await saveSettings(envConfig, next);
  };

  const activate = async (accountLabel?: string) => {
    await persistCloudProviderEnabled(envConfig, 'gdrive', true, (s) =>
      accountLabel === undefined ? s : { ...s, googleDrive: { ...s.googleDrive, accountLabel } },
    );
  };

  const handleWebConnect = async () => {
    if (isConnecting) return;
    setIsConnecting(true);
    try {
      const { accountLabel } = await runGoogleDriveConnect();
      await activate(accountLabel ?? undefined);
      eventDispatcher.dispatch('toast', { type: 'info', message: _('Connected') });
    } catch (e) {
      console.warn('[gdrive] connect failed', e);
      eventDispatcher.dispatch('toast', { type: 'error', message: _('Failed to connect') });
    } finally {
      setIsConnecting(false);
    }
  };

  const handleNativeConnect = async () => {
    if (isConnecting) return;
    setIsConnecting(true);
    setLibraryError(null);
    try {
      const res = await connectGoogleDriveWithAutoVaultCheck(envConfig);
      if (res.status === 'needs_client_id') {
        setShowCustomClientForm(true);
        return;
      }
      setSessionReady(true);
      setShowCustomClientForm(false);
      eventDispatcher.dispatch('toast', {
        type: 'info',
        message: _('Connected Google Drive'),
      });
    } catch (e) {
      console.warn('[gdrive] connect failed', e);
      eventDispatcher.dispatch('toast', {
        type: 'error',
        message: e instanceof Error ? e.message : _('Failed to connect'),
      });
    } finally {
      setIsConnecting(false);
    }
  };

  const handleActivate = async () => {
    await activate();
    eventDispatcher.dispatch('toast', { type: 'info', message: _('Connected') });
  };

  const handleDisconnect = async () => {
    if (isWebOnly) {
      await runGoogleDriveDisconnect();
      await persistCloudProviderEnabled(envConfig, 'gdrive', false, (s) => ({
        ...s,
        googleDrive: { ...s.googleDrive, accountLabel: undefined },
      }));
    } else {
      await disconnectGoogleDriveAll(envConfig, appService ?? null);
      setSessionReady(false);
      setShowCustomClientForm(false);
    }
    eventDispatcher.dispatch('toast', { type: 'info', message: _('Disconnected') });
  };

  const runFolderScan = useCallback(
    async (folderId: string, folderName?: string) => {
      const cleanId = folderId.trim();
      if (!cleanId) return;
      setLibraryError(null);
      try {
        const outcome = await scanGoogleDriveFolderAndSave({
          envConfig,
          folderId: cleanId,
          folderName,
        });
        if (outcome) {
          eventDispatcher.dispatch('toast', {
            type: outcome.hadErrors ? 'warning' : 'info',
            message: outcome.hadErrors
              ? _('Scanned {{books}} book(s); {{failed}} folder(s) could not be read.', {
                  books: outcome.books.length,
                  failed: outcome.failedFolderIds.length,
                })
              : _('Synced {{count}} book(s) from Google Drive.', {
                  count: outcome.books.length,
                }),
          });
        }
      } catch (err) {
        const msg = err instanceof Error ? err.message : _('Failed to scan Google Drive folder.');
        setLibraryError(msg);
        eventDispatcher.dispatch('toast', { type: 'error', message: msg });
      }
    },
    [_, envConfig],
  );

  const handleRefreshFolders = async () => {
    setLibraryError(null);
    try {
      await refreshRootCandidates(getConfiguredExplicitVaultFolderId());
    } catch (err) {
      setLibraryError(
        err instanceof Error ? err.message : _('Failed listing Google Drive folders.'),
      );
    }
  };

  const handleSelectCustomFolder = async () => {
    const parsedId = parseFolderIdFromInput(customFolderInput);
    if (!parsedId) {
      setLibraryError(_('Paste a valid Google Drive folder URL or folder ID.'));
      return;
    }
    setCustomFolderInput('');
    await runFolderScan(parsedId, parsedId);
  };

  const accountLabel = dv?.accountLabel || stored?.accountLabel || _('Google Account');
  const selectedFolderId = dv?.rootFolderId ?? '';
  const selectedFolderName = dv?.rootFolderName ?? '';

  if (isActive) {
    return (
      <div className='space-y-5'>
        <FileSyncForm
          kind='gdrive'
          stored={stored ?? {}}
          persist={persistGDrive}
          syncNowDisabled={sessionExpired}
        />

        {!isWebOnly && (
          <div className='space-y-4'>
            <BoxedList
              title={_('Google Drive Library')}
              description={
                dv?.enabled
                  ? `${accountLabel} · ${_('{{count}} book(s) indexed', { count: books.length })}${
                      selectedFolderId ? ` · ${selectedFolderName || selectedFolderId}` : ''
                    }`
                  : undefined
              }
            >
              {(!dv?.enabled || sessionReady === false) && (
                <SettingsRow
                  label={_('Drive Library access')}
                  description={
                    sessionReady === false && dv?.enabled
                      ? _('Session expired — sign in again to scan library folders')
                      : _('Connect read-only access or set a Google OAuth Client ID')
                  }
                >
                  <button
                    type='button'
                    onClick={() => void handleNativeConnect()}
                    disabled={isConnecting}
                    className={clsx(secondaryButtonClass, isConnecting && 'opacity-60')}
                  >
                    {isConnecting ? (
                      <span className='loading loading-spinner loading-xs' />
                    ) : (
                      _('Reconnect')
                    )}
                  </button>
                </SettingsRow>
              )}

              {dv?.enabled && sessionReady !== false && (
                <>
                  <SettingsRow
                    label={
                      selectedFolderId
                        ? selectedFolderName || selectedFolderId
                        : _('Library Folder')
                    }
                    description={
                      dv.lastSyncedAt
                        ? _('Last scanned {{time}}', {
                            time: new Date(dv.lastSyncedAt).toLocaleString(),
                          })
                        : _('Select a folder below to scan into your library')
                    }
                  >
                    <div className='flex items-center gap-2'>
                      <button
                        type='button'
                        onClick={() => void handleRefreshFolders()}
                        disabled={loadingRoots}
                        className={secondaryButtonClass}
                      >
                        <MdRefresh className={clsx('h-4 w-4', loadingRoots && 'animate-spin')} />
                        {_('Folders')}
                      </button>
                      {selectedFolderId && (
                        <button
                          type='button'
                          disabled={scanning}
                          onClick={() => void runFolderScan(selectedFolderId, selectedFolderName)}
                          className={clsx(secondaryButtonClass, scanning && 'opacity-50')}
                        >
                          {scanning ? (
                            <span className='loading loading-spinner loading-xs' />
                          ) : (
                            <MdCloudSync className='h-4 w-4' />
                          )}
                          {scanning ? _('Scanning…') : _('Rescan')}
                        </button>
                      )}
                    </div>
                  </SettingsRow>

                  {rootCandidates.map((candidate) => {
                    const isSelected = selectedFolderId === candidate.id;
                    return (
                      <button
                        key={candidate.id}
                        type='button'
                        disabled={scanning}
                        onClick={() => void runFolderScan(candidate.id, candidate.name)}
                        className={clsx(
                          'flex w-full items-center justify-between gap-3 px-4 py-2.5 text-left transition-colors',
                          isSelected ? 'bg-primary/10' : 'hover:bg-base-200/50',
                        )}
                      >
                        <div className='flex min-w-0 flex-1 items-center gap-2.5'>
                          <MdFolderOpen className='text-base-content/60 h-4 w-4 shrink-0' />
                          <div className='min-w-0'>
                            <p className='truncate text-sm font-medium'>{candidate.name}</p>
                            <p className='text-base-content/60 text-xs'>
                              {rootKindLabel(candidate.kind, _)}
                            </p>
                          </div>
                        </div>
                        <span className='text-primary shrink-0 text-xs font-medium'>
                          {isSelected ? _('Selected') : _('Select & Scan')}
                        </span>
                      </button>
                    );
                  })}

                  <SettingsRow label={_('Folder URL or ID')}>
                    <div className='flex flex-1 items-center justify-end gap-2'>
                      <SettingsInput
                        type='text'
                        value={customFolderInput}
                        onChange={(e) => setCustomFolderInput(e.target.value)}
                        placeholder={_('Paste Drive folder URL or ID…')}
                        aria-label={_('Paste Drive folder URL or ID')}
                      />
                      <button
                        type='button'
                        onClick={() => void handleSelectCustomFolder()}
                        disabled={scanning || !customFolderInput.trim()}
                        className={secondaryButtonClass}
                      >
                        {_('Scan')}
                      </button>
                    </div>
                  </SettingsRow>
                </>
              )}

              <SettingsRow
                label={_('Google OAuth Client ID')}
                description={
                  dv?.customClientId
                    ? _('Using your custom OAuth Client ID')
                    : _('Optional custom Google Cloud Client ID')
                }
              >
                <button
                  type='button'
                  onClick={() => setShowCustomClientForm((prev) => !prev)}
                  className={secondaryButtonClass}
                >
                  {showCustomClientForm ? _('Hide') : _('Configure')}
                </button>
              </SettingsRow>
            </BoxedList>

            {(scanning || scanProgress) && (
              <div className='bg-base-200/60 space-y-1 rounded-lg px-4 py-3 text-xs'>
                <div className='flex items-center gap-2 font-medium'>
                  <span className='loading loading-spinner loading-xs' />
                  <span>
                    {_('Scanning {{folders}} folder(s) · {{books}} book(s) found', {
                      folders: scanProgress?.foldersVisited ?? 0,
                      books: scanProgress?.booksFound ?? 0,
                    })}
                  </span>
                </div>
                {scanProgress?.currentFolderName && (
                  <p className='text-base-content/65 truncate'>{scanProgress.currentFolderName}</p>
                )}
              </div>
            )}

            {(libraryError || scanError || failedFolderIds.length > 0) && (
              <div className='bg-warning/15 text-base-content flex items-start gap-2 rounded-lg px-3.5 py-2.5 text-xs'>
                <MdWarningAmber className='text-warning mt-0.5 h-4 w-4 shrink-0' />
                <div className='space-y-0.5'>
                  {libraryError && <p className='text-error font-medium'>{libraryError}</p>}
                  {scanError && <p>{scanError}</p>}
                  {failedFolderIds.length > 0 && (
                    <p className='text-base-content/75'>
                      {_(
                        '{{count}} subfolder(s) failed to list; existing progress was preserved.',
                        {
                          count: failedFolderIds.length,
                        },
                      )}
                    </p>
                  )}
                </div>
              </div>
            )}

            {showCustomClientForm && (
              <GoogleOAuthClientForm onConnected={() => setShowCustomClientForm(false)} />
            )}
          </div>
        )}

        <div className='flex justify-end'>
          {sessionExpired ? (
            <button
              type='button'
              onClick={handleWebConnect}
              disabled={isConnecting}
              className={clsx(primaryButtonClass, isConnecting && 'opacity-60')}
            >
              {isConnecting ? (
                <>
                  <span className='loading loading-spinner loading-sm' />
                  {_('Waiting for sign-in…')}
                </>
              ) : (
                _('Reconnect')
              )}
            </button>
          ) : (
            <button type='button' onClick={handleDisconnect} className={disconnectButtonClass}>
              {_('Disconnect')}
            </button>
          )}
        </div>
      </div>
    );
  }

  if (isConfigured) {
    return (
      <div className='space-y-5'>
        <div className='flex justify-end gap-2'>
          <button type='button' onClick={handleDisconnect} className={disconnectButtonClass}>
            {_('Disconnect')}
          </button>
          <button type='button' onClick={handleActivate} className={primaryButtonClass}>
            {_('Use Google Drive')}
          </button>
        </div>
        <Tips>
          <li>
            {_('Connected as {{account}}. Turn {{provider}} on to start syncing.', {
              account: accountLabel,
              provider: 'Google Drive',
            })}
          </li>
        </Tips>
      </div>
    );
  }

  if (!isWebOnly && showCustomClientForm) {
    return (
      <div className='space-y-4'>
        <GoogleOAuthClientForm onConnected={() => setShowCustomClientForm(false)} />
        <div className='flex justify-start'>
          <button
            type='button'
            onClick={() => setShowCustomClientForm(false)}
            className={secondaryButtonClass}
          >
            {_('Back')}
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className='space-y-5'>
      <div className='flex flex-wrap items-center justify-end gap-2 pt-1'>
        {!isWebOnly && (
          <button
            type='button'
            onClick={() => setShowCustomClientForm(true)}
            className={secondaryButtonClass}
          >
            {_('Use custom Client ID')}
          </button>
        )}
        <button
          type='button'
          onClick={isWebOnly ? handleWebConnect : handleNativeConnect}
          disabled={isConnecting}
          className={clsx(primaryButtonClass, isConnecting && 'opacity-60')}
        >
          {isConnecting ? (
            <>
              <span className='loading loading-spinner loading-sm' />
              {_('Waiting for sign-in…')}
            </>
          ) : (
            _('Connect Google Drive')
          )}
        </button>
      </div>
      <Tips>
        <li>{_('Sign-in opens in your browser.')}</li>
        {isWebOnly ? (
          <li>{_('AudioRead only accesses the files it creates in your Drive.')}</li>
        ) : (
          <li>
            {_(
              'AudioRead only accesses your selected library folder (read-only) and synced app data in your Drive.',
            )}
          </li>
        )}
      </Tips>
    </div>
  );
};

export default GoogleDriveForm;
