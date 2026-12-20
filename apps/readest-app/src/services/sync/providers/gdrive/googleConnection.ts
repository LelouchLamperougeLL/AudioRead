/**
 * AudioRead's one Google connection, shared by Drive file sync and the Drive
 * library ("The Vault"): one refresh token in the keychain, refreshed with the
 * client that issued it.
 *
 * The built-in client's consent screen is unverified and has a lifetime user
 * cap, so its restricted scope (drive.readonly) is offered only to Vault members
 * (the allowlist compiled into the build). Members sign in twice: an
 * identity-only step whose verified email must be allowlisted, then the Vault
 * scopes, after which the signed-in email, the granted scopes and the Vault
 * folder are checked before anything is persisted (a failure revokes the
 * grant). Everyone else gets zero-setup sync with drive.file alone (no cap, no
 * unverified-app screen) or is sent to set up their own client. The client id is
 * public, so a hand-built auth URL cannot be stopped; the gate covers every flow
 * the app runs.
 */
import { register, unregister } from '@tauri-apps/plugin-deep-link';
import { fetch as tauriFetch } from '@tauri-apps/plugin-http';
import { type as osType, type OsType } from '@tauri-apps/plugin-os';
import {
  canonicalizeEmail,
  getBuiltInAllowlist,
  isEmailAllowlisted,
  type VaultAllowlist,
} from '@/services/driveLibrary/allowlist';
import { DriveApi, loggableError } from '@/services/driveLibrary/driveApi';
import {
  checkVaultAccess,
  getDefaultVaultFolderId,
  type VaultLibraryRoot,
} from '@/services/driveLibrary/vault';
import { isTauriAppPlatform } from '@/services/environment';
import {
  KeychainTokenPersistence,
  type TokenPersistence,
} from '@/services/sync/providers/oauth/keychainTokenStore';
import { runAndroidOAuth } from '@/services/sync/providers/oauth/oauthAndroid';
import { runDesktopDeepLinkOAuth } from '@/services/sync/providers/oauth/oauthDesktop';
import type { OAuthClientConfig } from '@/services/sync/providers/oauth/oauthFlow';
import { runIosOAuth } from '@/services/sync/providers/oauth/oauthIos';
import { runLoopbackOAuth } from '@/services/sync/providers/oauth/oauthLoopback';
import type { PersistedOAuth } from '@/services/sync/providers/oauth/persistedOAuth';
import {
  postForm,
  type FetchFn,
  type TokenSet,
} from '@/services/sync/providers/oauth/tokenEndpoint';
import type { GoogleDriveSettings } from '@/types/settings';
import { getSecureItem } from '@/utils/bridge';
import { deriveReverseDnsRedirectScheme } from './auth/reverseDnsRedirect';
import { aboutUrl } from './driveRest';
import { createDriveTokenPersistence, DRIVE_TOKEN_KEY } from './driveTokenStore';
import { createGoogleDriveAuth, resolveGoogleAccountLabel } from './googleDriveAuth';
import { buildGoogleOAuthConfig } from './googleOAuthConfig';

/** Drive files this app created or the user opened with it (non-sensitive). */
export const DRIVE_FILE = 'https://www.googleapis.com/auth/drive.file';
/** Read access to all of the user's Drive (restricted). */
export const DRIVE_READONLY = 'https://www.googleapis.com/auth/drive.readonly';
export const OPENID = 'openid';
export const EMAIL = 'email';
const USERINFO_EMAIL = 'https://www.googleapis.com/auth/userinfo.email';
/** Member sign-in step 1: identity only. */
export const IDENTITY_SCOPES = `${OPENID} ${EMAIL}`;
export const VAULT_SCOPES = `${DRIVE_READONLY} ${DRIVE_FILE} ${OPENID} ${EMAIL}`;
export const SYNC_ONLY_SCOPES = DRIVE_FILE;

export const GOOGLE_REVOKE_ENDPOINT = 'https://oauth2.googleapis.com/revoke';
/** Keychain slot of a custom client's secret; the custom client id lives in settings. */
export const GOOGLE_CUSTOM_CLIENT_SECRET_KEY = 'gdrive_custom_client_secret';
const GOOGLE_ISSUERS = new Set(['accounts.google.com', 'https://accounts.google.com']);
const OFFLINE_CONSENT = { access_type: 'offline', prompt: 'consent' };

/** Granted scopes as a set; `userinfo.email` reads as `email`. */
export const parseGrantedScopes = (scope: string | undefined): Set<string> =>
  new Set(
    (scope ?? '')
      .split(/\s+/)
      .filter(Boolean)
      .map((s) => (s === USERINFO_EMAIL ? EMAIL : s)),
  );

/**
 * The AudioRead Google OAuth client id (iOS application type, no secret), baked
 * in at build time via `NEXT_PUBLIC_GOOGLE_CLIENT_ID`. The redirect scheme is
 * derived from this id and must match the `com.googleusercontent.apps.<id>`
 * schemes registered in `tauri.conf.json`. AudioRead never falls back to
 * Readest's Google project.
 */
export const getGoogleClientId = (): string | undefined =>
  process.env['NEXT_PUBLIC_GOOGLE_CLIENT_ID'] || undefined;

const normalizeClientId = (id: string): string =>
  id
    .trim()
    .toLowerCase()
    .replace(/\.apps\.googleusercontent\.com$/, '');

/** True when `id` names AudioRead's own client, which is not a "custom" client. */
export const isBuiltInGoogleClientId = (id: string): boolean => {
  const builtIn = getGoogleClientId();
  return !!builtIn && normalizeClientId(id) === normalizeClientId(builtIn);
};

export interface GoogleOAuthClient {
  source: 'built-in' | 'custom';
  clientId: string;
  /** Present for a Desktop-type custom client (loopback flow). */
  clientSecret?: string;
}

/** Native `fetch` bypasses the WebView CSP for the Google hosts. */
const resolveFetch = (): FetchFn =>
  (isTauriAppPlatform() ? tauriFetch : globalThis.fetch) as unknown as FetchFn;

let googleAuth: PersistedOAuth | null = null;

/**
 * The one Google token source, used by Drive sync and the Drive library. A token
 * stored without a client id was issued by the built-in client.
 */
export const getGoogleAuth = (): PersistedOAuth => {
  googleAuth ??= createGoogleDriveAuth({
    clientId: getGoogleClientId() ?? '',
    fetchFn: resolveFetch(),
    persistence: new KeychainTokenPersistence(DRIVE_TOKEN_KEY, 'Google Drive'),
    onGrantStateChange: (state) => {
      void (async () => {
        const needsReconnect = state === 'dead';
        const current = (await loadSettingsStore()).getState().settings.googleDrive?.needsReconnect;
        if (!!current === needsReconnect) return;
        await saveGoogleDriveSettings({ needsReconnect: needsReconnect || undefined });
      })().catch((e) =>
        console.warn('[gdrive] could not save the reconnect state', loggableError(e)),
      );
    },
  });
  return googleAuth;
};

const resetGoogleAuth = async (): Promise<void> => {
  googleAuth?.supersede();
  googleAuth = null;
  // Imported lazily: the provider registry imports the sync provider, which imports this module.
  const { resetFileSyncProviderCache } = await import('@/services/sync/file/providerRegistry');
  resetFileSyncProviderCache();
};

export interface GoogleConnectRequest {
  intent: 'library' | 'sync';
  /** The Gmail address the user typed; the built-in client's gate reads it. */
  email?: string;
}

export type GoogleConnectResult =
  | {
      status: 'connected';
      accountLabel: string | null;
      scopes: string[];
      libraryRoot?: VaultLibraryRoot;
    }
  | { status: 'own-client' }
  | { status: 'needs-drive-access'; syncKept: boolean }
  | { status: 'custom-client-unsupported' };

type OAuthRunner = (config: OAuthClientConfig, fetchFn: FetchFn) => Promise<TokenSet>;

export interface GoogleConnectDeps {
  client: GoogleOAuthClient;
  platform: OsType;
  /** The platform's deep-link runner: desktop browser, Android Custom Tab or iOS session. */
  runOAuth: OAuthRunner;
  /** The desktop loopback runner, for a custom client with a secret. */
  runLoopbackOAuth: (
    config: OAuthClientConfig,
    clientSecret: string,
    fetchFn: FetchFn,
  ) => Promise<TokenSet>;
  registerScheme: (scheme: string) => Promise<unknown>;
  unregisterScheme: (scheme: string) => Promise<unknown>;
  fetchFn: FetchFn;
  persistence: TokenPersistence;
  /** The account of the stored connection (settings' accountLabel). */
  storedAccountLabel: string | undefined;
  allowlist: VaultAllowlist | null;
  vaultFolderId: string | undefined;
  now: () => number;
}

const googleConfig = (
  clientId: string,
  scope: string,
  authParams: Record<string, string>,
): OAuthClientConfig => ({ ...buildGoogleOAuthConfig(clientId, scope), authParams });

const decodeJwtPayload = (jwt: string): Record<string, unknown> | null => {
  const payload = jwt.split('.')[1];
  if (!payload) return null;
  try {
    const binary = atob(payload.replace(/-/g, '+').replace(/_/g, '/'));
    const claims: unknown = JSON.parse(
      new TextDecoder().decode(Uint8Array.from(binary, (c) => c.charCodeAt(0))),
    );
    return claims !== null && typeof claims === 'object'
      ? (claims as Record<string, unknown>)
      : null;
  } catch {
    return null;
  }
};

/**
 * The verified email in a Google ID token issued to `clientId`, or null. The
 * token comes straight from Google's token endpoint over TLS, in exchange for
 * our code and PKCE verifier, so its claims are checked without verifying the
 * signature (OpenID Connect Core 3.1.3.7).
 */
export const readVerifiedIdTokenEmail = (
  idToken: string | undefined,
  clientId: string,
  nowMs: number,
): string | null => {
  const claims = idToken ? decodeJwtPayload(idToken) : null;
  if (!claims) return null;
  const { aud, iss, exp, email, email_verified } = claims;
  if (
    aud !== clientId ||
    typeof iss !== 'string' ||
    !GOOGLE_ISSUERS.has(iss) ||
    typeof exp !== 'number' ||
    exp * 1000 <= nowMs ||
    email_verified !== true ||
    typeof email !== 'string' ||
    !email
  ) {
    return null;
  }
  return email;
};

/** Drive about.get's account email (never the display name). */
const readDriveEmail = async (accessToken: string, fetchFn: FetchFn): Promise<string | null> => {
  const res = await fetchFn(aboutUrl(), { headers: { Authorization: `Bearer ${accessToken}` } });
  if (!res.ok) return null;
  const body = (await res.json()) as { user?: { emailAddress?: string } };
  return body.user?.emailAddress || null;
};

/** The signed-in email for the gate: the ID token's, or about.get's only when there is none. */
const signedInEmail = async (tokens: TokenSet, deps: GoogleConnectDeps) =>
  tokens.idToken !== undefined
    ? readVerifiedIdTokenEmail(tokens.idToken, deps.client.clientId, deps.now())
    : readDriveEmail(tokens.accessToken, deps.fetchFn);

/** A label for display only (best effort): the verified email, else about.get. */
const accountLabelOf = async (tokens: TokenSet, deps: GoogleConnectDeps) =>
  readVerifiedIdTokenEmail(tokens.idToken, deps.client.clientId, deps.now()) ??
  (await resolveGoogleAccountLabel(tokens.accessToken, deps.fetchFn).catch(() => null));

/** Best-effort revoke of a grant (via postForm, so no Origin header). Never throws. */
const revokeGrant = async (tokens: TokenSet | null, fetchFn: FetchFn): Promise<void> => {
  const token = tokens?.refreshToken || tokens?.accessToken;
  if (!token) return;
  try {
    await postForm(GOOGLE_REVOKE_ENDPOINT, new URLSearchParams({ token }), fetchFn);
  } catch {
    // Best effort: the grant then stays listed in the user's Google account.
  }
};

/** Two addresses name the same account; an unknown side counts as the same. */
const sameAccount = (a: string | null | undefined, b: string | null | undefined): boolean =>
  !a || !b || canonicalizeEmail(a) === canonicalizeEmail(b);

/**
 * Google revokes per account and client, so revoking a grant of `email` with
 * this client also ends the stored token when it is of the same client
 * (`sameClient`) and account.
 */
const sharesStoredGrant = (sameClient: boolean, email: string | null, deps: GoogleConnectDeps) =>
  sameClient && sameAccount(email, deps.storedAccountLabel);

const persist = (tokens: TokenSet, deps: GoogleConnectDeps) =>
  deps.persistence.save({
    ...tokens,
    clientId: deps.client.clientId,
    clientSecret: deps.client.clientSecret,
  });

const driveApiFor = (tokens: TokenSet, fetchFn: FetchFn) =>
  new DriveApi({ fetchFn, getAccessToken: async () => tokens.accessToken });

/**
 * Member sign-in step 1: identity only (`openid email` is non-sensitive: no
 * unverified-app screen, no cap, no offline access). Returns the verified email
 * when it is allowlisted, else null (revoking the identity grant), before any
 * restricted consent. Kept apart so it can be dropped later.
 */
const verifyMemberIdentity = async (
  typedEmail: string,
  sameClient: boolean,
  deps: GoogleConnectDeps,
): Promise<string | null> => {
  const { clientId } = deps.client;
  const tokens = await deps.runOAuth(
    googleConfig(clientId, IDENTITY_SCOPES, { login_hint: typedEmail, prompt: 'select_account' }),
    deps.fetchFn,
  );
  const email = readVerifiedIdTokenEmail(tokens.idToken, clientId, deps.now());
  if (email && (await isEmailAllowlisted(email, deps.allowlist))) return email;
  // Signed in with the stored account, the revoke would end that connection too;
  // an identity-only grant left behind is harmless.
  if (!sharesStoredGrant(sameClient, email, deps)) await revokeGrant(tokens, deps.fetchFn);
  return null;
};

/**
 * Member sign-in step 2: the Vault scopes, then the post-checks; persists only
 * on success. A revoke here also ends a stored token of this client and the
 * signed-in account (`sharesStoredGrant`).
 */
const connectMember = async (
  email: string,
  sameClient: boolean,
  deps: GoogleConnectDeps,
): Promise<GoogleConnectResult> => {
  const tokens = await deps.runOAuth(
    googleConfig(deps.client.clientId, VAULT_SCOPES, {
      ...OFFLINE_CONSENT,
      include_granted_scopes: 'true',
      login_hint: email,
    }),
    deps.fetchFn,
  );
  let signedIn: string | null = null;
  const sameGrant = () => sharesStoredGrant(sameClient, signedIn, deps);
  // A gate outcome: a stored token of the same grant died with it, so it goes too.
  const revoked = async (result: GoogleConnectResult) => {
    await revokeGrant(tokens, deps.fetchFn);
    if (sameGrant()) await deps.persistence.clear();
    return result;
  };
  try {
    signedIn = await signedInEmail(tokens, deps);
    if (!signedIn || !(await isEmailAllowlisted(signedIn, deps.allowlist))) {
      return revoked({ status: 'own-client' });
    }
    const scopes = parseGrantedScopes(tokens.scope);
    if (!scopes.has(DRIVE_READONLY)) {
      // A member who unticked Drive access: keep a sync-only connection when drive.file was granted.
      if (!scopes.has(DRIVE_FILE))
        return revoked({ status: 'needs-drive-access', syncKept: false });
      await persist(tokens, deps);
      return { status: 'needs-drive-access', syncKept: true };
    }
    const vault = await checkVaultAccess(driveApiFor(tokens, deps.fetchFn), deps.vaultFolderId);
    if (!vault.ok) return revoked({ status: 'own-client' });
    await persist(tokens, deps);
    return {
      status: 'connected',
      accountLabel: signedIn,
      scopes: [...scopes],
      libraryRoot: vault.libraryRoot,
    };
  } catch (e) {
    // Network, server or parse errors are no gate decision: never leave an
    // unpersisted grant behind, unless revoking would end a stored, working one.
    if (!sameGrant()) await revokeGrant(tokens, deps.fetchFn);
    throw e;
  }
};

/** Zero-setup sync: drive.file alone, with the typed address as a hint. */
const connectSyncOnly = async (
  email: string,
  deps: GoogleConnectDeps,
): Promise<GoogleConnectResult> => {
  const tokens = await deps.runOAuth(
    googleConfig(deps.client.clientId, SYNC_ONLY_SCOPES, {
      ...OFFLINE_CONSENT,
      ...(email ? { login_hint: email } : {}),
    }),
    deps.fetchFn,
  );
  await persist(tokens, deps);
  return {
    status: 'connected',
    accountLabel: await accountLabelOf(tokens, deps),
    scopes: [...parseGrantedScopes(tokens.scope)],
  };
};

/** An iOS-type custom client on Windows/Linux: its scheme is registered for this flow only. */
const runWithRegisteredScheme = async (config: OAuthClientConfig, deps: GoogleConnectDeps) => {
  await deps.registerScheme(config.redirectScheme);
  try {
    return await deps.runOAuth(config, deps.fetchFn);
  } finally {
    // The built-in client's scheme is registered at startup and must stay.
    const builtIn = getGoogleClientId();
    if (!builtIn || config.redirectScheme !== deriveReverseDnsRedirectScheme(builtIn)) {
      await deps.unregisterScheme(config.redirectScheme).catch(() => {});
    }
  }
};

/** The user's own client: no gate; the Vault check only pre-fills the library folder. */
const connectCustomClient = async (deps: GoogleConnectDeps): Promise<GoogleConnectResult> => {
  const { client, platform } = deps;
  const desktop = platform === 'windows' || platform === 'linux' || platform === 'macos';
  // Android compiles its redirect scheme into the manifest; macOS registers schemes
  // only from the app bundle; iOS is not a target.
  if (!desktop || (!client.clientSecret && platform === 'macos')) {
    return { status: 'custom-client-unsupported' };
  }
  const config = googleConfig(client.clientId, VAULT_SCOPES, OFFLINE_CONSENT);
  const tokens = client.clientSecret
    ? await deps.runLoopbackOAuth(config, client.clientSecret, deps.fetchFn)
    : await runWithRegisteredScheme(config, deps);
  await persist(tokens, deps);
  const vault = await checkVaultAccess(driveApiFor(tokens, deps.fetchFn), deps.vaultFolderId).catch(
    () => null,
  );
  return {
    status: 'connected',
    accountLabel: await accountLabelOf(tokens, deps),
    scopes: [...parseGrantedScopes(tokens.scope)],
    ...(vault?.ok ? { libraryRoot: vault.libraryRoot } : {}),
  };
};

/**
 * Connect Google with the given client. Gate outcomes are results, never
 * errors; network and OAuth failures throw.
 */
export const connectGoogle = async (
  request: GoogleConnectRequest,
  deps: GoogleConnectDeps,
): Promise<GoogleConnectResult> => {
  if (deps.client.source === 'custom') return connectCustomClient(deps);
  const email = request.email?.trim() ?? '';
  if (email && (await isEmailAllowlisted(email, deps.allowlist))) {
    // A token stored without a client id was issued by the built-in client.
    const stored = await deps.persistence.load();
    const sameClient = !!stored && (!stored.clientId || stored.clientId === deps.client.clientId);
    const verified = await verifyMemberIdentity(email, sameClient, deps);
    return verified ? connectMember(verified, sameClient, deps) : { status: 'own-client' };
  }
  // Not a member: sync works with drive.file alone; the library needs their own client.
  return request.intent === 'sync' ? connectSyncOnly(email, deps) : { status: 'own-client' };
};

const loadSettingsStore = async () => (await import('@/store/settingsStore')).useSettingsStore;

/** Write device-local Google Drive settings through the app's settings store. */
export const saveGoogleDriveSettings = async (
  patch: Partial<GoogleDriveSettings>,
): Promise<void> => {
  const [useSettingsStore, { default: envConfig }] = await Promise.all([
    loadSettingsStore(),
    import('@/services/environment'),
  ]);
  const { settings, setSettings, saveSettings } = useSettingsStore.getState();
  const next = { ...settings, googleDrive: { ...settings.googleDrive, ...patch } };
  setSettings(next);
  await saveSettings(envConfig, next);
};

/** The client this device uses: the user's own (id in settings, secret in the keychain), else the built-in one. */
const resolveGoogleClient = async (
  settings: GoogleDriveSettings | undefined,
): Promise<GoogleOAuthClient> => {
  const customClientId = settings?.customClientId?.trim();
  // A saved custom id that is the built-in one gets the built-in client, gate included.
  if (customClientId && !isBuiltInGoogleClientId(customClientId)) {
    const secret = await getSecureItem({ key: GOOGLE_CUSTOM_CLIENT_SECRET_KEY }).catch(() => null);
    return {
      source: 'custom',
      clientId: customClientId,
      ...(secret?.value ? { clientSecret: secret.value } : {}),
    };
  }
  const clientId = getGoogleClientId();
  if (!clientId) throw new Error('Google Drive is not configured in this build');
  return { source: 'built-in', clientId };
};

const platformRunner = (platform: OsType): OAuthRunner => {
  if (platform === 'android') return runAndroidOAuth;
  if (platform === 'ios') return runIosOAuth;
  return runDesktopDeepLinkOAuth;
};

/**
 * Connect with this device's client (native only) and record the account and
 * library folder in settings.
 */
export const runGoogleConnect = async (
  request: GoogleConnectRequest,
): Promise<GoogleConnectResult> => {
  const useSettingsStore = await loadSettingsStore();
  const persistence = await createDriveTokenPersistence();
  if (!persistence) {
    throw new Error('Google Drive requires an AudioRead app build with secure storage');
  }
  const before = await persistence.load();
  const settingsBefore = useSettingsStore.getState().settings.googleDrive;
  // First, so a refresh in flight cannot write the old token over what this
  // connect persists or clears.
  await resetGoogleAuth();
  const platform = osType();
  const client = await resolveGoogleClient(settingsBefore);
  const result = await connectGoogle(request, {
    client,
    platform,
    runOAuth: platformRunner(platform),
    runLoopbackOAuth,
    registerScheme: register,
    unregisterScheme: unregister,
    fetchFn: resolveFetch(),
    persistence,
    storedAccountLabel: settingsBefore?.accountLabel,
    allowlist: getBuiltInAllowlist(),
    vaultFolderId: getDefaultVaultFolderId(),
    now: Date.now,
  });
  const connected = result.status === 'connected';
  if (connected || (result.status === 'needs-drive-access' && result.syncKept)) {
    await resetGoogleAuth();
    const accountLabel = connected
      ? result.accountLabel
      : await getGoogleAuth()
          .accountLabel()
          .catch(() => null);
    // A folder the user chose survives a reconnect that found no Vault, on the
    // same account and client source (a token without a client id is the built-in one's).
    const beforeSource =
      before?.clientId && !isBuiltInGoogleClientId(before.clientId) ? 'custom' : 'built-in';
    const current =
      sameAccount(accountLabel, settingsBefore?.accountLabel) &&
      (!before || beforeSource === client.source)
        ? useSettingsStore.getState().settings.googleDrive?.library
        : undefined;
    await saveGoogleDriveSettings({
      accountLabel: accountLabel ?? undefined,
      library: connected ? (result.libraryRoot ?? current) : undefined,
      needsReconnect: undefined,
      // Only a grant with drive.readonly can scan and re-check membership; a
      // sync-only connect must not bring a hidden shelf back.
      ...(connected && result.scopes.includes(DRIVE_READONLY) ? { libraryHidden: undefined } : {}),
    });
  } else if (before && !(await persistence.load())) {
    // A gate outcome revoked the grant, and the stored connection with it.
    await resetGoogleAuth();
    await saveGoogleDriveSettings({ accountLabel: undefined, library: undefined });
    // Lazy: library.ts imports this module, so a static import would be a cycle.
    // The gate's outcome stands even when hiding fails (for example a TTS stop throws).
    try {
      const { hideDriveLibrary } = await import('@/services/driveLibrary/library');
      await hideDriveLibrary('disconnected');
    } catch (e) {
      console.warn('[gdrive] could not hide the Drive library', loggableError(e));
    }
  }
  return result;
};

/** Revoke (best effort) and forget the Google connection on this device. */
export const disconnectGoogle = async (): Promise<void> => {
  // Before the clear, so a refresh in flight cannot write the token back; again
  // after it, for a token source created while the token was still stored.
  await resetGoogleAuth();
  const persistence = await createDriveTokenPersistence();
  if (persistence) {
    await revokeGrant(await persistence.load(), resolveFetch());
    await persistence.clear();
  }
  await resetGoogleAuth();
  await saveGoogleDriveSettings({
    accountLabel: undefined,
    library: undefined,
    needsReconnect: undefined,
  });
};

export interface GoogleConnectionState {
  connected: boolean;
  clientSource: 'built-in' | 'custom';
  /** drive.file granted: Drive file sync can run. */
  driveFile: boolean;
  /** drive.readonly granted: the Drive library can scan. */
  driveReadonly: boolean;
  accountLabel?: string;
  /** Google refused the stored grant; the user has to reconnect. */
  needsReconnect: boolean;
}

export const getGoogleConnectionState = async (): Promise<GoogleConnectionState> => {
  const settings = (await loadSettingsStore()).getState().settings.googleDrive;
  const persistence = await createDriveTokenPersistence();
  const stored = persistence ? await persistence.load() : null;
  // Entries stored before scopes were recorded hold a built-in drive.file sync token.
  const scopes = stored ? parseGrantedScopes(stored.scope ?? DRIVE_FILE) : new Set<string>();
  const custom = stored
    ? !!stored.clientId && stored.clientId !== getGoogleClientId()
    : !!settings?.customClientId;
  return {
    connected: !!stored,
    clientSource: custom ? 'custom' : 'built-in',
    driveFile: scopes.has(DRIVE_FILE),
    driveReadonly: scopes.has(DRIVE_READONLY),
    accountLabel: settings?.accountLabel,
    needsReconnect: !!stored && !!settings?.needsReconnect,
  };
};

/**
 * False when the built-in client holds drive.readonly for an account that is not
 * on this build's allowlist (a removed member); true otherwise, and when it
 * cannot know (no allowlist in this build, or no stored account).
 */
export const isVaultMembershipCurrent = async (): Promise<boolean> => {
  const state = await getGoogleConnectionState();
  if (!state.connected || state.clientSource === 'custom' || !state.driveReadonly) return true;
  const allowlist = getBuiltInAllowlist();
  if (!allowlist?.hashes.length || !state.accountLabel) return true;
  return isEmailAllowlisted(state.accountLabel, allowlist);
};
