/**
 * Assemble a ready-to-use Google Drive {@link FileSyncProvider}: on native, the
 * shared Google token source ({@link getGoogleAuth}) over the keychain and a
 * CSP-bypassing native `fetch`; on web, the redirect-flow token.
 *
 * Returns `null` when Drive sync cannot run here — no client that can refresh
 * the token, no secure token storage (a Tauri keychain that failed to probe),
 * or a stored grant known to lack drive.file. Callers treat `null` as "this
 * backend is unavailable" rather than surfacing a half-built provider that
 * would fail on first use.
 */
import { fetch as tauriFetch } from '@tauri-apps/plugin-http';
import { isTauriAppPlatform, isWebAppPlatform } from '@/services/environment';
import type { FileSyncProvider } from '@/services/sync/file/provider';
import { createGoogleDriveProvider, type FetchFn } from './GoogleDriveProvider';
import { WebDriveAuth } from './WebDriveAuth';
import { createDriveTokenPersistence } from './driveTokenStore';
import {
  DRIVE_FILE,
  getGoogleAuth,
  getGoogleClientId,
  parseGrantedScopes,
} from './googleConnection';

export { getGoogleClientId };

/**
 * Web-type Google OAuth client id for the browser GIS flow, via
 * `NEXT_PUBLIC_GOOGLE_WEB_CLIENT_ID`. No Readest fallback.
 */
export const getGoogleWebClientId = (): string | undefined =>
  process.env['NEXT_PUBLIC_GOOGLE_WEB_CLIENT_ID'] || undefined;

/** Native `fetch` bypasses the WebView CSP for the googleapis.com hosts. */
const resolveFetch = (): FetchFn =>
  (isTauriAppPlatform() ? tauriFetch : globalThis.fetch) as unknown as FetchFn;

export const buildGoogleDriveProvider = async (): Promise<FileSyncProvider | null> => {
  // Web: token from the full-page redirect flow, kept in sessionStorage, read by
  // WebDriveAuth. Buffered I/O (createGoogleDriveProvider omits the Tauri-only
  // streaming methods off-Tauri); the Drive REST API is CORS-enabled so plain
  // fetch works. No keychain.
  if (isWebAppPlatform()) {
    if (!getGoogleWebClientId()) return null;
    // Bind to the global so `this.fetchFn(...)` inside the provider doesn't call
    // window.fetch with the wrong receiver ("Illegal invocation").
    const fetchFn = globalThis.fetch.bind(globalThis) as unknown as FetchFn;
    return createGoogleDriveProvider(new WebDriveAuth(fetchFn), fetchFn);
  }

  // No ephemeral fallback for the refresh token: if secure storage is missing,
  // Drive is simply not available here.
  const persistence = await createDriveTokenPersistence();
  if (!persistence) return null;

  const stored = await persistence.load();
  // A token stored without a client id was issued by the built-in client.
  if (!stored?.clientId && !getGoogleClientId()) return null;
  // A library-only grant (drive.file unticked) cannot sync.
  if (stored?.scope && !parseGrantedScopes(stored.scope).has(DRIVE_FILE)) return null;

  return createGoogleDriveProvider(getGoogleAuth(), resolveFetch());
};
