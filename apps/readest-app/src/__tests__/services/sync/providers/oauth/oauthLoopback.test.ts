// @vitest-environment node
import { describe, expect, test, vi } from 'vitest';
import { CONNECT_DEADLINE_MS } from '@/services/sync/providers/oauth/oauthDesktop';
import {
  defaultLoopbackDeps,
  runLoopbackOAuth,
  type LoopbackDeps,
} from '@/services/sync/providers/oauth/oauthLoopback';
import type { OAuthClientConfig } from '@/services/sync/providers/oauth/oauthFlow';
import type { FetchFn } from '@/services/sync/providers/oauth/tokenEndpoint';

const PORT = 51_234;
const REDIRECT = `http://127.0.0.1:${PORT}`;

const CONFIG: OAuthClientConfig = {
  clientId: 'desktop-cid.apps.googleusercontent.com',
  scope: 'openid email',
  authEndpoint: 'https://accounts.google.com/o/oauth2/v2/auth',
  tokenEndpoint: 'https://oauth2.googleapis.com/token',
  // The runner replaces the reverse-DNS redirect with the loopback one.
  redirectUri: 'com.googleusercontent.apps.desktop-cid:/oauthredirect',
  redirectScheme: 'com.googleusercontent.apps.desktop-cid',
  authParams: { access_type: 'offline', prompt: 'consent' },
};

const tokenFetch = () => {
  const forms: URLSearchParams[] = [];
  const fetchFn = vi.fn(async (_url: string, init: RequestInit) => {
    forms.push(new URLSearchParams(init.body as string));
    return new Response(
      JSON.stringify({ access_token: 'AT', refresh_token: 'RT', expires_in: 3600 }),
    );
  });
  return { forms, fetchFn: fetchFn as unknown as FetchFn };
};

/** Fake plugin: `deliver` maps the consent URL to the URLs the loopback server reports. */
const makeDeps = (deliver: (authUrl: URL) => string[], over: Partial<LoopbackDeps> = {}) => {
  let onUrl: ((url: string) => void) | undefined;
  const unlisten = vi.fn();
  const deps: LoopbackDeps = {
    start: vi.fn(async () => PORT),
    cancel: vi.fn(async () => {}),
    onUrl: vi.fn(async (cb: (url: string) => void) => {
      onUrl = cb;
      return unlisten;
    }),
    openBrowser: vi.fn(async (url: string) => {
      const urls = deliver(new URL(url));
      queueMicrotask(() => urls.forEach((u) => onUrl?.(u)));
    }),
    deadlineMs: 900_000,
    ...over,
  };
  return { deps, unlisten };
};

describe('runLoopbackOAuth', () => {
  test('uses http://127.0.0.1:<port>, ignores other URLs, sends the secret, cancels the port', async () => {
    const { deps, unlisten } = makeDeps((authUrl) => {
      const state = authUrl.searchParams.get('state');
      return [
        `http://127.0.0.1:${PORT}1/?code=WRONG-PORT&state=${state}`,
        `${REDIRECT}/?code=CODE&state=${state}&scope=openid`,
      ];
    });
    const { forms, fetchFn } = tokenFetch();

    const tokens = await runLoopbackOAuth(CONFIG, 'SECRET', fetchFn, deps);

    expect(tokens).toMatchObject({ accessToken: 'AT', refreshToken: 'RT' });
    const authUrl = new URL(vi.mocked(deps.openBrowser).mock.calls[0]![0]);
    expect(authUrl.searchParams.get('redirect_uri')).toBe(REDIRECT);
    expect(authUrl.searchParams.get('access_type')).toBe('offline');
    expect(forms[0]!.get('code')).toBe('CODE');
    expect(forms[0]!.get('redirect_uri')).toBe(REDIRECT);
    expect(forms[0]!.get('client_secret')).toBe('SECRET');
    expect(deps.cancel).toHaveBeenCalledWith(PORT);
    expect(unlisten).toHaveBeenCalled();
  });

  test('a redirect failing the CSRF check rejects and still cancels the port', async () => {
    const { deps } = makeDeps(() => [`${REDIRECT}/?code=CODE&state=forged`]);
    const { fetchFn } = tokenFetch();
    await expect(runLoopbackOAuth(CONFIG, 'SECRET', fetchFn, deps)).rejects.toThrow(
      /state mismatch/,
    );
    expect(fetchFn).not.toHaveBeenCalled();
    expect(deps.cancel).toHaveBeenCalledWith(PORT);
  });

  test('rejects at the deadline when no redirect arrives and cancels the port', async () => {
    const { deps, unlisten } = makeDeps(() => [], { deadlineMs: 5 });
    await expect(runLoopbackOAuth(CONFIG, 'SECRET', tokenFetch().fetchFn, deps)).rejects.toThrow(
      /did not complete in time/,
    );
    expect(deps.cancel).toHaveBeenCalledWith(PORT);
    expect(unlisten).toHaveBeenCalled();
  });

  test('a failure to open the browser cancels the port', async () => {
    const { deps } = makeDeps(() => [], {
      openBrowser: vi.fn(async () => {
        throw new Error('no browser');
      }),
    });
    await expect(runLoopbackOAuth(CONFIG, 'SECRET', tokenFetch().fetchFn, deps)).rejects.toThrow(
      'no browser',
    );
    expect(deps.cancel).toHaveBeenCalledWith(PORT);
  });

  test('the production deadline is the desktop runner deadline', () => {
    expect(defaultLoopbackDeps.deadlineMs).toBe(CONNECT_DEADLINE_MS);
  });
});
