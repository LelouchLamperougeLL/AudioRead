/**
 * Drive's changes list: tells an automatic start whether the library changed since the last
 * full scan. It only decides whether that scan runs; it never edits the shelf or the cache.
 */
import type { DriveApi } from './driveApi';
import { readJsonFile, writeJsonFile } from './jsonFile';
import type { TextStore } from './scanCache';
import type { DriveChange, DriveChangesFile, DriveWatchSet } from './types';

/** In DRIVE_LIBRARY_BASE_DIR. */
export const DRIVE_CHANGES_PATH = 'drive-library/changes.json';
/**
 * Whether an account that doesn't own the library folder may trust the list. Off: nobody has
 * checked that Drive reports changes in a folder that was only shared with the account.
 */
export const CHANGES_FOR_MEMBERS = false;
/** A full scan runs at least this often, whatever the changes list says. */
export const FULL_SCAN_MAX_AGE_MS = 24 * 60 * 60 * 1000;
/** Raise it whenever the scanner's output, or how `applyDriveScan` builds the shelf, changes. */
export const DRIVE_SCANNER_VERSION = 1;

const MAX_PAGES = 10;

/** The file, or null when it is missing, unreadable JSON or another version. */
export const loadDriveChanges = (store: TextStore): Promise<DriveChangesFile | null> =>
  readJsonFile(
    store,
    DRIVE_CHANGES_PATH,
    (v): v is DriveChangesFile => (v as DriveChangesFile | null)?.version === 1,
  );

export const saveDriveChanges = (store: TextStore, file: DriveChangesFile): Promise<void> =>
  writeJsonFile(store, DRIVE_CHANGES_PATH, file);

/** Whether a change can affect what the scan saw; anything else is ignored. */
export const isRelevantChange = (change: DriveChange, watch: DriveWatchSet): boolean => {
  const seen = (id: string | undefined) => id !== undefined && Object.hasOwn(watch.items, id);
  return (
    seen(change.fileId) ||
    !!change.file?.parents?.some((id) => watch.folders.includes(id)) ||
    seen(change.file?.shortcutDetails?.targetId) ||
    (change.changeType === 'drive' && !!change.removed)
  );
};

export type ChangeCheck = { kind: 'unchanged'; token: string } | { kind: 'changed' };

/** Pages through the changes since `token`. Any request failure rejects. */
export const checkDriveChanges = async (
  api: Pick<DriveApi, 'listChanges'>,
  token: string,
  watch: DriveWatchSet,
): Promise<ChangeCheck> => {
  let pageToken = token;
  for (let page = 0; page < MAX_PAGES; page++) {
    const { changes, nextPageToken, newStartPageToken } = await api.listChanges(pageToken);
    if (changes.some((change) => isRelevantChange(change, watch))) return { kind: 'changed' };
    if (!nextPageToken) {
      // Without a token to go on from, the next check would have nothing to ask about.
      return newStartPageToken
        ? { kind: 'unchanged', token: newStartPageToken }
        : { kind: 'changed' };
    }
    pageToken = nextPageToken;
  }
  return { kind: 'changed' };
};

/** The same folders, items, stamps and owner, in any order. */
export const sameWatchSet = (a: DriveWatchSet, b: DriveWatchSet): boolean => {
  const foldersA = new Set(a.folders);
  const foldersB = new Set(b.folders);
  const itemsA = Object.entries(a.items);
  return (
    a.rootOwnedByMe === b.rootOwnedByMe &&
    foldersA.size === foldersB.size &&
    [...foldersA].every((id) => foldersB.has(id)) &&
    itemsA.length === Object.keys(b.items).length &&
    itemsA.every(([id, stamp]) => b.items[id] === stamp)
  );
};

/** Every folder and item of both sets, with `a`'s `rootOwnedByMe`. */
export const mergeWatchSets = (a: DriveWatchSet, b: DriveWatchSet): DriveWatchSet => ({
  folders: [...new Set([...a.folders, ...b.folders])],
  items: { ...a.items, ...b.items },
  rootOwnedByMe: a.rootOwnedByMe,
});
