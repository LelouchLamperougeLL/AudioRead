/**
 * The settings UI's Drive Connect / Disconnect as single calls: on web the
 * full-page redirect flow, on native the shared Google connection
 * ({@link runGoogleConnect} / {@link disconnectGoogle}).
 */
import { isWebAppPlatform } from '@/services/environment';
import { resetFileSyncProviderCache } from '@/services/sync/file/providerRegistry';
import { getGoogleWebClientId } from './buildGoogleDriveProvider';
import { beginWebDriveRedirect, webDriveRedirectUri } from './auth/webRedirectFlow';
import { clearWebDriveToken } from './auth/webTokenStore';
import {
  disconnectGoogle,
  DRIVE_FILE,
  runGoogleConnect,
  type GoogleConnectResult,
} from './googleConnection';

/**
 * Run the platform Drive sign-in for sync. Without an email, the built-in
 * client connects for sync only (drive.file).
 */
export const runGoogleDriveConnect = async (email?: string): Promise<GoogleConnectResult> => {
  // The memoised provider holds the previous connection's auth (and its
  // path->id cache, which is account-scoped under drive.file); a (re)connect
  // must not keep serving it.
  resetFileSyncProviderCache();
  // Web: full-page redirect to Google (the popup/GIS path is broken by the
  // app's COOP). This navigates away and never resolves — the token returns to
  // the /gdrive-callback route, which finalizes the connection and routes back.
  if (isWebAppPlatform()) {
    const webClientId = getGoogleWebClientId();
    if (!webClientId) {
      throw new Error('Google Drive is not configured for the web build');
    }
    beginWebDriveRedirect({
      clientId: webClientId,
      scope: DRIVE_FILE,
      redirectUri: webDriveRedirectUri(),
      returnPath: window.location.pathname + window.location.search,
    });
    return new Promise<GoogleConnectResult>(() => {});
  }
  return runGoogleConnect({ intent: 'sync', email });
};

/** Forget the stored Drive token (the settings flag is cleared by the caller). */
export const runGoogleDriveDisconnect = async (): Promise<void> => {
  resetFileSyncProviderCache();
  if (isWebAppPlatform()) {
    clearWebDriveToken();
    return;
  }
  await disconnectGoogle();
};
