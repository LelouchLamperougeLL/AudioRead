/**
 * UI actions shared by the Drive library entry points (Import → Google Drive,
 * the edition picker, the account prompt and the Google Drive settings page).
 */
import type { TranslationFunc } from '@/hooks/useTranslation';
import { loggableError } from '@/services/driveLibrary/driveApi';
import { classifyDriveError, driveScanErrorMessage } from '@/services/driveLibrary/errors';
import { syncDriveLibrary, type DriveSyncOutcome } from '@/services/driveLibrary/library';
import type { GoogleConnectionState } from '@/services/sync/providers/gdrive/googleConnection';
import { useSettingsStore } from '@/store/settingsStore';
import type { GoogleDriveSettings } from '@/types/settings';
import type { AppService } from '@/types/system';
import { eventDispatcher } from '@/utils/event';

/** Settings → Integrations → Google Drive → Google OAuth Client ID. */
export const openGoogleClientIdPage = (): void => {
  const { setRequestedPanel, setRequestedSubPage, setSettingsDialogOpen } =
    useSettingsStore.getState();
  setRequestedPanel('Integrations');
  setRequestedSubPage('gdrive-client');
  setSettingsDialogOpen(true);
};

/** Settings → Integrations → Google Drive. */
export const openGoogleDriveSettings = (): void => {
  const { setRequestedPanel, setRequestedSubPage, setSettingsDialogOpen } =
    useSettingsStore.getState();
  setRequestedPanel('Integrations');
  setRequestedSubPage('gdrive');
  setSettingsDialogOpen(true);
};

/**
 * Import → Google Drive scans straight away when Google is connected with drive.readonly
 * (a missing folder is routed to Settings by the scan); otherwise it asks for the account first.
 */
export const canScanDriveLibrary = (
  state: Pick<GoogleConnectionState, 'connected' | 'driveReadonly' | 'needsReconnect'> | null,
): boolean => !!state?.connected && state.driveReadonly && !state.needsReconnect;

export type GoogleAccountRow =
  | { kind: 'connect' }
  | { kind: 'reconnect'; reason: 'expired' | 'not-member' | 'no-grant' }
  | { kind: 'connected' };

/** What the Settings account row offers, from the stored account and the live grant. */
export const googleAccountRow = (p: {
  accountLabel?: string;
  libraryHidden?: GoogleDriveSettings['libraryHidden'];
  /** null on the web build and while loading */
  connection: Pick<GoogleConnectionState, 'connected' | 'needsReconnect'> | null;
  webSessionExpired: boolean;
}): GoogleAccountRow => {
  if (!p.accountLabel) return { kind: 'connect' };
  if (p.webSessionExpired) return { kind: 'reconnect', reason: 'expired' };
  if (p.connection && !p.connection.connected) return { kind: 'reconnect', reason: 'no-grant' };
  if (p.connection?.needsReconnect) return { kind: 'reconnect', reason: 'expired' };
  if (p.libraryHidden === 'not-member') return { kind: 'reconnect', reason: 'not-member' };
  return { kind: 'connected' };
};

/** The connect row of the edition picker: none while the grant is live. */
export const drivePickerConnectRow = (
  state: Pick<GoogleConnectionState, 'connected' | 'needsReconnect'> | null,
): 'none' | 'connect' | 'reconnect' => {
  if (!state?.connected) return 'connect';
  return state.needsReconnect ? 'reconnect' : 'none';
};

const toast = (type: 'info' | 'success' | 'warning' | 'error', message: string) =>
  eventDispatcher.dispatch('toast', { type, message, timeout: 4000 });

/** A user-facing line for a scan outcome; null when there is nothing to say. */
export const describeDriveSyncOutcome = (
  _: TranslationFunc,
  outcome: DriveSyncOutcome,
): { type: 'success' | 'warning' | 'error'; message: string } | null => {
  switch (outcome.status) {
    case 'ok':
      return outcome.hadErrors
        ? {
            type: 'warning',
            message: _('Google Drive library updated. Some folders could not be read.'),
          }
        : {
            type: 'success',
            message: _('Google Drive library updated: {{count}} books', { count: outcome.books }),
          };
    case 'not-connected':
      return { type: 'warning', message: _('Connect Google Drive to use your Drive library') };
    case 'needs-drive-access':
      return {
        type: 'warning',
        message: _('Allow AudioRead to see your Google Drive files to use your Drive library'),
      };
    case 'not-member':
      return {
        type: 'warning',
        message: _(
          "This Google account is not on this build's Vault list. Your Drive books are hidden, not deleted.",
        ),
      };
    case 'no-folder':
      return {
        type: 'warning',
        message: _('Choose a library folder in Settings → Google Drive'),
      };
    case 'needs-reconnect':
      return { type: 'warning', message: driveScanErrorMessage(_, 'needs-reconnect') };
    case 'cancelled':
      return null;
    case 'error':
      return { type: 'error', message: driveScanErrorMessage(_, outcome.kind) };
  }
};

/**
 * A user-started scan: says it started, then reports the outcome. Never throws
 * (an unfinished service reports as a failed scan).
 */
export const runDriveLibrarySync = async (
  appService: AppService | null | undefined,
  _: TranslationFunc,
): Promise<DriveSyncOutcome | null> => {
  if (!appService) return null;
  toast('info', _('Scanning Google Drive…'));
  let outcome: DriveSyncOutcome;
  try {
    outcome = await syncDriveLibrary(appService, { force: true });
  } catch (e) {
    console.warn('[drive-library] scan failed', loggableError(e));
    outcome = { status: 'error', kind: classifyDriveError(e) };
  }
  const line = describeDriveSyncOutcome(_, outcome);
  if (line) toast(line.type, line.message);
  if (outcome.status === 'no-folder') openGoogleDriveSettings();
  return outcome;
};
