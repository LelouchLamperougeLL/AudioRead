/**
 * Desktop loopback wiring of the OAuth authorization-code + PKCE flow, for a
 * user's own Desktop-type Google client (which has a client secret and accepts
 * any `http://127.0.0.1:<port>` redirect).
 *
 * `@fabianlars/tauri-plugin-oauth` serves a one-shot HTTP server bound to
 * 127.0.0.1 on a free port and reports the URL the browser landed on. Any local
 * process can hit that port, so the redirect still goes through `runOAuthFlow`'s
 * target and `state` (CSRF) checks. The port is closed on every outcome.
 */
import { cancel, onUrl, start } from '@fabianlars/tauri-plugin-oauth';
import { openUrl } from '@tauri-apps/plugin-opener';
import { CONNECT_DEADLINE_MS } from './oauthDesktop';
import { runOAuthFlow, type OAuthClientConfig } from './oauthFlow';
import { createPkcePair } from './pkce';
import { exchangeCode, type FetchFn, type TokenSet } from './tokenEndpoint';

export interface LoopbackDeps {
  /** Start the loopback server; resolves with its port. */
  start: () => Promise<number>;
  /** Stop the server on `port`. */
  cancel: (port: number) => Promise<void>;
  /** Subscribe to the URLs the server receives; resolves with an unlisten function. */
  onUrl: (handler: (url: string) => void) => Promise<() => void>;
  /** Open the consent URL in the default browser. */
  openBrowser: (url: string) => Promise<void>;
  /** Hard deadline after which an unfinished sign-in rejects. */
  deadlineMs: number;
}

export const defaultLoopbackDeps: LoopbackDeps = {
  start: () => start(),
  cancel,
  onUrl,
  openBrowser: (url) => openUrl(url),
  deadlineMs: CONNECT_DEADLINE_MS,
};

/**
 * Capture the first URL under `redirectUri`, or reject at the deadline. `dispose`
 * tears the listener and timer down when the flow ends early.
 */
const captureRedirect = (redirectUri: string, deps: LoopbackDeps) => {
  let settled = false;
  let unlisten: (() => void) | undefined;
  let timer: ReturnType<typeof setTimeout> | undefined;
  let finish!: (outcome: { url: string } | { error: Error }) => void;
  const redirect = new Promise<string>((resolve, reject) => {
    finish = (outcome) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      unlisten?.();
      if ('url' in outcome) resolve(outcome.url);
      else reject(outcome.error);
    };
  });
  // A capture abandoned by an early failure must not surface as an unhandled rejection.
  redirect.catch(() => {});
  timer = setTimeout(
    () => finish({ error: new Error('Google sign-in did not complete in time') }),
    deps.deadlineMs,
  );
  deps
    .onUrl((url) => {
      if (url.startsWith(`${redirectUri}/`)) finish({ url });
    })
    .then((dispose) => {
      unlisten = dispose;
      if (settled) dispose();
    })
    .catch((error: unknown) =>
      finish({ error: error instanceof Error ? error : new Error(String(error)) }),
    );
  return { redirect, dispose: () => finish({ error: new Error('Google sign-in ended') }) };
};

/**
 * Run the loopback flow with a Desktop-type client and return its tokens. The
 * client secret goes into the code exchange.
 */
export const runLoopbackOAuth = async (
  config: OAuthClientConfig,
  clientSecret: string,
  fetchFn: FetchFn,
  deps: LoopbackDeps = defaultLoopbackDeps,
): Promise<TokenSet> => {
  const port = await deps.start();
  const redirectUri = `http://127.0.0.1:${port}`;
  const capture = captureRedirect(redirectUri, deps);
  try {
    return await runOAuthFlow(config.scope, {
      createPkcePair,
      newState: () => crypto.randomUUID(),
      clientId: config.clientId,
      openUrl: deps.openBrowser,
      awaitRedirect: () => capture.redirect,
      redirectUri,
      authEndpoint: config.authEndpoint,
      authParams: config.authParams,
      exchange: ({ code, verifier, redirectUri: uri }) =>
        exchangeCode(
          {
            code,
            verifier,
            clientId: config.clientId,
            clientSecret,
            redirectUri: uri,
            tokenEndpoint: config.tokenEndpoint,
          },
          fetchFn,
        ),
    });
  } finally {
    capture.dispose();
    await deps.cancel(port).catch(() => {});
  }
};
