// @vitest-environment node
import { describe, expect, test, vi } from 'vitest';
import { DriveApiError } from '@/services/driveLibrary/driveApi';
import { checkVaultAccess } from '@/services/driveLibrary/vault';
import {
  DRIVE_FOLDER_MIME,
  DRIVE_SHORTCUT_MIME,
  type DriveFile,
} from '@/services/driveLibrary/types';

const folder = (id: string, name: string): DriveFile => ({ id, name, mimeType: DRIVE_FOLDER_MIME });
const shortcut = (
  id: string,
  name: string,
  targetId: string,
  targetMimeType = DRIVE_FOLDER_MIME,
) => ({
  id,
  name,
  mimeType: DRIVE_SHORTCUT_MIME,
  shortcutDetails: { targetId, targetMimeType },
});

/** A fake Drive: files by id, children by parent id, and an HTTP status to throw per id. */
const fakeApi = (
  files: Record<string, DriveFile>,
  children: Record<string, DriveFile[]>,
  failures: Record<string, number> = {},
) => ({
  getFile: vi.fn(async (id: string) => {
    if (failures[id]) throw new DriveApiError(failures[id], 'failed');
    if (!files[id]) throw new DriveApiError(404, 'not found');
    return files[id];
  }),
  listChildren: vi.fn(async (id: string) => {
    if (failures[id]) throw new DriveApiError(failures[id], 'failed');
    return children[id] ?? [];
  }),
});

describe('checkVaultAccess', () => {
  test('a folder root: its Audiobooks child folder is the library root', async () => {
    const api = fakeApi(
      { VAULT: folder('VAULT', 'The Vault') },
      { VAULT: [folder('MAPS', 'Maps'), folder('AB', ' audioBOOKS ')] },
    );
    expect(await checkVaultAccess(api, 'VAULT')).toEqual({
      ok: true,
      libraryRoot: { folderId: 'AB', folderName: ' audioBOOKS ' },
    });
    expect(api.listChildren).toHaveBeenCalledWith('VAULT');
  });

  test('a shortcut root resolves to the folder it targets', async () => {
    const api = fakeApi(
      { SC: shortcut('SC', 'The Vault', 'TARGET') },
      { TARGET: [folder('AB', 'Audiobooks')] },
    );
    expect(await checkVaultAccess(api, 'SC')).toEqual({
      ok: true,
      libraryRoot: { folderId: 'AB', folderName: 'Audiobooks' },
    });
    expect(api.listChildren).toHaveBeenCalledWith('TARGET');
  });

  test('a shortcut root that targets a file is unreachable', async () => {
    const api = fakeApi({ SC: shortcut('SC', 'The Vault', 'FILE', 'application/pdf') }, {});
    expect(await checkVaultAccess(api, 'SC')).toEqual({ ok: false, reason: 'unreachable' });
    expect(api.listChildren).not.toHaveBeenCalled();
  });

  test('Audiobooks as a folder shortcut: the library root is the shortcut target', async () => {
    const api = fakeApi(
      { VAULT: folder('VAULT', 'The Vault') },
      { VAULT: [shortcut('SC', 'Audiobooks', 'REAL-AB')] },
    );
    expect(await checkVaultAccess(api, 'VAULT')).toEqual({
      ok: true,
      libraryRoot: { folderId: 'REAL-AB', folderName: 'Audiobooks' },
    });
  });

  test('no Audiobooks folder (a file of that name does not count) → no-audiobooks', async () => {
    const api = fakeApi(
      { VAULT: folder('VAULT', 'The Vault') },
      {
        VAULT: [
          folder('X', 'Audiobooks old'),
          { id: 'F', name: 'Audiobooks', mimeType: 'text/plain' },
          shortcut('S', 'Audiobooks', 'DOC', 'application/pdf'),
        ],
      },
    );
    expect(await checkVaultAccess(api, 'VAULT')).toEqual({ ok: false, reason: 'no-audiobooks' });
  });

  test.each([404, 403])('HTTP %i on the root or its listing → unreachable', async (status) => {
    expect(await checkVaultAccess(fakeApi({}, {}, { VAULT: status }), 'VAULT')).toEqual({
      ok: false,
      reason: 'unreachable',
    });
    const listingFails = fakeApi({ SC: shortcut('SC', 'V', 'T') }, {}, { T: status });
    expect(await checkVaultAccess(listingFails, 'SC')).toEqual({
      ok: false,
      reason: 'unreachable',
    });
  });

  test('a rate-limited 403 is rethrown, not reported as unreachable', async () => {
    const limited = new DriveApiError(403, 'Drive list failed (403)', { rateLimited: true });
    const api = {
      getFile: vi.fn(async () => folder('VAULT', 'The Vault')),
      listChildren: vi.fn(async () => {
        throw limited;
      }),
    };
    await expect(checkVaultAccess(api, 'VAULT')).rejects.toBe(limited);
  });

  test('a plain 403 is still unreachable', async () => {
    const api = {
      getFile: vi.fn(async () => folder('VAULT', 'The Vault')),
      listChildren: vi.fn(async () => {
        throw new DriveApiError(403, 'Drive list failed (403)', { rateLimited: false });
      }),
    };
    expect(await checkVaultAccess(api, 'VAULT')).toEqual({ ok: false, reason: 'unreachable' });
  });

  test.each([undefined, '', '   '])('vault id %j → not-configured, no Drive call', async (id) => {
    const api = fakeApi({}, {});
    expect(await checkVaultAccess(api, id)).toEqual({ ok: false, reason: 'not-configured' });
    expect(api.getFile).not.toHaveBeenCalled();
  });

  test('other failures (e.g. a 500 after retries, a network error) propagate', async () => {
    await expect(checkVaultAccess(fakeApi({}, {}, { VAULT: 500 }), 'VAULT')).rejects.toThrow(
      DriveApiError,
    );
  });
});
