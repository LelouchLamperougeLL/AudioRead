/** Google Drive's slot in the shared keychain token store. */
import {
  createKeychainTokenPersistence,
  type TokenPersistence,
} from '@/services/sync/providers/oauth/keychainTokenStore';
import { clearSecureItem, getSecureItem, setSecureItem } from '@/utils/bridge';

export type { TokenPersistence };
export const DRIVE_TOKEN_KEY = 'gdrive_token_set';
export const DRIVE_CLIENT_META_KEY = 'gdrive_client_meta';

export interface DriveClientMeta {
  clientId: string;
  clientSecret?: string;
}

export const createDriveTokenPersistence = (): Promise<TokenPersistence | null> =>
  createKeychainTokenPersistence(DRIVE_TOKEN_KEY, 'Google Drive');

export const loadDriveClientMeta = async (): Promise<DriveClientMeta | null> => {
  try {
    const res = await getSecureItem({ key: DRIVE_CLIENT_META_KEY });
    if (res.error || !res.value) return null;
    const parsed = JSON.parse(res.value) as Partial<DriveClientMeta>;
    if (!parsed.clientId?.trim()) return null;
    return {
      clientId: parsed.clientId.trim(),
      ...(parsed.clientSecret?.trim() ? { clientSecret: parsed.clientSecret.trim() } : {}),
    };
  } catch {
    return null;
  }
};

export const saveDriveClientMeta = async (meta: DriveClientMeta): Promise<void> => {
  try {
    await setSecureItem({ key: DRIVE_CLIENT_META_KEY, value: JSON.stringify(meta) });
  } catch (err) {
    console.warn('[gdrive] Failed saving client metadata:', err);
  }
};

export const clearDriveClientMeta = async (): Promise<void> => {
  try {
    await clearSecureItem({ key: DRIVE_CLIENT_META_KEY });
  } catch {
    // Best-effort clear.
  }
};
