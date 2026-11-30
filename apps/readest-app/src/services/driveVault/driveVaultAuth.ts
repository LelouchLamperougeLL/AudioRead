import { fetch as tauriFetch } from '@tauri-apps/plugin-http';
import { openUrl } from '@tauri-apps/plugin-opener';
import {
  cancel as cancelOAuthServer,
  onUrl as onOAuthUrl,
  start as startOAuthServer,
} from '@fabianlars/tauri-plugin-oauth';
import { isTauriAppPlatform } from '@/services/environment';
import { getOSPlatform } from '@/utils/misc';
import {
  createKeychainTokenPersistence,
  type TokenPersistence,
} from '@/services/sync/providers/oauth/keychainTokenStore';
import { runAndroidOAuth } from '@/services/sync/providers/oauth/oauthAndroid';
import { runDesktopDeepLinkOAuth } from '@/services/sync/providers/oauth/oauthDesktop';
import { runOAuthFlow } from '@/services/sync/providers/oauth/oauthFlow';
import { PersistedOAuth } from '@/services/sync/providers/oauth/persistedOAuth';
import { createPkcePair } from '@/services/sync/providers/oauth/pkce';
import {
  exchangeCode,
  type FetchFn,
  type TokenSet,
} from '@/services/sync/providers/oauth/tokenEndpoint';
import {
  buildGoogleOAuthConfig,
  GOOGLE_AUTH_ENDPOINT,
  GOOGLE_TOKEN_ENDPOINT,
} from '@/services/sync/providers/gdrive/googleOAuthConfig';
import {
  clearDriveClientMeta,
  createDriveTokenPersistence,
  saveDriveClientMeta,
} from '@/services/sync/providers/gdrive/driveTokenStore';
import { resetFileSyncProviderCache } from '@/services/sync/file/providerRegistry';
import { resolveGoogleAccountLabel } from '@/services/sync/providers/gdrive/googleDriveAuth';
import { DriveApiClient } from './driveApi';
import type { DriveVaultAuthMode, TheVaultCheckResult } from './types';

export const DRIVE_READONLY_SCOPE = 'https://www.googleapis.com/auth/drive.readonly';
export const DRIVE_FILE_SCOPE = 'https://www.googleapis.com/auth/drive.file';
export const DRIVE_SYNC_SCOPES = `${DRIVE_READONLY_SCOPE} ${DRIVE_FILE_SCOPE}`;
export const DRIVE_VAULT_KEYCHAIN_KEY = 'audioread.drive_vault.oauth';
const GOOGLE_REVOKE_ENDPOINT = 'https://oauth2.googleapis.com/revoke';

export class VaultAccessDeniedError extends Error {
  constructor(message = 'This Google account does not have access to The Vault\\Audiobooks.') {
    super(message);
    this.name = 'VaultAccessDeniedError';
  }
}

export class VaultInviteCodeError extends Error {
  constructor(message = 'Invalid Vault invite code.') {
    super(message);
    this.name = 'VaultInviteCodeError';
  }
}

export const getDefaultVaultMemberClientId = (): string =>
  (process.env['NEXT_PUBLIC_AUDIOREAD_GDRIVE_CLIENT_ID'] ?? '').trim();

export const getConfiguredVaultInviteHash = (): string =>
  (process.env['NEXT_PUBLIC_AUDIOREAD_VAULT_INVITE_HASH'] ?? '').trim().toLowerCase();

export const getConfiguredExplicitVaultFolderId = (): string | undefined =>
  (process.env['NEXT_PUBLIC_DEFAULT_VAULT_FOLDER_ID'] ?? '').trim() || undefined;

const sha256Hex = async (input: string): Promise<string> => {
  const bytes = new TextEncoder().encode(input);
  const digest = await crypto.subtle.digest('SHA-256', bytes);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
};

/**
 * Verifies an optional Vault invite code before calling Google OAuth so random
 * internet users don't burn the ~100-user unverified OAuth quota.
 * When `NEXT_PUBLIC_AUDIOREAD_VAULT_INVITE_HASH` is unset, the invite gate stays open.
 */
export const verifyVaultInviteCode = async (
  inviteCode: string | undefined,
  expectedHash = getConfiguredVaultInviteHash(),
): Promise<boolean> => {
  if (!expectedHash) return true;
  const candidate = (inviteCode ?? '').trim();
  if (!candidate) return false;
  return (await sha256Hex(candidate)) === expectedHash;
};

/**
 * Local storage/session persistence fallback strictly for non-Tauri web environments
 * or tests; native desktop & Android ALWAYS prefer the OS keychain.
 */
class WebFallbackTokenPersistence implements TokenPersistence {
  private readonly storageKey = 'audioread_drive_vault_tokens_v1';

  async load(): Promise<TokenSet | null> {
    if (typeof window === 'undefined' || !window.localStorage) return null;
    try {
      const raw = window.localStorage.getItem(this.storageKey);
      if (!raw) return null;
      const parsed = JSON.parse(raw) as Partial<TokenSet>;
      return parsed.refreshToken
        ? { accessToken: parsed.accessToken ?? '', refreshToken: parsed.refreshToken, expiresAt: 0 }
        : null;
    } catch {
      return null;
    }
  }

  async save(tokens: TokenSet): Promise<void> {
    if (typeof window === 'undefined' || !window.localStorage) return;
    window.localStorage.setItem(
      this.storageKey,
      JSON.stringify({ refreshToken: tokens.refreshToken }),
    );
  }

  async clear(): Promise<void> {
    if (typeof window === 'undefined' || !window.localStorage) return;
    window.localStorage.removeItem(this.storageKey);
  }
}

const getFetchFn = (): FetchFn =>
  isTauriAppPlatform() ? (tauriFetch as unknown as FetchFn) : (input, init) => fetch(input, init);

const resolvePersistence = async (): Promise<TokenPersistence> => {
  const keychain = await createKeychainTokenPersistence(
    DRIVE_VAULT_KEYCHAIN_KEY,
    'AudioRead Drive Vault',
  );
  return keychain ?? new WebFallbackTokenPersistence();
};

export const revokeGoogleToken = async (
  token: string,
  fetchFn: FetchFn = getFetchFn(),
): Promise<void> => {
  const clean = token.trim();
  if (!clean) return;
  try {
    await fetchFn(`${GOOGLE_REVOKE_ENDPOINT}?token=${encodeURIComponent(clean)}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    });
  } catch (err) {
    console.warn('[DriveVault] Token revoke failed (non-fatal):', err);
  }
};

/**
 * Runs a PKCE flow on a local `http://127.0.0.1:<port>` loopback listener for
 * user-supplied Google Cloud Desktop OAuth clients on desktop Tauri builds.
 */
const runDesktopLoopbackOAuth = async (
  clientId: string,
  clientSecret: string | undefined,
  scope: string,
  fetchFn: FetchFn,
): Promise<TokenSet> => {
  const port = await startOAuthServer();
  const redirectUri = `http://127.0.0.1:${port}`;
  let unlistenUrl: (() => void) | undefined;

  try {
    return await runOAuthFlow(scope, {
      createPkcePair,
      newState: () => crypto.randomUUID(),
      clientId,
      openUrl: (url) => openUrl(url),
      awaitRedirect: () =>
        new Promise<string>((resolve, reject) => {
          const timer = setTimeout(() => {
            reject(new Error('Google sign-in timed out'));
          }, 15 * 60_000);
          onOAuthUrl((url) => {
            clearTimeout(timer);
            resolve(url);
          })
            .then((dispose) => {
              unlistenUrl = dispose;
            })
            .catch((err) => {
              clearTimeout(timer);
              reject(err);
            });
        }),
      redirectUri,
      authEndpoint: GOOGLE_AUTH_ENDPOINT,
      authParams: {
        access_type: 'offline',
        prompt: 'consent',
      },
      exchange: ({ code, verifier, redirectUri: uri }) =>
        exchangeCode(
          {
            code,
            verifier,
            clientId,
            clientSecret,
            redirectUri: uri,
            tokenEndpoint: GOOGLE_TOKEN_ENDPOINT,
          },
          fetchFn,
        ),
    });
  } finally {
    unlistenUrl?.();
    await cancelOAuthServer(port).catch(() => {});
  }
};

const runGoogleOAuthForDriveVault = async (params: {
  clientId: string;
  clientSecret?: string;
  useLoopback?: boolean;
}): Promise<TokenSet> => {
  const { clientId, clientSecret, useLoopback } = params;
  const fetchFn = getFetchFn();
  const os = getOSPlatform();

  if (useLoopback && isTauriAppPlatform() && os !== 'android' && os !== 'ios') {
    return runDesktopLoopbackOAuth(clientId, clientSecret, DRIVE_SYNC_SCOPES, fetchFn);
  }

  const config = buildGoogleOAuthConfig(clientId, DRIVE_SYNC_SCOPES);
  if (isTauriAppPlatform() && os === 'android') {
    return runAndroidOAuth(config, fetchFn);
  }
  if (isTauriAppPlatform() && (os === 'windows' || os === 'macos' || os === 'linux')) {
    return runDesktopDeepLinkOAuth(config, fetchFn);
  }

  throw new Error('Drive Vault OAuth sign-in is currently supported on Windows and Android apps.');
};

export interface DriveVaultConnectResult {
  accountLabel: string | null;
  mode: DriveVaultAuthMode;
  vaultCheck?: TheVaultCheckResult;
}

class DriveVaultAuthManager {
  private oauth: PersistedOAuth | null = null;
  private persistence: TokenPersistence | null = null;
  private activeClientId = '';
  private activeClientSecret: string | undefined;

  async configure(clientId?: string, clientSecret?: string): Promise<void> {
    const cleanId = (clientId ?? '').trim() || getDefaultVaultMemberClientId();
    const cleanSecret = clientSecret?.trim() || undefined;
    if (!this.persistence) {
      this.persistence = await resolvePersistence();
    }
    if (this.oauth && this.activeClientId === cleanId && this.activeClientSecret === cleanSecret) {
      return;
    }
    this.activeClientId = cleanId;
    this.activeClientSecret = cleanSecret;
    this.oauth = cleanId
      ? new PersistedOAuth({
          clientId: cleanId,
          clientSecret: cleanSecret,
          tokenEndpoint: GOOGLE_TOKEN_ENDPOINT,
          fetchFn: getFetchFn(),
          persistence: this.persistence,
          providerLabel: 'AudioRead Drive Vault',
          resolveAccountLabel: resolveGoogleAccountLabel,
        })
      : null;
  }

  async restore(customClientId?: string, customClientSecret?: string): Promise<boolean> {
    await this.configure(customClientId, customClientSecret);
    if (!this.persistence || !this.oauth) return false;
    const saved = await this.persistence.load();
    return Boolean(saved?.refreshToken);
  }

  async getAccessToken(): Promise<string> {
    if (!this.oauth) {
      throw new Error('Drive Vault is not configured with a Google OAuth Client ID.');
    }
    return this.oauth.getAccessToken();
  }

  async forceRefreshToken(): Promise<string | null> {
    if (!this.oauth) return null;
    try {
      return await this.oauth.getAccessToken();
    } catch {
      return null;
    }
  }

  /**
   * Vault Member Sign-In (`The Vault\Audiobooks`):
   * 1. Validates optional invite code before invoking Google OAuth.
   * 2. Authenticates using the built-in AudioRead OAuth Client ID.
   * 3. Verifies shared access to `The Vault` -> `Audiobooks`; if absent, revokes
   *    the token immediately so non-members cannot use the member client.
   */
  async connectVaultMember(inviteCode?: string): Promise<DriveVaultConnectResult> {
    if (!(await verifyVaultInviteCode(inviteCode))) {
      throw new VaultInviteCodeError();
    }
    const clientId = getDefaultVaultMemberClientId();
    if (!clientId) {
      throw new Error(
        'Member Google OAuth Client ID is not configured in this build. Use Personal Google Drive with your own Client ID.',
      );
    }

    const fetchFn = getFetchFn();
    const tokens = await runGoogleOAuthForDriveVault({ clientId });
    const driveApi = new DriveApiClient({
      getAccessToken: async () => tokens.accessToken,
      fetchFn: (url, init) => fetchFn(url, init ?? {}),
    });

    const vaultCheck = await driveApi.verifyTheVaultAudiobooksAccess(
      getConfiguredExplicitVaultFolderId(),
    );
    if (!vaultCheck.found) {
      await revokeGoogleToken(tokens.refreshToken ?? tokens.accessToken, fetchFn);
      if (!this.persistence) this.persistence = await resolvePersistence();
      await this.persistence.clear();
      this.oauth = null;
      throw new VaultAccessDeniedError();
    }

    if (!this.persistence) this.persistence = await resolvePersistence();
    await this.persistence.save(tokens);
    await saveDriveClientMeta({ clientId });
    const fileSyncPersistence = await createDriveTokenPersistence();
    if (fileSyncPersistence) {
      await fileSyncPersistence.save(tokens);
    }
    resetFileSyncProviderCache();
    this.activeClientId = clientId;
    this.activeClientSecret = undefined;
    this.oauth = new PersistedOAuth({
      clientId,
      tokenEndpoint: GOOGLE_TOKEN_ENDPOINT,
      fetchFn,
      persistence: this.persistence,
      providerLabel: 'AudioRead Drive Vault',
      resolveAccountLabel: resolveGoogleAccountLabel,
      initialTokens: tokens,
    });

    const accountLabel = await resolveGoogleAccountLabel(tokens.accessToken, fetchFn);
    return { accountLabel, mode: 'vault_member', vaultCheck };
  }

  /**
   * Personal Google Drive Sign-In using the user's own Google Cloud Client ID.
   * Supports Desktop loopback (`useLoopback = true` / clientSecret provided) on
   * desktop or iOS-type deep links.
   */
  async connectPersonalClient(params: {
    clientId: string;
    clientSecret?: string;
    useLoopback?: boolean;
  }): Promise<DriveVaultConnectResult> {
    const cleanId = params.clientId.trim();
    const cleanSecret = params.clientSecret?.trim() || undefined;
    if (!cleanId) {
      throw new Error('Please enter your Google Cloud OAuth Client ID first.');
    }

    const fetchFn = getFetchFn();
    const os = getOSPlatform();
    const shouldUseLoopback =
      Boolean(params.useLoopback || cleanSecret) && os !== 'android' && os !== 'ios';

    const tokens = await runGoogleOAuthForDriveVault({
      clientId: cleanId,
      clientSecret: cleanSecret,
      useLoopback: shouldUseLoopback,
    });

    if (!this.persistence) this.persistence = await resolvePersistence();
    await this.persistence.save(tokens);
    await saveDriveClientMeta({
      clientId: cleanId,
      ...(cleanSecret ? { clientSecret: cleanSecret } : {}),
    });
    const fileSyncPersistence = await createDriveTokenPersistence();
    if (fileSyncPersistence) {
      await fileSyncPersistence.save(tokens);
    }
    resetFileSyncProviderCache();
    this.activeClientId = cleanId;
    this.activeClientSecret = cleanSecret;
    this.oauth = new PersistedOAuth({
      clientId: cleanId,
      clientSecret: cleanSecret,
      tokenEndpoint: GOOGLE_TOKEN_ENDPOINT,
      fetchFn,
      persistence: this.persistence,
      providerLabel: 'AudioRead Drive Vault',
      resolveAccountLabel: resolveGoogleAccountLabel,
      initialTokens: tokens,
    });

    const accountLabel = await resolveGoogleAccountLabel(tokens.accessToken, fetchFn);
    return { accountLabel, mode: 'personal_client' };
  }

  async disconnect(): Promise<void> {
    if (!this.persistence) this.persistence = await resolvePersistence();
    try {
      const saved = await this.persistence.load();
      const tokenToRevoke = saved?.refreshToken || saved?.accessToken;
      if (tokenToRevoke) {
        await revokeGoogleToken(tokenToRevoke, getFetchFn());
      }
    } catch {
      // Clear local persistence regardless of network revoke outcome.
    }
    await this.persistence.clear();
    const fileSyncPersistence = await createDriveTokenPersistence();
    if (fileSyncPersistence) {
      await fileSyncPersistence.clear().catch(() => {});
    }
    await clearDriveClientMeta();
    resetFileSyncProviderCache();
    this.oauth = null;
  }
}

export const driveVaultAuth = new DriveVaultAuthManager();

export const createDriveVaultApiClient = (): DriveApiClient => {
  const fetchFn = getFetchFn();
  return new DriveApiClient({
    getAccessToken: () => driveVaultAuth.getAccessToken(),
    onUnauthorized: () => driveVaultAuth.forceRefreshToken(),
    fetchFn: (url, init) => fetchFn(url, init ?? {}),
  });
};
