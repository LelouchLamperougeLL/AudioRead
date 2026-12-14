// @vitest-environment node
import { describe, expect, test, vi } from 'vitest';
import { FileSyncError } from '@/services/sync/file/provider';
import { PersistedOAuth } from '@/services/sync/providers/oauth/persistedOAuth';
import type { FetchFn, TokenSet } from '@/services/sync/providers/oauth/tokenEndpoint';
import type { TokenPersistence } from '@/services/sync/providers/oauth/keychainTokenStore';

const TOKEN_ENDPOINT = 'https://example.com/token';

const json = (body: unknown, status = 200): Response =>
  new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } });

const makePersistence = (initial: TokenSet | null = null) => {
  let stored = initial;
  return {
    load: vi.fn(async () => stored),
    save: vi.fn(async (t: TokenSet) => {
      stored = t;
    }),
    clear: vi.fn(async () => {
      stored = null;
    }),
  } satisfies TokenPersistence & { save: ReturnType<typeof vi.fn> };
};

/** Stub account-label resolver: the shared class only needs to delegate to it. */
const stubResolveAccountLabel = vi.fn(async () => 'stub-label');

describe('PersistedOAuth', () => {
  test('returns the seeded access token without any network or load', async () => {
    const fetchFn = vi.fn();
    const persistence = makePersistence();
    const auth = new PersistedOAuth({
      clientId: 'cid',
      tokenEndpoint: TOKEN_ENDPOINT,
      fetchFn: fetchFn as unknown as FetchFn,
      persistence,
      providerLabel: 'Test',
      resolveAccountLabel: stubResolveAccountLabel,
      initialTokens: { accessToken: 'AT', refreshToken: 'RT', expiresAt: 1000 },
      now: () => 500,
    });
    expect(await auth.getAccessToken()).toBe('AT');
    expect(fetchFn).not.toHaveBeenCalled();
    expect(persistence.load).not.toHaveBeenCalled();
  });

  test('lazily loads tokens from persistence when not seeded', async () => {
    const persistence = makePersistence({ accessToken: 'AT', refreshToken: 'RT', expiresAt: 1000 });
    const auth = new PersistedOAuth({
      clientId: 'cid',
      tokenEndpoint: TOKEN_ENDPOINT,
      fetchFn: vi.fn() as unknown as FetchFn,
      persistence,
      providerLabel: 'Test',
      resolveAccountLabel: stubResolveAccountLabel,
      now: () => 500,
    });
    expect(await auth.getAccessToken()).toBe('AT');
    expect(persistence.load).toHaveBeenCalledTimes(1);
  });

  test('refreshes an expired token, carries the old refresh token forward, saves once', async () => {
    const persistence = makePersistence();
    // Some providers (e.g. Google) omit refresh_token on a refresh response.
    const fetchFn = vi.fn(async () => json({ access_token: 'AT2', expires_in: 3600 }));
    const auth = new PersistedOAuth({
      clientId: 'cid',
      tokenEndpoint: TOKEN_ENDPOINT,
      fetchFn: fetchFn as unknown as FetchFn,
      persistence,
      providerLabel: 'Test',
      resolveAccountLabel: stubResolveAccountLabel,
      initialTokens: { accessToken: 'AT', refreshToken: 'RT', expiresAt: 0 },
      now: () => 1000,
    });
    expect(await auth.getAccessToken()).toBe('AT2');
    expect(fetchFn).toHaveBeenCalledTimes(1);
    expect(persistence.save).toHaveBeenCalledTimes(1);
    const saved = persistence.save.mock.calls[0]![0] as TokenSet;
    expect(saved).toMatchObject({ accessToken: 'AT2', refreshToken: 'RT' });
  });

  test('collapses concurrent refreshes into a single network call + single save', async () => {
    let resolveFetch!: (res: Response) => void;
    const fetchFn = vi.fn(
      () =>
        new Promise<Response>((resolve) => {
          resolveFetch = resolve;
        }),
    );
    const persistence = makePersistence();
    const auth = new PersistedOAuth({
      clientId: 'cid',
      tokenEndpoint: TOKEN_ENDPOINT,
      fetchFn: fetchFn as unknown as FetchFn,
      persistence,
      providerLabel: 'Test',
      resolveAccountLabel: stubResolveAccountLabel,
      initialTokens: { accessToken: 'AT', refreshToken: 'RT', expiresAt: 0 },
      now: () => 1000,
    });

    const p1 = auth.getAccessToken();
    const p2 = auth.getAccessToken();
    const p3 = auth.getAccessToken();
    resolveFetch(json({ access_token: 'AT2', expires_in: 3600 }));
    expect(await Promise.all([p1, p2, p3])).toEqual(['AT2', 'AT2', 'AT2']);
    expect(fetchFn).toHaveBeenCalledTimes(1);
    expect(persistence.save).toHaveBeenCalledTimes(1);
  });

  test('throws AUTH_FAILED naming the provider when there are no tokens at all', async () => {
    const auth = new PersistedOAuth({
      clientId: 'cid',
      tokenEndpoint: TOKEN_ENDPOINT,
      fetchFn: vi.fn() as unknown as FetchFn,
      persistence: makePersistence(null),
      providerLabel: 'Test',
      resolveAccountLabel: stubResolveAccountLabel,
    });
    await expect(auth.getAccessToken()).rejects.toMatchObject({ code: 'AUTH_FAILED' });
    await expect(auth.getAccessToken()).rejects.toThrow(/Test is not connected/);
  });

  test('throws AUTH_FAILED when expired with no refresh token', async () => {
    const auth = new PersistedOAuth({
      clientId: 'cid',
      tokenEndpoint: TOKEN_ENDPOINT,
      fetchFn: vi.fn() as unknown as FetchFn,
      persistence: makePersistence(),
      providerLabel: 'Test',
      resolveAccountLabel: stubResolveAccountLabel,
      initialTokens: { accessToken: 'AT', expiresAt: 0 },
      now: () => 1000,
    });
    await expect(auth.getAccessToken()).rejects.toMatchObject({ code: 'AUTH_FAILED' });
  });

  test('accountLabel delegates to the injected resolver with the current access token', async () => {
    const resolveAccountLabel = vi.fn(async (accessToken: string) => `label-for-${accessToken}`);
    const auth = new PersistedOAuth({
      clientId: 'cid',
      tokenEndpoint: TOKEN_ENDPOINT,
      fetchFn: vi.fn() as unknown as FetchFn,
      persistence: makePersistence(),
      providerLabel: 'Test',
      resolveAccountLabel,
      initialTokens: { accessToken: 'AT', refreshToken: 'RT', expiresAt: 9999 },
      now: () => 0,
    });
    expect(await auth.accountLabel()).toBe('label-for-AT');
    expect(resolveAccountLabel).toHaveBeenCalledWith('AT', expect.any(Function));
  });
});

describe('PersistedOAuth: issuing client, carried fields, minimum validity', () => {
  const capture = (
    response: Record<string, unknown> = { access_token: 'AT2', expires_in: 3600 },
  ) => {
    const forms: URLSearchParams[] = [];
    const fetchFn = vi.fn(async (_url: string, init: RequestInit) => {
      forms.push(new URLSearchParams(init.body as string));
      return json(response);
    });
    return { forms, fetchFn: fetchFn as unknown as FetchFn };
  };
  const make = (fetchFn: FetchFn, initialTokens: TokenSet, now = 1000) => {
    const persistence = makePersistence();
    const auth = new PersistedOAuth({
      clientId: 'built-in-cid',
      tokenEndpoint: TOKEN_ENDPOINT,
      fetchFn,
      persistence,
      providerLabel: 'Test',
      resolveAccountLabel: stubResolveAccountLabel,
      initialTokens,
      now: () => now,
    });
    return { auth, persistence };
  };

  test('refreshes with the issuing clientId and secret and carries them and the scope forward', async () => {
    const { forms, fetchFn } = capture();
    const { auth, persistence } = make(fetchFn, {
      accessToken: 'AT',
      refreshToken: 'RT',
      expiresAt: 0,
      clientId: 'custom-cid',
      clientSecret: 'SECRET',
      scope: 'https://www.googleapis.com/auth/drive.file',
    });
    expect(await auth.getAccessToken()).toBe('AT2');
    expect(forms[0]!.get('client_id')).toBe('custom-cid');
    expect(forms[0]!.get('client_secret')).toBe('SECRET');
    expect(persistence.save.mock.calls[0]![0]).toMatchObject({
      accessToken: 'AT2',
      refreshToken: 'RT',
      clientId: 'custom-cid',
      clientSecret: 'SECRET',
      scope: 'https://www.googleapis.com/auth/drive.file',
    });
  });

  test('a legacy token without clientId refreshes with the fallback client and no secret', async () => {
    const { forms, fetchFn } = capture();
    const { auth } = make(fetchFn, { accessToken: 'AT', refreshToken: 'RT', expiresAt: 0 });
    await auth.getAccessToken();
    expect(forms[0]!.get('client_id')).toBe('built-in-cid');
    expect(forms[0]!.has('client_secret')).toBe(false);
  });

  test('takes the refreshed scope when the response carries one', async () => {
    const { fetchFn } = capture({ access_token: 'AT2', expires_in: 3600, scope: 'openid email' });
    const { auth, persistence } = make(fetchFn, {
      accessToken: 'AT',
      refreshToken: 'RT',
      expiresAt: 0,
      scope: 'openid',
    });
    await auth.getAccessToken();
    expect(persistence.save.mock.calls[0]![0]).toMatchObject({ scope: 'openid email' });
  });

  test('minValidityMs refreshes early only when the token expires inside the window', async () => {
    const { fetchFn } = capture();
    // Valid for 5 more seconds.
    const tokens = { accessToken: 'AT', refreshToken: 'RT', expiresAt: 6000 };
    const { auth } = make(fetchFn, tokens, 1000);
    expect(await auth.getAccessToken(4000)).toBe('AT');
    expect(fetchFn).not.toHaveBeenCalled();
    expect(await auth.getAccessToken(10 * 60_000)).toBe('AT2');
    expect(fetchFn).toHaveBeenCalledTimes(1);
  });

  test('Number.POSITIVE_INFINITY forces a refresh of a still-valid token', async () => {
    const { fetchFn } = capture();
    const tokens = { accessToken: 'AT', refreshToken: 'RT', expiresAt: Number.MAX_SAFE_INTEGER };
    const { auth } = make(fetchFn, tokens);
    expect(await auth.getAccessToken()).toBe('AT');
    expect(await auth.getAccessToken(Number.POSITIVE_INFINITY)).toBe('AT2');
    expect(fetchFn).toHaveBeenCalledTimes(1);
  });
});

describe('PersistedOAuth: superseded', () => {
  test('a refresh that finishes after supersede() returns the token but never saves it', async () => {
    let resolveFetch!: (res: Response) => void;
    const fetchFn = vi.fn(
      () =>
        new Promise<Response>((resolve) => {
          resolveFetch = resolve;
        }),
    );
    const persistence = makePersistence();
    const auth = new PersistedOAuth({
      clientId: 'cid',
      tokenEndpoint: TOKEN_ENDPOINT,
      fetchFn: fetchFn as unknown as FetchFn,
      persistence,
      providerLabel: 'Test',
      resolveAccountLabel: stubResolveAccountLabel,
      initialTokens: { accessToken: 'AT', refreshToken: 'RT', expiresAt: 0 },
      now: () => 1000,
    });

    const pending = auth.getAccessToken();
    // A disconnect or a new connection replaced this token source mid-refresh.
    auth.supersede();
    resolveFetch(json({ access_token: 'AT2', expires_in: 3600 }));

    expect(await pending).toBe('AT2');
    expect(persistence.save).not.toHaveBeenCalled();
  });
});

describe('PersistedOAuth dead grants', () => {
  // `null` means no refresh token: passing `undefined` would take the default.
  const build = (respond: () => Promise<Response>, refreshToken: string | null = 'RT') => {
    const fetchFn = vi.fn(respond);
    const onGrantStateChange = vi.fn();
    const auth = new PersistedOAuth({
      clientId: 'client',
      tokenEndpoint: TOKEN_ENDPOINT,
      fetchFn,
      persistence: makePersistence(null),
      providerLabel: 'Google Drive',
      resolveAccountLabel: stubResolveAccountLabel,
      initialTokens: {
        accessToken: 'AT',
        refreshToken: refreshToken ?? undefined,
        expiresAt: 100,
      },
      now: () => 500,
      onGrantStateChange,
    });
    return { auth, fetchFn, onGrantStateChange };
  };
  const EXPIRED = { code: 'AUTH_FAILED', message: 'Google Drive sign-in expired; reconnect' };

  test.each([
    ['invalid_grant', 400],
    ['invalid_client', 401],
    ['unauthorized_client', 400],
    ['invalid_token', 400],
    ['', 401],
  ])('a refresh refused with "%s" (%i) marks the grant dead once', async (error, status) => {
    const { auth, fetchFn, onGrantStateChange } = build(async () =>
      json(error ? { error } : {}, status),
    );
    const first = await auth.getAccessToken().catch((e: unknown) => e);
    expect(first).toBeInstanceOf(FileSyncError);
    expect(first).toMatchObject(EXPIRED);
    await expect(auth.getAccessToken()).rejects.toMatchObject(EXPIRED);
    expect(fetchFn).toHaveBeenCalledTimes(1);
    expect(onGrantStateChange.mock.calls).toEqual([['dead']]);
  });

  test.each([
    ['a 503', async () => json({ error: 'backend_error' }, 503)],
    ['an invalid_request 400', async () => json({ error: 'invalid_request' }, 400)],
    [
      'a network failure',
      async (): Promise<Response> => {
        throw new TypeError('Failed to fetch');
      },
    ],
  ])('%s stays retryable and reports nothing', async (_name, respond) => {
    const { auth, fetchFn, onGrantStateChange } = build(respond);
    for (let i = 0; i < 2; i++) {
      const error = await auth.getAccessToken().catch((e: unknown) => e);
      expect(error).not.toBeInstanceOf(FileSyncError);
    }
    expect(fetchFn).toHaveBeenCalledTimes(2);
    expect(onGrantStateChange).not.toHaveBeenCalled();
  });

  test('a stored token without a refresh token is dead without a request', async () => {
    const { auth, fetchFn, onGrantStateChange } = build(async () => json({}), null);
    await expect(auth.getAccessToken()).rejects.toMatchObject(EXPIRED);
    expect(fetchFn).not.toHaveBeenCalled();
    expect(onGrantStateChange.mock.calls).toEqual([['dead']]);
  });

  test('a superseded source reports nothing', async () => {
    const { auth, onGrantStateChange } = build(async () => json({ error: 'invalid_grant' }, 400));
    auth.supersede();
    await expect(auth.getAccessToken()).rejects.toMatchObject(EXPIRED);
    expect(onGrantStateChange).not.toHaveBeenCalled();
  });

  test('a successful refresh reports the grant live', async () => {
    const { auth, onGrantStateChange } = build(async () =>
      json({ access_token: 'AT2', expires_in: 3600 }),
    );
    await expect(auth.getAccessToken()).resolves.toBe('AT2');
    expect(onGrantStateChange.mock.calls).toEqual([['live']]);
  });
});
