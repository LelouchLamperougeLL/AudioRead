// @vitest-environment node
import { afterEach, beforeAll, beforeEach, describe, expect, test, vi } from 'vitest';

const h = vi.hoisted(() => ({
  settings: { googleDrive: { enabled: true } } as { googleDrive: Record<string, unknown> },
  saveSettings: vi.fn(async () => {}),
  tauriFetch: vi.fn(),
  getSecureItem: vi.fn(),
  setSecureItem: vi.fn(),
  clearSecureItem: vi.fn(),
  resetFileSyncProviderCache: vi.fn(),
  hideDriveLibrary: vi.fn(async (_reason: string) => {}),
}));

vi.mock('@tauri-apps/plugin-http', () => ({ fetch: h.tauriFetch }));
vi.mock('@tauri-apps/plugin-os', () => ({ type: vi.fn(() => 'windows') }));
vi.mock('@tauri-apps/plugin-deep-link', () => ({
  register: vi.fn(),
  unregister: vi.fn(),
  onOpenUrl: vi.fn(),
}));
vi.mock('@/utils/bridge', () => ({
  getSecureItem: h.getSecureItem,
  setSecureItem: h.setSecureItem,
  clearSecureItem: h.clearSecureItem,
  isSyncKeychainAvailable: vi.fn(async () => ({ available: true })),
}));
vi.mock('@/services/environment', () => ({
  default: {},
  isTauriAppPlatform: () => true,
  isWebAppPlatform: () => false,
}));
vi.mock('@/store/settingsStore', () => ({
  useSettingsStore: {
    getState: () => ({
      settings: h.settings,
      setSettings: (next: typeof h.settings) => {
        h.settings = next;
      },
      saveSettings: h.saveSettings,
    }),
  },
}));
vi.mock('@/services/sync/file/providerRegistry', () => ({
  resetFileSyncProviderCache: h.resetFileSyncProviderCache,
}));
vi.mock('@/services/driveLibrary/library', () => ({ hideDriveLibrary: h.hideDriveLibrary }));
const desktop = vi.hoisted(() => ({ runOAuth: vi.fn(), runLoopback: vi.fn() }));
vi.mock('@/services/sync/providers/oauth/oauthDesktop', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/sync/providers/oauth/oauthDesktop')>()),
  runDesktopDeepLinkOAuth: desktop.runOAuth,
}));
vi.mock('@/services/sync/providers/oauth/oauthLoopback', () => ({
  runLoopbackOAuth: desktop.runLoopback,
}));

import { register, unregister } from '@tauri-apps/plugin-deep-link';
import { hashEmail, type VaultAllowlist } from '@/services/driveLibrary/allowlist';
import type { DriveFile } from '@/services/driveLibrary/types';
import {
  connectGoogle,
  disconnectGoogle,
  getGoogleAuth,
  getGoogleConnectionState,
  isBuiltInGoogleClientId,
  isVaultMembershipCurrent,
  parseGrantedScopes,
  readVerifiedIdTokenEmail,
  runGoogleConnect,
  type GoogleConnectDeps,
} from '@/services/sync/providers/gdrive/googleConnection';
import type { OAuthClientConfig } from '@/services/sync/providers/oauth/oauthFlow';
import type { FetchFn, TokenSet } from '@/services/sync/providers/oauth/tokenEndpoint';

const CLIENT_ID = 'builtin.apps.googleusercontent.com';
const CUSTOM_ID = 'custom.apps.googleusercontent.com';
const NOW = 1_800_000_000_000;
const MEMBER = 'member@gmail.com';
const STRANGER = 'stranger@gmail.com';
const VAULT_ID = 'VAULT-ID';
const FOLDER = 'application/vnd.google-apps.folder';
const REVOKE_URL = 'https://oauth2.googleapis.com/revoke';
const READONLY = 'https://www.googleapis.com/auth/drive.readonly';
const FILE = 'https://www.googleapis.com/auth/drive.file';
const USERINFO = 'https://www.googleapis.com/auth/userinfo.email';
const GRANTED_ALL = `${READONLY} ${FILE} openid ${USERINFO}`;

let allowlist: VaultAllowlist;
beforeAll(async () => {
  allowlist = { v: 1, salt: 'a1b2', iterations: 1, hashes: [await hashEmail(MEMBER, 'a1b2', 1)] };
});

const b64url = (value: unknown) => Buffer.from(JSON.stringify(value)).toString('base64url');
const idToken = (email: string, claims: Record<string, unknown> = {}, aud = CLIENT_ID) =>
  `${b64url({ alg: 'RS256' })}.${b64url({
    iss: 'https://accounts.google.com',
    aud,
    exp: NOW / 1000 + 3600,
    email,
    email_verified: true,
    ...claims,
  })}.signature`;

const step1 = (email: string, claims: Record<string, unknown> = {}): TokenSet => ({
  accessToken: 'AT1',
  expiresAt: NOW + 3_000_000,
  scope: `openid ${USERINFO}`,
  idToken: idToken(email, claims),
});
const step2 = (email: string, scope = GRANTED_ALL, claims: Record<string, unknown> = {}) =>
  ({
    accessToken: 'AT2',
    refreshToken: 'RT2',
    expiresAt: NOW + 3_000_000,
    scope,
    idToken: idToken(email, claims),
  }) satisfies TokenSet;

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });

/** Fake Drive + revoke endpoint. */
const makeFetch = (
  opts: {
    vaultStatus?: number;
    aboutEmail?: string;
    children?: DriveFile[];
    /** The folder listing fails with this status and body. */
    listFailure?: { status: number; body: unknown };
  } = {},
) =>
  vi.fn(async (url: string, _init?: RequestInit) => {
    if (url === REVOKE_URL) return new Response('', { status: 200 });
    const { pathname } = new URL(url);
    if (pathname === `/drive/v3/files/${VAULT_ID}`) {
      return opts.vaultStatus
        ? json({}, opts.vaultStatus)
        : json({ id: VAULT_ID, name: 'The Vault', mimeType: FOLDER });
    }
    if (pathname === '/drive/v3/files') {
      if (opts.listFailure) return json(opts.listFailure.body, opts.listFailure.status);
      return json({ files: opts.children ?? [{ id: 'AB', name: 'Audiobooks', mimeType: FOLDER }] });
    }
    if (pathname === '/drive/v3/about') return json({ user: { emailAddress: opts.aboutEmail } });
    return json({}, 404);
  });

type Runner = (config: OAuthClientConfig, fetchFn: FetchFn) => Promise<TokenSet>;
type LoopbackRunner = (
  config: OAuthClientConfig,
  secret: string,
  fetchFn: FetchFn,
) => Promise<TokenSet>;

const makeDeps = (over: Partial<GoogleConnectDeps> = {}) => {
  const base = {
    client: { source: 'built-in' as const, clientId: CLIENT_ID },
    platform: 'windows' as const,
    runOAuth: vi.fn<Runner>(),
    runLoopbackOAuth: vi.fn<LoopbackRunner>(),
    registerScheme: vi.fn(async (_scheme: string) => {}),
    unregisterScheme: vi.fn(async (_scheme: string) => {}),
    fetchFn: makeFetch(),
    persistence: {
      load: vi.fn(async () => null),
      save: vi.fn(async (_tokens: TokenSet) => {}),
      clear: vi.fn(async () => {}),
    },
    allowlist,
    vaultFolderId: VAULT_ID as string | undefined,
    now: () => NOW,
  };
  // Overrides are mocks too (or plain values the tests do not inspect).
  return { ...base, ...over } as typeof base & GoogleConnectDeps;
};

const runnerConfig = (runner: { mock: { calls: unknown[][] } }, call: number) =>
  runner.mock.calls[call]![0] as OAuthClientConfig;

const revokedTokens = (fetchFn: { mock: { calls: unknown[][] } }) =>
  fetchFn.mock.calls
    .filter(([url]) => url === REVOKE_URL)
    .map(([, init]) => new URLSearchParams((init as RequestInit).body as string).get('token'));

describe('parseGrantedScopes', () => {
  test('splits on whitespace and treats userinfo.email as email', () => {
    expect([...parseGrantedScopes(` ${FILE}  openid\n${USERINFO} `)]).toEqual([
      FILE,
      'openid',
      'email',
    ]);
    expect(parseGrantedScopes(undefined).size).toBe(0);
  });
});

describe('readVerifiedIdTokenEmail', () => {
  test('returns the email of a valid token (both Google issuer spellings)', () => {
    expect(readVerifiedIdTokenEmail(idToken(MEMBER), CLIENT_ID, NOW)).toBe(MEMBER);
    const bare = idToken(MEMBER, { iss: 'accounts.google.com' });
    expect(readVerifiedIdTokenEmail(bare, CLIENT_ID, NOW)).toBe(MEMBER);
  });

  test.each([
    ['a wrong aud', idToken(MEMBER, {}, 'other.apps.googleusercontent.com')],
    ['an array aud', idToken(MEMBER, { aud: [CLIENT_ID] })],
    ['a wrong iss', idToken(MEMBER, { iss: 'https://evil.example' })],
    ['an expired exp', idToken(MEMBER, { exp: NOW / 1000 })],
    ['no exp', idToken(MEMBER, { exp: undefined })],
    ['email_verified false', idToken(MEMBER, { email_verified: false })],
    ['email_verified "true" (a string)', idToken(MEMBER, { email_verified: 'true' })],
    ['no email', idToken('', {})],
    ['a malformed token', 'not-a-jwt'],
    ['a payload that is not JSON', 'aGVhZA.bm90IGpzb24.sig'],
  ])('%s → no verified email', (_label, token) => {
    expect(readVerifiedIdTokenEmail(token, CLIENT_ID, NOW)).toBeNull();
  });
});

describe('connectGoogle: built-in client', () => {
  test('member: identity step, then the Vault step; only the step-2 token is persisted', async () => {
    const runOAuth = vi
      .fn<Runner>()
      .mockResolvedValueOnce(step1(MEMBER))
      .mockResolvedValueOnce(step2(MEMBER));
    const deps = makeDeps({ runOAuth });

    const result = await connectGoogle({ intent: 'library', email: ' Mem.ber@gmail.com ' }, deps);

    expect(runOAuth).toHaveBeenCalledTimes(2);
    const first = runnerConfig(runOAuth, 0);
    expect(first.clientId).toBe(CLIENT_ID);
    expect(first.redirectUri).toBe('com.googleusercontent.apps.builtin:/oauthredirect');
    expect(first.scope).toBe('openid email');
    expect(first.authParams).toStrictEqual({
      login_hint: 'Mem.ber@gmail.com',
      prompt: 'select_account',
    });
    const second = runnerConfig(runOAuth, 1);
    expect(second.scope).toBe(`${READONLY} ${FILE} openid email`);
    expect(second.authParams).toStrictEqual({
      access_type: 'offline',
      prompt: 'consent',
      include_granted_scopes: 'true',
      login_hint: MEMBER,
    });
    expect(deps.persistence.save).toHaveBeenCalledTimes(1);
    expect(deps.persistence.save.mock.calls[0]![0]).toMatchObject({
      accessToken: 'AT2',
      refreshToken: 'RT2',
      scope: GRANTED_ALL,
      clientId: CLIENT_ID,
    });
    expect(result).toEqual({
      status: 'connected',
      accountLabel: MEMBER,
      scopes: [READONLY, FILE, 'openid', 'email'],
      libraryRoot: { folderId: 'AB', folderName: 'Audiobooks' },
    });
    expect(revokedTokens(deps.fetchFn)).toEqual([]);
  });

  test('step 1 signs in a non-member: own-client, step 2 never requested, nothing persisted', async () => {
    const runOAuth = vi.fn<Runner>().mockResolvedValueOnce(step1(STRANGER));
    const deps = makeDeps({ runOAuth });
    expect(await connectGoogle({ intent: 'library', email: MEMBER }, deps)).toEqual({
      status: 'own-client',
    });
    expect(runOAuth).toHaveBeenCalledTimes(1);
    expect(deps.persistence.save).not.toHaveBeenCalled();
  });

  test.each([
    ['wrong aud', { aud: 'other.apps.googleusercontent.com' }],
    ['wrong iss', { iss: 'https://evil.example' }],
    ['expired', { exp: NOW / 1000 - 1 }],
    ['unverified', { email_verified: false }],
  ])('step 1 with a %s id_token reads as no verified email → own-client', async (_l, claims) => {
    const runOAuth = vi.fn<Runner>().mockResolvedValueOnce(step1(MEMBER, claims));
    const deps = makeDeps({ runOAuth });
    expect(await connectGoogle({ intent: 'sync', email: MEMBER }, deps)).toEqual({
      status: 'own-client',
    });
    expect(runOAuth).toHaveBeenCalledTimes(1);
    expect(deps.persistence.save).not.toHaveBeenCalled();
  });

  test('a typed non-member with intent library gets own-client without any OAuth', async () => {
    const deps = makeDeps();
    expect(await connectGoogle({ intent: 'library', email: STRANGER }, deps)).toEqual({
      status: 'own-client',
    });
    expect(await connectGoogle({ intent: 'library' }, deps)).toEqual({ status: 'own-client' });
    expect(deps.runOAuth).not.toHaveBeenCalled();
    expect(deps.fetchFn).not.toHaveBeenCalled();
  });

  test('a non-member with intent sync: one drive.file request with login_hint, persisted', async () => {
    const tokens = { accessToken: 'AT', refreshToken: 'RT', expiresAt: NOW + 1, scope: FILE };
    const runOAuth = vi.fn<Runner>().mockResolvedValue(tokens);
    const deps = makeDeps({ runOAuth, fetchFn: makeFetch({ aboutEmail: STRANGER }) });

    const result = await connectGoogle({ intent: 'sync', email: ` ${STRANGER} ` }, deps);

    expect(runOAuth).toHaveBeenCalledTimes(1);
    expect(runnerConfig(runOAuth, 0).scope).toBe(FILE);
    expect(runnerConfig(runOAuth, 0).authParams).toStrictEqual({
      access_type: 'offline',
      prompt: 'consent',
      login_hint: STRANGER,
    });
    expect(deps.persistence.save).toHaveBeenCalledWith({ ...tokens, clientId: CLIENT_ID });
    expect(result).toEqual({ status: 'connected', accountLabel: STRANGER, scopes: [FILE] });
  });

  test('no email with intent sync falls back to the sync-only flow without login_hint', async () => {
    const runOAuth = vi
      .fn<Runner>()
      .mockResolvedValue({ accessToken: 'AT', refreshToken: 'RT', expiresAt: 1, scope: FILE });
    const deps = makeDeps({ runOAuth });
    expect(await connectGoogle({ intent: 'sync' }, deps)).toMatchObject({ status: 'connected' });
    expect(runnerConfig(runOAuth, 0).authParams).toStrictEqual({
      access_type: 'offline',
      prompt: 'consent',
    });
  });

  test('step 2 signs in a non-member account: revoked, own-client, nothing persisted', async () => {
    const runOAuth = vi
      .fn<Runner>()
      .mockResolvedValueOnce(step1(MEMBER))
      .mockResolvedValueOnce(step2(STRANGER));
    const deps = makeDeps({ runOAuth });
    expect(await connectGoogle({ intent: 'library', email: MEMBER }, deps)).toEqual({
      status: 'own-client',
    });
    expect(revokedTokens(deps.fetchFn)).toEqual(['RT2']);
    const revoke = deps.fetchFn.mock.calls.find(([url]) => url === REVOKE_URL)!;
    expect((revoke[1] as RequestInit).headers).toMatchObject({ Origin: '' });
    expect(deps.persistence.save).not.toHaveBeenCalled();
  });

  test('step 2 with an invalid id_token reads as no verified email (no about.get fallback)', async () => {
    const runOAuth = vi
      .fn<Runner>()
      .mockResolvedValueOnce(step1(MEMBER))
      .mockResolvedValueOnce(
        step2(MEMBER, GRANTED_ALL, { aud: 'other.apps.googleusercontent.com' }),
      );
    const deps = makeDeps({ runOAuth, fetchFn: makeFetch({ aboutEmail: MEMBER }) });
    expect(await connectGoogle({ intent: 'library', email: MEMBER }, deps)).toEqual({
      status: 'own-client',
    });
    expect(revokedTokens(deps.fetchFn)).toEqual(['RT2']);
    expect(deps.fetchFn.mock.calls.some(([url]) => String(url).includes('/about'))).toBe(false);
  });

  test('step 2 without an id_token falls back to the Drive about.get email', async () => {
    const noIdToken = { ...step2(MEMBER), idToken: undefined };
    const member = makeDeps({
      runOAuth: vi
        .fn<Runner>()
        .mockResolvedValueOnce(step1(MEMBER))
        .mockResolvedValueOnce(noIdToken),
      fetchFn: makeFetch({ aboutEmail: MEMBER }),
    });
    expect(await connectGoogle({ intent: 'library', email: MEMBER }, member)).toMatchObject({
      status: 'connected',
      accountLabel: MEMBER,
    });
    const stranger = makeDeps({
      runOAuth: vi
        .fn<Runner>()
        .mockResolvedValueOnce(step1(MEMBER))
        .mockResolvedValueOnce(noIdToken),
      fetchFn: makeFetch({ aboutEmail: STRANGER }),
    });
    expect(await connectGoogle({ intent: 'library', email: MEMBER }, stranger)).toEqual({
      status: 'own-client',
    });
    expect(revokedTokens(stranger.fetchFn)).toEqual(['RT2']);
  });

  test('drive.readonly unticked but drive.file granted: needs-drive-access, sync kept', async () => {
    const scope = `${FILE} openid ${USERINFO}`;
    const runOAuth = vi
      .fn<Runner>()
      .mockResolvedValueOnce(step1(MEMBER))
      .mockResolvedValueOnce(step2(MEMBER, scope));
    const deps = makeDeps({ runOAuth });
    expect(await connectGoogle({ intent: 'library', email: MEMBER }, deps)).toEqual({
      status: 'needs-drive-access',
      syncKept: true,
    });
    expect(deps.persistence.save).toHaveBeenCalledWith(
      expect.objectContaining({ refreshToken: 'RT2', scope }),
    );
    expect(revokedTokens(deps.fetchFn)).toEqual([]);
  });

  test('neither Drive scope granted: needs-drive-access, revoked, nothing persisted', async () => {
    const scope = `openid ${USERINFO}`;
    const runOAuth = vi
      .fn<Runner>()
      .mockResolvedValueOnce(step1(MEMBER))
      .mockResolvedValueOnce(step2(MEMBER, scope));
    const deps = makeDeps({ runOAuth });
    expect(await connectGoogle({ intent: 'library', email: MEMBER }, deps)).toEqual({
      status: 'needs-drive-access',
      syncKept: false,
    });
    expect(revokedTokens(deps.fetchFn)).toEqual(['RT2']);
    expect(deps.persistence.save).not.toHaveBeenCalled();
  });

  test.each([
    ['unreachable (404)', { fetchFn: makeFetch({ vaultStatus: 404 }) }],
    ['unreachable (403)', { fetchFn: makeFetch({ vaultStatus: 403 }) }],
    ['without an Audiobooks folder', { fetchFn: makeFetch({ children: [] }) }],
    ['not configured', { vaultFolderId: undefined }],
  ])('Vault %s: revoked, own-client, nothing persisted', async (_l, over) => {
    const runOAuth = vi
      .fn<Runner>()
      .mockResolvedValueOnce(step1(MEMBER))
      .mockResolvedValueOnce(step2(MEMBER));
    const deps = makeDeps({ runOAuth, ...over });
    expect(await connectGoogle({ intent: 'library', email: MEMBER }, deps)).toEqual({
      status: 'own-client',
    });
    expect(revokedTokens(deps.fetchFn)).toEqual(['RT2']);
    expect(deps.persistence.save).not.toHaveBeenCalled();
  });

  test('a keychain failure after the checks revokes the new grant and rethrows', async () => {
    const runOAuth = vi
      .fn<Runner>()
      .mockResolvedValueOnce(step1(MEMBER))
      .mockResolvedValueOnce(step2(MEMBER));
    const deps = makeDeps({ runOAuth });
    deps.persistence.save.mockRejectedValueOnce(new Error('keychain denied'));
    await expect(connectGoogle({ intent: 'library', email: MEMBER }, deps)).rejects.toThrow(
      'keychain denied',
    );
    expect(revokedTokens(deps.fetchFn)).toEqual(['RT2']);
  });
});

describe('connectGoogle: custom client', () => {
  const customTokens = (aud = CUSTOM_ID) =>
    ({ ...step2(STRANGER), idToken: idToken(STRANGER, {}, aud) }) satisfies TokenSet;

  test.each([
    'windows',
    'linux',
  ] as const)('an iOS-type client on %s registers its scheme before the flow and unregisters after', async (platform) => {
    const runOAuth = vi.fn<Runner>().mockResolvedValue(customTokens());
    const deps = makeDeps({
      client: { source: 'custom', clientId: CUSTOM_ID },
      platform,
      runOAuth,
    });

    const result = await connectGoogle({ intent: 'library', email: 'ignored@example.com' }, deps);

    const scheme = 'com.googleusercontent.apps.custom';
    expect(deps.registerScheme).toHaveBeenCalledWith(scheme);
    expect(deps.unregisterScheme).toHaveBeenCalledWith(scheme);
    const order = (fn: { mock: { invocationCallOrder: number[] } }) =>
      fn.mock.invocationCallOrder[0]!;
    expect(order(deps.registerScheme)).toBeLessThan(order(runOAuth));
    expect(order(runOAuth)).toBeLessThan(order(deps.unregisterScheme));
    const config = runnerConfig(runOAuth, 0);
    expect(config.clientId).toBe(CUSTOM_ID);
    expect(config.redirectUri).toBe(`${scheme}:/oauthredirect`);
    expect(config.scope).toBe(`${READONLY} ${FILE} openid email`);
    expect(config.authParams).toStrictEqual({ access_type: 'offline', prompt: 'consent' });
    // No allowlist for a custom client: a stranger connects, the Vault pre-fills the library.
    expect(result).toEqual({
      status: 'connected',
      accountLabel: STRANGER,
      scopes: [READONLY, FILE, 'openid', 'email'],
      libraryRoot: { folderId: 'AB', folderName: 'Audiobooks' },
    });
    expect(deps.persistence.save).toHaveBeenCalledWith(
      expect.objectContaining({ refreshToken: 'RT2', clientId: CUSTOM_ID }),
    );
  });

  test('the scheme is unregistered when the flow fails', async () => {
    const runOAuth = vi.fn<Runner>().mockRejectedValue(new Error('denied'));
    const deps = makeDeps({ client: { source: 'custom', clientId: CUSTOM_ID }, runOAuth });
    await expect(connectGoogle({ intent: 'sync' }, deps)).rejects.toThrow('denied');
    expect(deps.unregisterScheme).toHaveBeenCalledWith('com.googleusercontent.apps.custom');
    expect(deps.persistence.save).not.toHaveBeenCalled();
  });

  test.each([
    'windows',
    'macos',
  ] as const)('a client with a secret on %s uses the loopback runner with the secret', async (platform) => {
    const runLoopbackOAuth = vi.fn<LoopbackRunner>().mockResolvedValue(customTokens());
    const deps = makeDeps({
      client: { source: 'custom', clientId: CUSTOM_ID, clientSecret: 'SECRET' },
      platform,
      runLoopbackOAuth,
    });
    expect(await connectGoogle({ intent: 'sync' }, deps)).toMatchObject({ status: 'connected' });
    expect(runLoopbackOAuth).toHaveBeenCalledWith(expect.anything(), 'SECRET', deps.fetchFn);
    expect(runnerConfig(runLoopbackOAuth, 0).clientId).toBe(CUSTOM_ID);
    expect(deps.runOAuth).not.toHaveBeenCalled();
    expect(deps.registerScheme).not.toHaveBeenCalled();
    expect(deps.persistence.save).toHaveBeenCalledWith(
      expect.objectContaining({ clientId: CUSTOM_ID, clientSecret: 'SECRET' }),
    );
  });

  test.each([
    ['any custom client on Android', 'android', undefined],
    ['a custom client with a secret on Android', 'android', 'SECRET'],
    ['a custom iOS-type client on macOS', 'macos', undefined],
    ['a custom client on iOS', 'ios', undefined],
  ] as const)('%s → custom-client-unsupported, no OAuth', async (_l, platform, clientSecret) => {
    const deps = makeDeps({
      client: { source: 'custom', clientId: CUSTOM_ID, clientSecret },
      platform,
    });
    expect(await connectGoogle({ intent: 'library' }, deps)).toEqual({
      status: 'custom-client-unsupported',
    });
    expect(deps.runOAuth).not.toHaveBeenCalled();
    expect(deps.runLoopbackOAuth).not.toHaveBeenCalled();
    expect(deps.registerScheme).not.toHaveBeenCalled();
  });

  test('a failed Vault check leaves the library unset and keeps the connection', async () => {
    const deps = makeDeps({
      client: { source: 'custom', clientId: CUSTOM_ID },
      runOAuth: vi.fn<Runner>().mockResolvedValue(customTokens()),
      fetchFn: makeFetch({ vaultStatus: 404 }),
    });
    const result = await connectGoogle({ intent: 'library' }, deps);
    expect(result).toMatchObject({ status: 'connected', accountLabel: STRANGER });
    expect(result).not.toHaveProperty('libraryRoot');
    expect(deps.persistence.save).toHaveBeenCalledTimes(1);
    expect(revokedTokens(deps.fetchFn)).toEqual([]);
  });
});

describe('connection state, disconnect and membership (real wiring)', () => {
  const store = (token: Record<string, unknown> | null) =>
    h.getSecureItem.mockResolvedValue(token ? { value: JSON.stringify(token) } : { error: 'none' });

  beforeEach(() => {
    vi.stubEnv('NEXT_PUBLIC_GOOGLE_CLIENT_ID', CLIENT_ID);
    vi.stubEnv('NEXT_PUBLIC_VAULT_ALLOWLIST', JSON.stringify(allowlist));
    h.settings = { googleDrive: { enabled: true, accountLabel: MEMBER } };
  });
  afterEach(() => {
    vi.unstubAllEnvs();
    vi.clearAllMocks();
  });

  test('getGoogleConnectionState reads the stored grant and its client', async () => {
    store({ refreshToken: 'RT' });
    expect(await getGoogleConnectionState()).toEqual({
      connected: true,
      clientSource: 'built-in',
      driveFile: true,
      driveReadonly: false,
      accountLabel: MEMBER,
      needsReconnect: false,
    });
    store({ refreshToken: 'RT', clientId: CUSTOM_ID, scope: GRANTED_ALL });
    expect(await getGoogleConnectionState()).toMatchObject({
      clientSource: 'custom',
      driveFile: true,
      driveReadonly: true,
    });
    store(null);
    expect(await getGoogleConnectionState()).toMatchObject({
      connected: false,
      driveFile: false,
      driveReadonly: false,
    });
  });

  test('disconnectGoogle revokes the stored token, then clears the keychain, auth and settings', async () => {
    store({ refreshToken: 'RT-STORED', clientId: CLIENT_ID, scope: GRANTED_ALL });
    h.clearSecureItem.mockResolvedValue({ success: true });
    h.tauriFetch.mockResolvedValue(new Response('', { status: 200 }));
    h.settings = {
      googleDrive: {
        enabled: true,
        accountLabel: MEMBER,
        library: { folderId: 'AB', folderName: 'Audiobooks' },
      },
    };
    const before = getGoogleAuth();

    await disconnectGoogle();

    const [url, init] = h.tauriFetch.mock.calls[0]! as [string, RequestInit];
    expect(url).toBe(REVOKE_URL);
    expect(new URLSearchParams(init.body as string).get('token')).toBe('RT-STORED');
    expect(h.clearSecureItem).toHaveBeenCalledWith({ key: 'gdrive_token_set' });
    expect(h.tauriFetch.mock.invocationCallOrder[0]!).toBeLessThan(
      h.clearSecureItem.mock.invocationCallOrder[0]!,
    );
    expect(getGoogleAuth()).not.toBe(before);
    expect(h.settings.googleDrive['accountLabel']).toBeUndefined();
    expect(h.settings.googleDrive['library']).toBeUndefined();
    expect(h.saveSettings).toHaveBeenCalled();
    expect(h.resetFileSyncProviderCache).toHaveBeenCalled();
  });

  test('isVaultMembershipCurrent: true for a member holding drive.readonly on the built-in client', async () => {
    store({ refreshToken: 'RT', clientId: CLIENT_ID, scope: GRANTED_ALL });
    expect(await isVaultMembershipCurrent()).toBe(true);
  });

  test('isVaultMembershipCurrent: false once the stored account is off this build allowlist', async () => {
    store({ refreshToken: 'RT', clientId: CLIENT_ID, scope: GRANTED_ALL });
    h.settings = { googleDrive: { enabled: true, accountLabel: STRANGER } };
    expect(await isVaultMembershipCurrent()).toBe(false);
  });

  test('isVaultMembershipCurrent: true (unknown) without an allowlist or a stored account', async () => {
    store({ refreshToken: 'RT', clientId: CLIENT_ID, scope: GRANTED_ALL });
    h.settings = { googleDrive: { enabled: true } };
    expect(await isVaultMembershipCurrent()).toBe(true);
    h.settings = { googleDrive: { enabled: true, accountLabel: STRANGER } };
    vi.stubEnv('NEXT_PUBLIC_VAULT_ALLOWLIST', '');
    expect(await isVaultMembershipCurrent()).toBe(true);
    vi.stubEnv('NEXT_PUBLIC_VAULT_ALLOWLIST', JSON.stringify({ ...allowlist, hashes: [] }));
    expect(await isVaultMembershipCurrent()).toBe(true);
  });

  test('isVaultMembershipCurrent: true without drive.readonly, for a custom client, or when disconnected', async () => {
    h.settings = { googleDrive: { enabled: true, accountLabel: STRANGER } };
    store({ refreshToken: 'RT', clientId: CLIENT_ID, scope: FILE });
    expect(await isVaultMembershipCurrent()).toBe(true);
    store({ refreshToken: 'RT', clientId: CUSTOM_ID, scope: GRANTED_ALL });
    expect(await isVaultMembershipCurrent()).toBe(true);
    store(null);
    expect(await isVaultMembershipCurrent()).toBe(true);
  });
});

describe('isBuiltInGoogleClientId', () => {
  afterEach(() => vi.unstubAllEnvs());

  test('recognises the built-in id ignoring case, spaces and the Google domain suffix', () => {
    vi.stubEnv('NEXT_PUBLIC_GOOGLE_CLIENT_ID', CLIENT_ID);
    expect(isBuiltInGoogleClientId(CLIENT_ID)).toBe(true);
    expect(isBuiltInGoogleClientId('  BUILTIN.apps.googleusercontent.com ')).toBe(true);
    expect(isBuiltInGoogleClientId('builtin')).toBe(true);
    expect(isBuiltInGoogleClientId('other.apps.googleusercontent.com')).toBe(false);
  });

  test('is never true when the build has no built-in id', () => {
    vi.stubEnv('NEXT_PUBLIC_GOOGLE_CLIENT_ID', '');
    expect(isBuiltInGoogleClientId('')).toBe(false);
    expect(isBuiltInGoogleClientId(CLIENT_ID)).toBe(false);
  });
});

describe('connectGoogle: identity grant and a stored connection', () => {
  const STORED: TokenSet = {
    accessToken: '',
    refreshToken: 'RT-OLD',
    expiresAt: 0,
    clientId: CLIENT_ID,
    scope: FILE,
  };
  const storing = (stored: TokenSet | null) => ({
    load: vi.fn(async () => stored),
    save: vi.fn(async (_tokens: TokenSet) => {}),
    clear: vi.fn(async () => {}),
  });
  const member = (step2Tokens: TokenSet = step2(MEMBER)) =>
    vi.fn<Runner>().mockResolvedValueOnce(step1(MEMBER)).mockResolvedValueOnce(step2Tokens);
  /** The Vault answers 200 with a body that is not JSON: a parse error, not a gate decision. */
  const garbledVault = () => {
    const drive = makeFetch();
    return vi.fn(async (url: string, init?: RequestInit) =>
      new URL(url).pathname === `/drive/v3/files/${VAULT_ID}`
        ? new Response('<html>', { status: 200 })
        : drive(url, init),
    );
  };

  test('step 1 signs in a non-member: the identity grant is revoked', async () => {
    const deps = makeDeps({ runOAuth: vi.fn<Runner>().mockResolvedValueOnce(step1(STRANGER)) });
    expect(await connectGoogle({ intent: 'library', email: MEMBER }, deps)).toEqual({
      status: 'own-client',
    });
    expect(revokedTokens(deps.fetchFn)).toEqual(['AT1']);
  });

  test('step 1 non-member with a token of this client stored: no revoke (it would end that grant)', async () => {
    const deps = makeDeps({
      runOAuth: vi.fn<Runner>().mockResolvedValueOnce(step1(STRANGER)),
      persistence: storing(STORED),
    });
    expect(await connectGoogle({ intent: 'library', email: MEMBER }, deps)).toEqual({
      status: 'own-client',
    });
    expect(revokedTokens(deps.fetchFn)).toEqual([]);
    expect(deps.persistence.clear).not.toHaveBeenCalled();
  });

  test.each([
    ['stored with the built-in client id', STORED],
    ['stored before client ids were recorded', { ...STORED, clientId: undefined }],
  ])('a parse error after step 2 with a token %s: rethrown, nothing revoked or cleared', async (_l, stored) => {
    const deps = makeDeps({
      runOAuth: member(),
      fetchFn: garbledVault(),
      persistence: storing(stored),
    });
    await expect(connectGoogle({ intent: 'library', email: MEMBER }, deps)).rejects.toThrow();
    expect(revokedTokens(deps.fetchFn)).toEqual([]);
    expect(deps.persistence.clear).not.toHaveBeenCalled();
    expect(deps.persistence.save).not.toHaveBeenCalled();
  });

  test('a keychain failure with a token of this client stored: rethrown, the grant kept', async () => {
    const deps = makeDeps({ runOAuth: member(), persistence: storing(STORED) });
    deps.persistence.save.mockRejectedValueOnce(new Error('keychain denied'));
    await expect(connectGoogle({ intent: 'library', email: MEMBER }, deps)).rejects.toThrow(
      'keychain denied',
    );
    expect(revokedTokens(deps.fetchFn)).toEqual([]);
  });

  test("a parse error with another client's token stored still revokes the new grant", async () => {
    const deps = makeDeps({
      runOAuth: member(),
      fetchFn: garbledVault(),
      persistence: storing({ ...STORED, clientId: CUSTOM_ID }),
    });
    await expect(connectGoogle({ intent: 'library', email: MEMBER }, deps)).rejects.toThrow();
    expect(revokedTokens(deps.fetchFn)).toEqual(['RT2']);
    expect(deps.persistence.clear).not.toHaveBeenCalled();
  });

  test.each([
    ['step 2 signs in a non-member', () => ({ runOAuth: member(step2(STRANGER)) }), 'own-client'],
    [
      'the Vault is unreachable',
      () => ({ runOAuth: member(), fetchFn: makeFetch({ vaultStatus: 404 }) }),
      'own-client',
    ],
    [
      'neither Drive scope is granted',
      () => ({ runOAuth: member(step2(MEMBER, `openid ${USERINFO}`)) }),
      'needs-drive-access',
    ],
  ])('%s with a token of this client stored: revoked, and the dead stored token cleared', async (_l, over, status) => {
    const deps = makeDeps({ ...over(), persistence: storing(STORED) });
    expect(await connectGoogle({ intent: 'library', email: MEMBER }, deps)).toMatchObject({
      status,
    });
    expect(revokedTokens(deps.fetchFn)).toEqual(['RT2']);
    expect(deps.persistence.clear).toHaveBeenCalledTimes(1);
    expect(deps.persistence.save).not.toHaveBeenCalled();
  });

  test("a gate outcome with another client's token stored leaves that token alone", async () => {
    const deps = makeDeps({
      runOAuth: member(),
      fetchFn: makeFetch({ vaultStatus: 404 }),
      persistence: storing({ ...STORED, clientId: CUSTOM_ID }),
    });
    expect(await connectGoogle({ intent: 'library', email: MEMBER }, deps)).toEqual({
      status: 'own-client',
    });
    expect(revokedTokens(deps.fetchFn)).toEqual(['RT2']);
    expect(deps.persistence.clear).not.toHaveBeenCalled();
  });

  // Google revokes per account and client: a grant of another account leaves the stored token alive.
  const OTHER = 'other@gmail.com';

  test('step 2 picks another account than the stored one: its grant revoked, the stored token kept', async () => {
    const deps = makeDeps({
      runOAuth: member(step2(STRANGER)),
      persistence: storing(STORED),
      storedAccountLabel: MEMBER,
    });
    expect(await connectGoogle({ intent: 'library', email: MEMBER }, deps)).toEqual({
      status: 'own-client',
    });
    expect(revokedTokens(deps.fetchFn)).toEqual(['RT2']);
    expect(deps.persistence.clear).not.toHaveBeenCalled();
  });

  test('a gate outcome on the stored account (any spelling): revoked, and the dead stored token cleared', async () => {
    const deps = makeDeps({
      runOAuth: member(),
      fetchFn: makeFetch({ vaultStatus: 404 }),
      persistence: storing(STORED),
      storedAccountLabel: ' Mem.ber+x@GoogleMail.com ',
    });
    expect(await connectGoogle({ intent: 'library', email: MEMBER }, deps)).toEqual({
      status: 'own-client',
    });
    expect(revokedTokens(deps.fetchFn)).toEqual(['RT2']);
    expect(deps.persistence.clear).toHaveBeenCalledTimes(1);
  });

  test('a parse error after step 2 on another account than the stored one: the new grant revoked', async () => {
    const deps = makeDeps({
      runOAuth: member(),
      fetchFn: garbledVault(),
      persistence: storing(STORED),
      storedAccountLabel: OTHER,
    });
    await expect(connectGoogle({ intent: 'library', email: MEMBER }, deps)).rejects.toThrow();
    expect(revokedTokens(deps.fetchFn)).toEqual(['RT2']);
    expect(deps.persistence.clear).not.toHaveBeenCalled();
  });

  test('a parse error after step 2 on the stored account: nothing revoked or cleared', async () => {
    const deps = makeDeps({
      runOAuth: member(),
      fetchFn: garbledVault(),
      persistence: storing(STORED),
      storedAccountLabel: 'MEMBER@gmail.com',
    });
    await expect(connectGoogle({ intent: 'library', email: MEMBER }, deps)).rejects.toThrow();
    expect(revokedTokens(deps.fetchFn)).toEqual([]);
    expect(deps.persistence.clear).not.toHaveBeenCalled();
  });

  test.each([
    ['another account than the stored one', OTHER, ['AT1']],
    ['the stored account', 'Stranger@googlemail.com', []],
  ])('step 1 non-member on %s with a token of this client stored', async (_l, label, revoked) => {
    const deps = makeDeps({
      runOAuth: vi.fn<Runner>().mockResolvedValueOnce(step1(STRANGER)),
      persistence: storing(STORED),
      storedAccountLabel: label,
    });
    expect(await connectGoogle({ intent: 'library', email: MEMBER }, deps)).toEqual({
      status: 'own-client',
    });
    expect(revokedTokens(deps.fetchFn)).toEqual(revoked);
    expect(deps.persistence.clear).not.toHaveBeenCalled();
  });
});

describe('connectGoogle: the built-in id as a custom client', () => {
  afterEach(() => vi.unstubAllEnvs());

  test('runs its flow but never unregisters the scheme the app registers at startup', async () => {
    vi.stubEnv('NEXT_PUBLIC_GOOGLE_CLIENT_ID', CLIENT_ID);
    const deps = makeDeps({
      client: { source: 'custom', clientId: CLIENT_ID },
      runOAuth: vi.fn<Runner>().mockResolvedValue(step2(MEMBER)),
    });
    await connectGoogle({ intent: 'sync' }, deps);
    expect(deps.runOAuth).toHaveBeenCalledTimes(1);
    expect(deps.unregisterScheme).not.toHaveBeenCalled();
  });
});

describe('runGoogleConnect and disconnectGoogle (real wiring)', () => {
  const TOKEN_KEY = 'gdrive_token_set';
  const TOKEN_URL = 'https://oauth2.googleapis.com/token';
  let stored: Record<string, unknown> | null;
  let secret: string | null;

  beforeEach(() => {
    vi.stubEnv('NEXT_PUBLIC_GOOGLE_CLIENT_ID', CLIENT_ID);
    vi.stubEnv('NEXT_PUBLIC_VAULT_ALLOWLIST', JSON.stringify(allowlist));
    vi.stubEnv('NEXT_PUBLIC_DEFAULT_VAULT_FOLDER_ID', VAULT_ID);
    stored = null;
    secret = null;
    h.settings = { googleDrive: { enabled: true } };
    h.getSecureItem.mockReset().mockImplementation(async ({ key }: { key: string }) => {
      const value = key === TOKEN_KEY ? stored && JSON.stringify(stored) : secret;
      return value ? { value } : { error: 'none' };
    });
    h.setSecureItem
      .mockReset()
      .mockImplementation(async ({ key, value }: { key: string; value: string }) => {
        if (key === TOKEN_KEY) stored = JSON.parse(value);
        return { success: true };
      });
    h.clearSecureItem.mockReset().mockImplementation(async ({ key }: { key: string }) => {
      if (key === TOKEN_KEY) stored = null;
      return { success: true };
    });
    h.tauriFetch.mockReset().mockImplementation(makeFetch());
    desktop.runOAuth.mockReset();
    desktop.runLoopback.mockReset().mockResolvedValue(step2(STRANGER));
    vi.mocked(register).mockResolvedValue(null);
    vi.mocked(unregister).mockResolvedValue(null);
  });
  afterEach(() => {
    vi.unstubAllEnvs();
    vi.clearAllMocks();
  });

  /** Holds Google's token endpoint open, so a refresh stays in flight until the returned call. */
  const holdRefresh = () => {
    let finish!: () => void;
    const drive = makeFetch();
    h.tauriFetch.mockImplementation(async (url: string, init?: RequestInit) =>
      url === TOKEN_URL
        ? new Promise<Response>((resolve) => {
            finish = () => resolve(json({ access_token: 'AT-OLD', expires_in: 3600 }));
          })
        : drive(url, init),
    );
    return () => finish();
  };
  const refreshStarted = () =>
    vi.waitFor(() => expect(h.tauriFetch.mock.calls.some(([url]) => url === TOKEN_URL)).toBe(true));

  test('a custom setting holding the built-in id goes through the gate: drive.file only for a non-member', async () => {
    h.settings = { googleDrive: { enabled: true, customClientId: ` ${CLIENT_ID} ` } };
    secret = 'GOCSPX-stale';
    desktop.runOAuth.mockResolvedValue({
      accessToken: 'AT',
      refreshToken: 'RT',
      expiresAt: NOW + 1,
      scope: FILE,
    });

    expect(await runGoogleConnect({ intent: 'library', email: STRANGER })).toEqual({
      status: 'own-client',
    });
    expect(desktop.runOAuth).not.toHaveBeenCalled();
    expect(desktop.runLoopback).not.toHaveBeenCalled();

    expect(await runGoogleConnect({ intent: 'sync', email: STRANGER })).toMatchObject({
      status: 'connected',
    });
    expect(desktop.runOAuth).toHaveBeenCalledTimes(1);
    expect(runnerConfig(desktop.runOAuth, 0).scope).toBe(FILE);
    expect(runnerConfig(desktop.runOAuth, 0).clientId).toBe(CLIENT_ID);
    expect(stored).toEqual({ refreshToken: 'RT', clientId: CLIENT_ID, scope: FILE });
    expect(register).not.toHaveBeenCalled();
  });

  test('a reconnect without a Vault result keeps the library folder the user chose', async () => {
    const mine = { folderId: 'MINE', folderName: 'My Books' };
    h.settings = { googleDrive: { enabled: true, customClientId: CUSTOM_ID, library: mine } };
    h.tauriFetch.mockImplementation(makeFetch({ vaultStatus: 404 }));
    desktop.runOAuth.mockResolvedValue({
      ...step2(STRANGER),
      idToken: idToken(STRANGER, {}, CUSTOM_ID),
    });

    expect(await runGoogleConnect({ intent: 'library' })).toMatchObject({ status: 'connected' });
    expect(h.settings.googleDrive['library']).toEqual(mine);
    expect(h.settings.googleDrive['accountLabel']).toBe(STRANGER);
  });

  test.each([
    [
      'another account',
      { refreshToken: 'RT-OLD', clientId: CUSTOM_ID, scope: FILE },
      'old@gmail.com',
      undefined,
    ],
    [
      'another client source',
      { refreshToken: 'RT-OLD', clientId: CLIENT_ID, scope: FILE },
      STRANGER,
      undefined,
    ],
    [
      'the same account and client source',
      { refreshToken: 'RT-OLD', clientId: CUSTOM_ID, scope: FILE },
      'Stranger@googlemail.com',
      { folderId: 'MINE', folderName: 'My Books' },
    ],
  ])('a reconnect without a Vault result on %s: library folder %#', async (_l, before, label, kept) => {
    stored = before;
    const mine = { folderId: 'MINE', folderName: 'My Books' };
    h.settings = {
      googleDrive: { enabled: true, customClientId: CUSTOM_ID, accountLabel: label, library: mine },
    };
    h.tauriFetch.mockImplementation(makeFetch({ vaultStatus: 404 }));
    desktop.runOAuth.mockResolvedValue({
      ...step2(STRANGER),
      idToken: idToken(STRANGER, {}, CUSTOM_ID),
    });

    expect(await runGoogleConnect({ intent: 'library' })).toMatchObject({ status: 'connected' });
    expect(h.settings.googleDrive['library']).toEqual(kept);
    expect(h.settings.googleDrive['accountLabel']).toBe(STRANGER);
  });

  test('a member reconnect replaces the library folder with the Vault result', async () => {
    h.settings = {
      googleDrive: {
        enabled: true,
        library: { folderId: 'OLD', folderName: 'Old' },
        needsReconnect: true,
        libraryHidden: 'disconnected',
      },
    };
    desktop.runOAuth.mockResolvedValueOnce(step1(MEMBER)).mockResolvedValueOnce(step2(MEMBER));
    expect(await runGoogleConnect({ intent: 'library', email: MEMBER })).toMatchObject({
      status: 'connected',
    });
    expect(h.settings.googleDrive['library']).toEqual({ folderId: 'AB', folderName: 'Audiobooks' });
    expect(h.settings.googleDrive['needsReconnect']).toBeUndefined();
    expect(h.settings.googleDrive['libraryHidden']).toBeUndefined();
  });

  test('a sync-only connect clears needsReconnect but keeps the Drive shelf hidden', async () => {
    h.settings = {
      googleDrive: { enabled: true, needsReconnect: true, libraryHidden: 'not-member' },
    };
    desktop.runOAuth.mockResolvedValue({
      accessToken: 'AT',
      refreshToken: 'RT',
      expiresAt: NOW + 1,
      scope: FILE,
    });

    expect(await runGoogleConnect({ intent: 'sync', email: STRANGER })).toMatchObject({
      status: 'connected',
      scopes: [FILE],
    });
    expect(h.settings.googleDrive['needsReconnect']).toBeUndefined();
    expect(h.settings.googleDrive['libraryHidden']).toBe('not-member');
  });

  test('a member connect that left drive.readonly unticked keeps the Drive shelf hidden', async () => {
    h.settings = {
      googleDrive: { enabled: true, needsReconnect: true, libraryHidden: 'disconnected' },
    };
    desktop.runOAuth
      .mockResolvedValueOnce(step1(MEMBER))
      .mockResolvedValueOnce(step2(MEMBER, `${FILE} openid ${USERINFO}`));

    expect(await runGoogleConnect({ intent: 'library', email: MEMBER })).toEqual({
      status: 'needs-drive-access',
      syncKept: true,
    });
    expect(h.settings.googleDrive['needsReconnect']).toBeUndefined();
    expect(h.settings.googleDrive['libraryHidden']).toBe('disconnected');
  });

  test('a successful refresh clears a stale needsReconnect', async () => {
    await disconnectGoogle(); // a fresh token source for this test
    stored = {
      accessToken: 'AT-OLD',
      refreshToken: 'RT-LIVE',
      expiresAt: 0,
      clientId: CLIENT_ID,
      scope: GRANTED_ALL,
    };
    h.settings = { googleDrive: { enabled: true, accountLabel: MEMBER, needsReconnect: true } };
    const drive = makeFetch();
    h.tauriFetch.mockImplementation(async (url: string, init?: RequestInit) =>
      url === TOKEN_URL ? json({ access_token: 'AT-NEW', expires_in: 3600 }) : drive(url, init),
    );

    expect(await getGoogleAuth().getAccessToken()).toBe('AT-NEW');
    await vi.waitFor(() => expect(h.settings.googleDrive['needsReconnect']).toBeUndefined());
    expect(await getGoogleConnectionState()).toMatchObject({
      connected: true,
      needsReconnect: false,
    });
  });

  test('a refused refresh marks the connection as needing a reconnect; Disconnect clears it', async () => {
    await disconnectGoogle(); // a fresh token source for this test
    stored = {
      accessToken: 'AT-OLD',
      refreshToken: 'RT-DEAD',
      expiresAt: 0,
      clientId: CLIENT_ID,
      scope: GRANTED_ALL,
    };
    h.settings = { googleDrive: { enabled: true, accountLabel: MEMBER } };
    const drive = makeFetch();
    h.tauriFetch.mockImplementation(async (url: string, init?: RequestInit) =>
      url === TOKEN_URL ? json({ error: 'invalid_grant' }, 400) : drive(url, init),
    );

    await expect(getGoogleAuth().getAccessToken()).rejects.toMatchObject({ code: 'AUTH_FAILED' });
    await vi.waitFor(() => expect(h.settings.googleDrive['needsReconnect']).toBe(true));
    expect(await getGoogleConnectionState()).toMatchObject({
      connected: true,
      needsReconnect: true,
    });

    await disconnectGoogle();
    expect(h.settings.googleDrive['needsReconnect']).toBeUndefined();
  });

  test('a reconnect state that cannot be saved is logged without the URL its error names', async () => {
    await disconnectGoogle(); // a fresh token source for this test
    stored = { refreshToken: 'RT-DEAD', clientId: CLIENT_ID, scope: GRANTED_ALL };
    h.settings = { googleDrive: { enabled: true, accountLabel: MEMBER } };
    h.tauriFetch.mockImplementation(async () => json({ error: 'invalid_grant' }, 400));
    h.saveSettings.mockRejectedValueOnce(
      new Error('failed for url (https://a.example/SENTINEL-ID)'),
    );
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    try {
      await expect(getGoogleAuth().getAccessToken()).rejects.toMatchObject({ code: 'AUTH_FAILED' });
      await vi.waitFor(() =>
        expect(warn).toHaveBeenCalledWith(
          '[gdrive] could not save the reconnect state',
          'Error: failed for url (<url>)',
        ),
      );
    } finally {
      warn.mockRestore();
      await disconnectGoogle();
    }
  });

  test('a gate outcome that revoked the stored grant forgets the connection on this device', async () => {
    stored = { refreshToken: 'RT-OLD', clientId: CLIENT_ID, scope: FILE };
    h.settings = {
      googleDrive: {
        enabled: true,
        accountLabel: MEMBER,
        library: { folderId: 'AB', folderName: 'Audiobooks' },
      },
    };
    h.tauriFetch.mockImplementation(makeFetch({ vaultStatus: 404 }));
    desktop.runOAuth.mockResolvedValueOnce(step1(MEMBER)).mockResolvedValueOnce(step2(MEMBER));
    const before = getGoogleAuth();

    expect(await runGoogleConnect({ intent: 'library', email: MEMBER })).toEqual({
      status: 'own-client',
    });
    expect(revokedTokens(h.tauriFetch)).toEqual(['RT2']);
    expect(stored).toBeNull();
    expect(getGoogleAuth()).not.toBe(before);
    expect(h.settings.googleDrive['accountLabel']).toBeUndefined();
    expect(h.settings.googleDrive['library']).toBeUndefined();
    expect(h.hideDriveLibrary).toHaveBeenCalledWith('disconnected');
  });

  test('a failing hideDriveLibrary does not turn a cleared-grant outcome into a failure', async () => {
    stored = { refreshToken: 'RT-OLD', clientId: CLIENT_ID, scope: FILE };
    h.settings = {
      googleDrive: {
        enabled: true,
        accountLabel: MEMBER,
        library: { folderId: 'AB', folderName: 'Audiobooks' },
      },
    };
    h.tauriFetch.mockImplementation(makeFetch({ vaultStatus: 404 }));
    desktop.runOAuth.mockResolvedValueOnce(step1(MEMBER)).mockResolvedValueOnce(step2(MEMBER));
    h.hideDriveLibrary.mockRejectedValueOnce(new Error('TTS stop failed'));
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    try {
      expect(await runGoogleConnect({ intent: 'library', email: MEMBER })).toEqual({
        status: 'own-client',
      });
      expect(stored).toBeNull();
      expect(h.hideDriveLibrary).toHaveBeenCalledWith('disconnected');
      expect(warn).toHaveBeenCalledWith(
        '[gdrive] could not hide the Drive library',
        'Error: TTS stop failed',
      );
    } finally {
      warn.mockRestore();
    }
  });

  test('a rate-limited Vault check keeps the stored grant and the shelf', async () => {
    stored = { refreshToken: 'RT-OLD', clientId: CLIENT_ID, scope: FILE };
    h.settings = {
      googleDrive: {
        enabled: true,
        accountLabel: MEMBER,
        library: { folderId: 'AB', folderName: 'Audiobooks' },
      },
    };
    h.tauriFetch.mockImplementation(
      makeFetch({
        listFailure: {
          status: 403,
          body: {
            error: { status: 'RESOURCE_EXHAUSTED', errors: [{ reason: 'rateLimitExceeded' }] },
          },
        },
      }),
    );
    desktop.runOAuth.mockResolvedValueOnce(step1(MEMBER)).mockResolvedValueOnce(step2(MEMBER));

    await expect(runGoogleConnect({ intent: 'library', email: MEMBER })).rejects.toMatchObject({
      status: 403,
      rateLimited: true,
    });
    expect(stored).toEqual({ refreshToken: 'RT-OLD', clientId: CLIENT_ID, scope: FILE });
    expect(h.settings.googleDrive['accountLabel']).toBe(MEMBER);
    expect(h.settings.googleDrive['library']).toEqual({ folderId: 'AB', folderName: 'Audiobooks' });
    expect(h.hideDriveLibrary).not.toHaveBeenCalled();
  });

  test('a refresh in flight on the old token source cannot write over a new connection', async () => {
    stored = { refreshToken: 'RT-OLD', clientId: CLIENT_ID, scope: FILE };
    const finishRefresh = holdRefresh();
    const pending = getGoogleAuth().getAccessToken();
    await refreshStarted();
    desktop.runOAuth.mockResolvedValueOnce(step1(MEMBER)).mockResolvedValueOnce(step2(MEMBER));

    await runGoogleConnect({ intent: 'library', email: MEMBER });
    finishRefresh();
    await pending;

    expect(stored).toMatchObject({ refreshToken: 'RT2' });
  });

  test('a refresh in flight on the old token source cannot bring back a disconnected token', async () => {
    stored = { refreshToken: 'RT-OLD', clientId: CLIENT_ID, scope: FILE };
    const finishRefresh = holdRefresh();
    const pending = getGoogleAuth().getAccessToken();
    await refreshStarted();

    await disconnectGoogle();
    finishRefresh();
    await pending;

    expect(stored).toBeNull();
  });
});
