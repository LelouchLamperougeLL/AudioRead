import { fetch as tauriFetch } from '@tauri-apps/plugin-http';
import { isTauriAppPlatform } from '@/services/environment';
import { getGoogleAuth } from '@/services/sync/providers/gdrive/googleConnection';
import { DriveApi, type DriveApiDeps } from './driveApi';

/** A Drive request starts only with a token that stays valid at least this long. */
const MIN_TOKEN_VALIDITY_MS = 60_000;

/** A DriveApi over the one shared Google token (native fetch on Tauri, bypassing the WebView CSP). */
export const createDriveApi = (): DriveApi =>
  new DriveApi({
    fetchFn: (isTauriAppPlatform()
      ? tauriFetch
      : globalThis.fetch.bind(globalThis)) as unknown as DriveApiDeps['fetchFn'],
    getAccessToken: (opts) =>
      getGoogleAuth().getAccessToken(
        opts?.forceRefresh ? Number.POSITIVE_INFINITY : MIN_TOKEN_VALIDITY_MS,
      ),
  });
