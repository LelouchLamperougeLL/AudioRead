// @vitest-environment node
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { EnvConfigType } from '@/services/environment';
import { VaultAccessDeniedError } from '@/services/driveVault/driveVaultAuth';

const mockState = vi.hoisted(() => ({
  defaultClientId: null as string | null,
  connectVaultMemberImpl: vi.fn(),
  persistCloudCalls: [] as Array<{ kind: string; enabled: boolean; extra?: unknown }>,
  refreshRootCalls: [] as Array<string | undefined>,
  scanRootCalls: [] as string[],
}));

vi.mock('@/services/driveVault/driveVaultAuth', async () => {
  const actual = await vi.importActual<typeof import('@/services/driveVault/driveVaultAuth')>(
    '@/services/driveVault/driveVaultAuth',
  );
  return {
    ...actual,
    getDefaultVaultMemberClientId: () => mockState.defaultClientId,
    getConfiguredExplicitVaultFolderId: () => undefined,
    driveVaultAuth: {
      connectVaultMember: () => mockState.connectVaultMemberImpl(),
      connectPersonalClient: vi.fn(),
      disconnect: vi.fn(),
    },
  };
});

vi.mock('@/services/sync/cloudSyncActivation', () => ({
  persistCloudProviderEnabled: vi.fn(
    async (
      _envConfig: EnvConfigType,
      kind: string,
      enabled: boolean,
      mutate?: (s: Record<string, unknown>) => Record<string, unknown>,
    ) => {
      const next = mutate ? mutate({ googleDrive: {}, driveVault: {} }) : undefined;
      mockState.persistCloudCalls.push({ kind, enabled, extra: next });
    },
  ),
}));

vi.mock('@/store/driveVaultStore', () => ({
  useDriveVaultStore: {
    getState: () => ({
      rootCandidates: [],
      refreshRootCandidates: vi.fn(async (explicit?: string) => {
        mockState.refreshRootCalls.push(explicit);
        return [];
      }),
      scanRoot: vi.fn(async (folderId: string) => {
        mockState.scanRootCalls.push(folderId);
        return {
          rootFolderId: folderId,
          books: [],
          failedFolderIds: [],
          hadErrors: false,
          scannedAt: Date.now(),
        };
      }),
      clearCatalog: vi.fn(),
    }),
  },
}));

vi.mock('@/store/settingsStore', () => ({
  useSettingsStore: {
    getState: () => ({
      settings: { driveVault: { enabled: false }, googleDrive: { enabled: false } },
      setSettings: vi.fn(),
      saveSettings: vi.fn(),
    }),
  },
}));

vi.mock('@/services/sync/providers/gdrive/googleDriveConnect', () => ({
  runGoogleDriveDisconnect: vi.fn(),
}));

import { connectGoogleDriveWithAutoVaultCheck } from '@/services/driveVault/driveVaultSession';

const envConfig = {} as EnvConfigType;

describe('driveVaultSession.connectGoogleDriveWithAutoVaultCheck', () => {
  beforeEach(() => {
    mockState.defaultClientId = 'built-in-client.apps.googleusercontent.com';
    mockState.connectVaultMemberImpl.mockReset();
    mockState.persistCloudCalls = [];
    mockState.refreshRootCalls = [];
    mockState.scanRootCalls = [];
  });

  it('falls back silently to needs_client_id when no built-in Client ID is embedded', async () => {
    mockState.defaultClientId = null;

    const outcome = await connectGoogleDriveWithAutoVaultCheck(envConfig);
    expect(outcome).toEqual({ status: 'needs_client_id' });
    expect(mockState.connectVaultMemberImpl).not.toHaveBeenCalled();
    expect(mockState.persistCloudCalls).toHaveLength(0);
  });

  it('falls back silently to needs_client_id when The Vault\\Audiobooks is absent', async () => {
    mockState.connectVaultMemberImpl.mockRejectedValue(
      new VaultAccessDeniedError('The Vault / Audiobooks folder not found.'),
    );

    const outcome = await connectGoogleDriveWithAutoVaultCheck(envConfig);
    expect(outcome).toEqual({ status: 'needs_client_id' });
    expect(mockState.persistCloudCalls).toHaveLength(0);
    expect(mockState.scanRootCalls).toHaveLength(0);
  });

  it('enables both File Sync and Drive Library and auto-scans when The Vault\\Audiobooks exists', async () => {
    mockState.connectVaultMemberImpl.mockResolvedValue({
      mode: 'vault_member',
      accountLabel: 'vaultuser@example.com',
      vaultCheck: {
        vaultRootId: 'vault-root',
        vaultName: 'The Vault',
        audiobooksFolderId: 'vault-audiobooks',
      },
    });

    const outcome = await connectGoogleDriveWithAutoVaultCheck(envConfig);
    expect(outcome).toEqual({
      status: 'connected',
      accountLabel: 'vaultuser@example.com',
      rootFolderId: 'vault-audiobooks',
      rootFolderName: 'The Vault / Audiobooks',
    });
    expect(mockState.persistCloudCalls).toHaveLength(1);
    expect(mockState.persistCloudCalls[0]?.kind).toBe('gdrive');
    expect(mockState.persistCloudCalls[0]?.enabled).toBe(true);
    expect(mockState.persistCloudCalls[0]?.extra).toMatchObject({
      googleDrive: { accountLabel: 'vaultuser@example.com' },
      driveVault: {
        enabled: true,
        mode: 'vault_member',
        rootFolderId: 'vault-audiobooks',
        rootFolderName: 'The Vault / Audiobooks',
      },
    });
    expect(mockState.scanRootCalls).toEqual(['vault-audiobooks']);
  });
});
