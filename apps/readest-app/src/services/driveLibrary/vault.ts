/**
 * The Vault check: can the signed-in account reach the shared Vault folder, and
 * which of its folders is the library root? The Vault folder (or a shortcut to
 * it) holds a folder named `Audiobooks` (or a shortcut to one); that folder is
 * the library root the scanner walks.
 */
import { DriveApiError, type DriveApi } from './driveApi';
import { effectiveId, isDriveFolder } from './types';

export interface VaultLibraryRoot {
  folderId: string;
  folderName: string;
}

export type VaultCheckResult =
  | { ok: true; libraryRoot: VaultLibraryRoot }
  | { ok: false; reason: 'not-configured' | 'unreachable' | 'no-audiobooks' };

const LIBRARY_FOLDER_NAME = 'audiobooks';

/** The Vault folder id compiled into this build, if any. */
export const getDefaultVaultFolderId = (): string | undefined =>
  process.env['NEXT_PUBLIC_DEFAULT_VAULT_FOLDER_ID'] || undefined;

export const checkVaultAccess = async (
  api: Pick<DriveApi, 'getFile' | 'listChildren'>,
  vaultFolderId: string | undefined,
): Promise<VaultCheckResult> => {
  const id = vaultFolderId?.trim();
  if (!id) return { ok: false, reason: 'not-configured' };
  try {
    const root = await api.getFile(id);
    // A shortcut root counts only when it targets a folder.
    if (!isDriveFolder(root)) return { ok: false, reason: 'unreachable' };
    const children = await api.listChildren(effectiveId(root));
    const library = children.find(
      (file) => isDriveFolder(file) && file.name.trim().toLowerCase() === LIBRARY_FOLDER_NAME,
    );
    if (!library) return { ok: false, reason: 'no-audiobooks' };
    return { ok: true, libraryRoot: { folderId: effectiveId(library), folderName: library.name } };
  } catch (e) {
    // A rate limit is temporary: rethrow it so the caller keeps the grant (VAULT-16).
    if (e instanceof DriveApiError && !e.rateLimited && (e.status === 403 || e.status === 404)) {
      return { ok: false, reason: 'unreachable' };
    }
    throw e;
  }
};
