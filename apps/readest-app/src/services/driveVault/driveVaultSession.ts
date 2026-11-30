import type { EnvConfigType } from '@/services/environment';
import { persistCloudProviderEnabled } from '@/services/sync/cloudSyncActivation';
import { runGoogleDriveDisconnect } from '@/services/sync/providers/gdrive/googleDriveConnect';
import { useDriveVaultStore } from '@/store/driveVaultStore';
import { useSettingsStore } from '@/store/settingsStore';
import type { AppService } from '@/types/system';
import {
  driveVaultAuth,
  getConfiguredExplicitVaultFolderId,
  getDefaultVaultMemberClientId,
  VaultAccessDeniedError,
} from './driveVaultAuth';
import { removeDriveVaultBooksFromMainLibrary } from './driveVaultBookshelf';
import type { DriveScanOutcome, DriveVaultRootCandidate, DriveVaultSettings } from './types';

export type AutoVaultConnectOutcome =
  | {
      status: 'connected';
      accountLabel: string | null;
      rootFolderId: string;
      rootFolderName: string;
    }
  | { status: 'needs_client_id' };

const persistGoogleSyncAndVault = async (
  envConfig: EnvConfigType,
  accountLabel: string,
  driveVault: DriveVaultSettings,
): Promise<void> => {
  await persistCloudProviderEnabled(envConfig, 'gdrive', true, (s) => ({
    ...s,
    googleDrive: {
      ...s.googleDrive,
      accountLabel,
    },
    driveVault,
  }));
};

/**
 * Unified first step when clicking `Import Books -> Google Drive`:
 * runs built-in Client ID OAuth if configured, silently checks `\The Vault\Audiobooks\`,
 * and either connects + auto-scans into the main library OR silently prompts
 * for the user's own Google OAuth Client ID (without any Vault error banners).
 */
export const connectGoogleDriveWithAutoVaultCheck = async (
  envConfig: EnvConfigType,
): Promise<AutoVaultConnectOutcome> => {
  if (!getDefaultVaultMemberClientId()) {
    return { status: 'needs_client_id' };
  }

  let res;
  try {
    res = await driveVaultAuth.connectVaultMember();
  } catch (err) {
    if (err instanceof VaultAccessDeniedError) {
      return { status: 'needs_client_id' };
    }
    throw err;
  }

  const rootFolderId = res.vaultCheck?.audiobooksFolderId ?? res.vaultCheck?.vaultRootId ?? '';
  const rootFolderName = res.vaultCheck?.audiobooksFolderId
    ? 'The Vault / Audiobooks'
    : (res.vaultCheck?.vaultName ?? 'The Vault');
  const accountLabel = res.accountLabel ?? 'Google Drive';

  await persistGoogleSyncAndVault(envConfig, accountLabel, {
    enabled: true,
    mode: 'vault_member',
    accountLabel,
    rootFolderId: rootFolderId || undefined,
    rootFolderName: rootFolderId ? rootFolderName : undefined,
    vaultAudiobooksFolderId: res.vaultCheck?.audiobooksFolderId,
    customClientId: undefined,
    customClientSecret: undefined,
  });

  const store = useDriveVaultStore.getState();
  void store.refreshRootCandidates(getConfiguredExplicitVaultFolderId()).catch(() => {});
  if (rootFolderId) {
    void scanGoogleDriveFolderAndSave({
      envConfig,
      folderId: rootFolderId,
      folderName: rootFolderName,
    });
  }

  return { status: 'connected', accountLabel, rootFolderId, rootFolderName };
};

export const connectGoogleDriveWithCustomClient = async (params: {
  envConfig: EnvConfigType;
  clientId: string;
  clientSecret?: string;
  useLoopback?: boolean;
}): Promise<{
  accountLabel: string;
  candidates: DriveVaultRootCandidate[];
  autoScanned: boolean;
}> => {
  const { envConfig, clientId, clientSecret, useLoopback } = params;
  const cleanId = clientId.trim();
  const cleanSecret = clientSecret?.trim() || undefined;

  const res = await driveVaultAuth.connectPersonalClient({
    clientId: cleanId,
    clientSecret: cleanSecret,
    useLoopback,
  });

  const accountLabel = res.accountLabel ?? 'Google Drive';
  const store = useDriveVaultStore.getState();
  const candidates = await store
    .refreshRootCandidates(getConfiguredExplicitVaultFolderId())
    .catch(() => [] as DriveVaultRootCandidate[]);

  const preferred = candidates.find((c) => c.kind === 'the_vault') ?? candidates[0] ?? undefined;

  await persistGoogleSyncAndVault(envConfig, accountLabel, {
    enabled: true,
    mode: 'personal_client',
    accountLabel,
    customClientId: cleanId,
    customClientSecret: cleanSecret,
    rootFolderId: preferred?.id,
    rootFolderName: preferred?.name,
    vaultAudiobooksFolderId:
      preferred?.kind === 'the_vault' ? preferred.audiobooksFolderId : undefined,
  });

  if (preferred?.id) {
    void scanGoogleDriveFolderAndSave({
      envConfig,
      folderId: preferred.id,
      folderName: preferred.name,
    });
  }

  return { accountLabel, candidates, autoScanned: Boolean(preferred?.id) };
};

export const scanGoogleDriveFolderAndSave = async (params: {
  envConfig: EnvConfigType;
  folderId: string;
  folderName?: string;
}): Promise<DriveScanOutcome | null> => {
  const { envConfig, folderId, folderName } = params;
  const cleanId = folderId.trim();
  if (!cleanId) return null;

  const store = useDriveVaultStore.getState();
  const outcome = await store.scanRoot(cleanId);

  const { settings, setSettings, saveSettings } = useSettingsStore.getState();
  const resolvedName =
    folderName ||
    store.rootCandidates.find((c) => c.id === cleanId)?.name ||
    settings.driveVault?.rootFolderName ||
    cleanId;

  const nextSettings = {
    ...settings,
    driveVault: {
      ...(settings.driveVault ?? { enabled: true }),
      enabled: true,
      rootFolderId: cleanId,
      rootFolderName: resolvedName,
      lastSyncedAt: Date.now(),
    },
  };
  setSettings(nextSettings);
  await saveSettings(envConfig, nextSettings);
  return outcome;
};

export const disconnectGoogleDriveAll = async (
  envConfig: EnvConfigType,
  appService: AppService | null | undefined,
): Promise<void> => {
  await driveVaultAuth.disconnect();
  await runGoogleDriveDisconnect();
  await useDriveVaultStore.getState().clearCatalog();
  await removeDriveVaultBooksFromMainLibrary(appService);
  await persistCloudProviderEnabled(envConfig, 'gdrive', false, (s) => ({
    ...s,
    googleDrive: { ...s.googleDrive, accountLabel: undefined },
    driveVault: { enabled: false },
  }));
};
