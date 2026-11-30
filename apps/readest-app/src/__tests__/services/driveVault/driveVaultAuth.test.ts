// @vitest-environment jsdom
import { createHash } from 'node:crypto';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { isAudiobook } from '@/utils/audiobook';

const mockState = vi.hoisted(() => ({
  platform: 'windows' as 'windows' | 'android' | 'ios' | 'macos' | 'linux' | 'unknown',
  tauri: true,
  loopbackCb: null as ((url: string) => void) | null,
  revokedUrls: [] as string[],
  keychainSaved: null as unknown,
  keychainCleared: false,
  hasVaultAudiobooks: false,
  tokenExchanges: [] as Array<Record<string, string>>,
  openedAuthUrls: [] as string[],
  deepLinkAuthParams: [] as Array<{ scope?: string }>,
  syncTokensSaved: null as unknown,
  syncTokensCleared: false,
  clientMetaSaved: null as unknown,
  clientMetaCleared: false,
  providerCacheResetCount: 0,
}));

vi.mock('@tauri-apps/plugin-http', () => ({
  fetch: vi.fn(async (url: string, init?: RequestInit) => {
    const str = String(url);
    if (str.startsWith('https://oauth2.googleapis.com/revoke')) {
      mockState.revokedUrls.push(str);
      return new Response('', { status: 200 });
    }
    if (str.includes('/oauth2/v4/token') || str.includes('oauth2.googleapis.com/token')) {
      const bodyStr = typeof init?.body === 'string' ? init.body : String(init?.body ?? '');
      const params = Object.fromEntries(new URLSearchParams(bodyStr).entries());
      mockState.tokenExchanges.push(params);
      return new Response(
        JSON.stringify({
          access_token: 'acc-123',
          refresh_token: 'ref-456',
          expires_in: 3600,
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      );
    }
    if (str.includes('/drive/v3/about')) {
      return new Response(
        JSON.stringify({
          user: { displayName: 'Vault Member', emailAddress: 'member@example.com' },
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      );
    }
    if (str.includes('/drive/v3/files')) {
      const u = new URL(str);
      const q = u.searchParams.get('q') ?? '';
      if (q.includes('sharedWithMe = true') && mockState.hasVaultAudiobooks) {
        return new Response(
          JSON.stringify({
            files: [
              {
                id: 'vault-root',
                name: 'The Vault',
                mimeType: 'application/vnd.google-apps.folder',
              },
            ],
          }),
          { status: 200 },
        );
      }
      if (q.includes("'vault-root' in parents") && mockState.hasVaultAudiobooks) {
        return new Response(
          JSON.stringify({
            files: [
              {
                id: 'vault-audiobooks',
                name: 'Audiobooks',
                mimeType: 'application/vnd.google-apps.folder',
              },
            ],
          }),
          { status: 200 },
        );
      }
      return new Response(JSON.stringify({ files: [] }), { status: 200 });
    }
    return new Response('{}', { status: 200 });
  }),
}));

vi.mock('@tauri-apps/plugin-opener', () => ({
  openUrl: vi.fn(async (url: string) => {
    mockState.openedAuthUrls.push(url);
    const state = new URL(url).searchParams.get('state') ?? '';
    const cb = mockState.loopbackCb;
    if (cb) {
      queueMicrotask(() => cb(`http://127.0.0.1:43210/?code=auth-code&state=${state}`));
    }
  }),
}));

vi.mock('@fabianlars/tauri-plugin-oauth', () => ({
  start: vi.fn(async () => 43210),
  cancel: vi.fn(async () => {}),
  onUrl: vi.fn(async (cb: (url: string) => void) => {
    mockState.loopbackCb = cb;
    return () => {
      mockState.loopbackCb = null;
    };
  }),
}));

vi.mock('@/services/environment', () => ({
  isTauriAppPlatform: () => mockState.tauri,
  getInitializedAppService: () => null,
}));

vi.mock('@/utils/misc', async () => {
  const actual = await vi.importActual<typeof import('@/utils/misc')>('@/utils/misc');
  return {
    ...actual,
    getOSPlatform: () => mockState.platform,
  };
});

vi.mock('@/services/sync/providers/oauth/oauthDesktop', () => ({
  runDesktopDeepLinkOAuth: vi.fn(async (params: { scope?: string }) => {
    mockState.deepLinkAuthParams.push(params);
    return {
      accessToken: 'acc-123',
      refreshToken: 'ref-456',
      expiresAt: Date.now() + 3600_000,
    };
  }),
}));

vi.mock('@/services/sync/providers/oauth/oauthAndroid', () => ({
  runAndroidOAuth: vi.fn(async () => ({
    accessToken: 'acc-123',
    refreshToken: 'ref-456',
    expiresAt: Date.now() + 3600_000,
  })),
}));

vi.mock('@/services/sync/providers/oauth/keychainTokenStore', () => ({
  createKeychainTokenPersistence: vi.fn(async () => ({
    load: async () => mockState.keychainSaved,
    save: async (tokens: unknown) => {
      mockState.keychainSaved = tokens;
    },
    clear: async () => {
      mockState.keychainSaved = null;
      mockState.keychainCleared = true;
    },
  })),
}));

vi.mock('@/services/sync/providers/gdrive/driveTokenStore', () => ({
  createDriveTokenPersistence: vi.fn(async () => ({
    load: async () => mockState.syncTokensSaved,
    save: async (tokens: unknown) => {
      mockState.syncTokensSaved = tokens;
    },
    clear: async () => {
      mockState.syncTokensSaved = null;
      mockState.syncTokensCleared = true;
    },
  })),
  saveDriveClientMeta: vi.fn(async (meta: unknown) => {
    mockState.clientMetaSaved = meta;
  }),
  clearDriveClientMeta: vi.fn(async () => {
    mockState.clientMetaSaved = null;
    mockState.clientMetaCleared = true;
  }),
}));

vi.mock('@/services/sync/file/providerRegistry', () => ({
  resetFileSyncProviderCache: vi.fn(() => {
    mockState.providerCacheResetCount += 1;
  }),
}));

import {
  DRIVE_SYNC_SCOPES,
  driveVaultAuth,
  VaultAccessDeniedError,
  verifyVaultInviteCode,
} from '@/services/driveVault/driveVaultAuth';

describe('driveVaultAuth & Drive Vault classification', () => {
  const origEnv = { ...process.env };

  beforeEach(() => {
    mockState.platform = 'windows';
    mockState.tauri = true;
    mockState.loopbackCb = null;
    mockState.revokedUrls = [];
    mockState.keychainSaved = null;
    mockState.keychainCleared = false;
    mockState.hasVaultAudiobooks = false;
    mockState.tokenExchanges = [];
    mockState.openedAuthUrls = [];
    mockState.deepLinkAuthParams = [];
    mockState.syncTokensSaved = null;
    mockState.syncTokensCleared = false;
    mockState.clientMetaSaved = null;
    mockState.clientMetaCleared = false;
    mockState.providerCacheResetCount = 0;
    process.env['NEXT_PUBLIC_AUDIOREAD_GDRIVE_CLIENT_ID'] = '999-member.apps.googleusercontent.com';
    process.env['NEXT_PUBLIC_AUDIOREAD_VAULT_INVITE_HASH'] = '';
  });

  afterEach(() => {
    process.env = { ...origEnv };
  });

  it('validates SHA-256 Vault invite code when configured and stays open when empty', async () => {
    expect(await verifyVaultInviteCode(undefined, '')).toBe(true);
    const expected = createHash('sha256').update('vault-secret').digest('hex');
    expect(await verifyVaultInviteCode('wrong', expected)).toBe(false);
    expect(await verifyVaultInviteCode('vault-secret', expected)).toBe(true);
  });

  it('revokes tokens and rejects with VaultAccessDeniedError when The Vault\\Audiobooks is absent', async () => {
    mockState.hasVaultAudiobooks = false;

    await expect(driveVaultAuth.connectVaultMember()).rejects.toBeInstanceOf(
      VaultAccessDeniedError,
    );
    expect(mockState.revokedUrls.length).toBe(1);
    expect(mockState.revokedUrls[0]).toContain('ref-456');
    expect(mockState.keychainCleared).toBe(true);
    expect(mockState.keychainSaved).toBeNull();
  });

  it('connects Vault Member when The Vault\\Audiobooks is present and mirrors File Sync tokens', async () => {
    mockState.hasVaultAudiobooks = true;

    const res = await driveVaultAuth.connectVaultMember();
    expect(res.mode).toBe('vault_member');
    expect(res.accountLabel).toBe('member@example.com');
    expect(res.vaultCheck?.audiobooksFolderId).toBe('vault-audiobooks');
    expect(mockState.keychainSaved).not.toBeNull();
    expect(mockState.syncTokensSaved).not.toBeNull();
    expect(mockState.clientMetaSaved).toEqual({
      clientId: '999-member.apps.googleusercontent.com',
    });
    expect(mockState.providerCacheResetCount).toBe(1);
    expect(mockState.deepLinkAuthParams[0]?.scope).toContain(
      'https://www.googleapis.com/auth/drive.readonly',
    );
    expect(mockState.deepLinkAuthParams[0]?.scope).toContain(
      'https://www.googleapis.com/auth/drive.file',
    );
    expect(DRIVE_SYNC_SCOPES).toBe(
      'https://www.googleapis.com/auth/drive.readonly https://www.googleapis.com/auth/drive.file',
    );
  });

  it('supports Personal Desktop OAuth clients with loopback redirect and mirrors credentials', async () => {
    const res = await driveVaultAuth.connectPersonalClient({
      clientId: 'user-desktop-id.apps.googleusercontent.com',
      clientSecret: 'user-desktop-secret',
      useLoopback: true,
    });

    expect(res.mode).toBe('personal_client');
    const scopeParam = new URL(mockState.openedAuthUrls[0]!).searchParams.get('scope') ?? '';
    expect(scopeParam).toContain('https://www.googleapis.com/auth/drive.readonly');
    expect(scopeParam).toContain('https://www.googleapis.com/auth/drive.file');
    expect(mockState.tokenExchanges[0]?.['client_id']).toBe(
      'user-desktop-id.apps.googleusercontent.com',
    );
    expect(mockState.tokenExchanges[0]?.['client_secret']).toBe('user-desktop-secret');
    expect(mockState.tokenExchanges[0]?.['redirect_uri']).toBe('http://127.0.0.1:43210');
    expect(mockState.syncTokensSaved).not.toBeNull();
    expect(mockState.clientMetaSaved).toEqual({
      clientId: 'user-desktop-id.apps.googleusercontent.com',
      clientSecret: 'user-desktop-secret',
    });
  });

  it('clears both Drive Library and File Sync credentials on disconnect', async () => {
    mockState.hasVaultAudiobooks = true;
    await driveVaultAuth.connectVaultMember();
    await driveVaultAuth.disconnect();

    expect(mockState.keychainCleared).toBe(true);
    expect(mockState.syncTokensCleared).toBe(true);
    expect(mockState.clientMetaCleared).toBe(true);
    expect(mockState.providerCacheResetCount).toBeGreaterThanOrEqual(2);
  });

  it('recognizes GDRIVEAUDIO as an audiobook format', () => {
    expect(isAudiobook({ format: 'GDRIVEAUDIO' })).toBe(true);
  });
});
