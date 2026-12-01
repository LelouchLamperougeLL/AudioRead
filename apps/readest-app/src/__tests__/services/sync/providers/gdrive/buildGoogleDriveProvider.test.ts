// @vitest-environment node
import { afterEach, describe, expect, test, vi } from 'vitest';

vi.mock('@tauri-apps/plugin-http', () => ({ fetch: vi.fn() }));
vi.mock('@/services/environment', () => ({
  isTauriAppPlatform: vi.fn(),
  isWebAppPlatform: vi.fn(),
}));
vi.mock('@/utils/bridge', () => ({
  isSyncKeychainAvailable: vi.fn(),
  getSecureItem: vi.fn(),
  setSecureItem: vi.fn(),
  clearSecureItem: vi.fn(),
}));

import { isTauriAppPlatform, isWebAppPlatform } from '@/services/environment';
import { isSyncKeychainAvailable } from '@/utils/bridge';
import {
  buildGoogleDriveProvider,
  getGoogleClientId,
  getGoogleWebClientId,
} from '@/services/sync/providers/gdrive/buildGoogleDriveProvider';

const CLIENT_ID = 'cid.apps.googleusercontent.com';

afterEach(() => {
  vi.unstubAllEnvs();
  vi.clearAllMocks();
});

describe('buildGoogleDriveProvider', () => {
  test('AudioRead: no client id and no provider when the env variable is unset', async () => {
    vi.stubEnv('NEXT_PUBLIC_GOOGLE_CLIENT_ID', '');
    // No fallback to Readest's Google project.
    expect(getGoogleClientId()).toBeUndefined();
    vi.mocked(isTauriAppPlatform).mockReturnValue(true);
    vi.mocked(isSyncKeychainAvailable).mockResolvedValue({ available: true });
    expect(await buildGoogleDriveProvider()).toBeNull();
  });

  test('the env variable supplies the client id', () => {
    vi.stubEnv('NEXT_PUBLIC_GOOGLE_CLIENT_ID', 'forked.apps.googleusercontent.com');
    expect(getGoogleClientId()).toBe('forked.apps.googleusercontent.com');
  });

  test('returns null off-Tauri (no secure token storage for the refresh token)', async () => {
    vi.stubEnv('NEXT_PUBLIC_GOOGLE_CLIENT_ID', CLIENT_ID);
    vi.mocked(isTauriAppPlatform).mockReturnValue(false);
    expect(await buildGoogleDriveProvider()).toBeNull();
    expect(isSyncKeychainAvailable).not.toHaveBeenCalled();
  });

  test('returns null when the keychain is unavailable', async () => {
    vi.stubEnv('NEXT_PUBLIC_GOOGLE_CLIENT_ID', CLIENT_ID);
    vi.mocked(isTauriAppPlatform).mockReturnValue(true);
    vi.mocked(isSyncKeychainAvailable).mockResolvedValue({ available: false });
    expect(await buildGoogleDriveProvider()).toBeNull();
  });

  test('builds a provider when client id + keychain are available', async () => {
    vi.stubEnv('NEXT_PUBLIC_GOOGLE_CLIENT_ID', CLIENT_ID);
    vi.mocked(isTauriAppPlatform).mockReturnValue(true);
    vi.mocked(isSyncKeychainAvailable).mockResolvedValue({ available: true });
    const provider = await buildGoogleDriveProvider();
    expect(provider).not.toBeNull();
    expect(provider?.rootPath).toBe('/');
  });

  test('web: no web client id and no provider when the env variable is unset', async () => {
    vi.stubEnv('NEXT_PUBLIC_GOOGLE_WEB_CLIENT_ID', '');
    vi.mocked(isWebAppPlatform).mockReturnValue(true);
    expect(getGoogleWebClientId()).toBeUndefined();
    expect(await buildGoogleDriveProvider()).toBeNull();
    // The web path never touches the keychain.
    expect(isSyncKeychainAvailable).not.toHaveBeenCalled();
  });

  test('web: the env variable supplies the web client id', async () => {
    vi.stubEnv('NEXT_PUBLIC_GOOGLE_WEB_CLIENT_ID', 'forked-web.apps.googleusercontent.com');
    vi.mocked(isWebAppPlatform).mockReturnValue(true);
    expect(getGoogleWebClientId()).toBe('forked-web.apps.googleusercontent.com');
    const provider = await buildGoogleDriveProvider();
    expect(provider).not.toBeNull();
    expect(provider?.rootPath).toBe('/');
    expect(isSyncKeychainAvailable).not.toHaveBeenCalled();
  });
});

describe('buildGoogleDriveProvider: stored grant', () => {
  test('null when the stored scopes are known and lack drive.file', async () => {
    const { getSecureItem } = await import('@/utils/bridge');
    vi.stubEnv('NEXT_PUBLIC_GOOGLE_CLIENT_ID', CLIENT_ID);
    vi.mocked(isWebAppPlatform).mockReturnValue(false);
    vi.mocked(isTauriAppPlatform).mockReturnValue(true);
    vi.mocked(isSyncKeychainAvailable).mockResolvedValue({ available: true });
    const stored = (scope: string) => ({ value: JSON.stringify({ refreshToken: 'RT', scope }) });

    vi.mocked(getSecureItem).mockResolvedValue(
      stored('https://www.googleapis.com/auth/drive.readonly openid email'),
    );
    expect(await buildGoogleDriveProvider()).toBeNull();

    vi.mocked(getSecureItem).mockResolvedValue(
      stored('https://www.googleapis.com/auth/drive.file'),
    );
    expect(await buildGoogleDriveProvider()).not.toBeNull();
  });

  test('a custom-client token keeps sync available in a build without the built-in client', async () => {
    const { getSecureItem } = await import('@/utils/bridge');
    vi.stubEnv('NEXT_PUBLIC_GOOGLE_CLIENT_ID', '');
    vi.mocked(isWebAppPlatform).mockReturnValue(false);
    vi.mocked(isTauriAppPlatform).mockReturnValue(true);
    vi.mocked(isSyncKeychainAvailable).mockResolvedValue({ available: true });
    vi.mocked(getSecureItem).mockResolvedValue({
      value: JSON.stringify({ refreshToken: 'RT', clientId: 'custom.apps.googleusercontent.com' }),
    });
    expect(await buildGoogleDriveProvider()).not.toBeNull();
  });
});
