/**
 * The Drive library on the bookshelf: scan the library folder, turn each Drive
 * book into a GDRIVE stub record (grouped by series, cover cached), and keep
 * the scan cache the edition picker reads.
 *
 * CONTRACT STUB written by the lead: the integration engineer implements the
 * bodies; the signatures and outcomes are what the UI calls.
 */
import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';
import type { DriveScanResult } from './types';

export type DriveSyncOutcome =
  | { status: 'ok'; books: number; hadErrors: boolean }
  /** No Google token on this device. */
  | { status: 'not-connected' }
  /** The token lacks drive.readonly (the user unticked it). */
  | { status: 'needs-drive-access' }
  /** Built-in client and the account is no longer on this build's allowlist; the Drive shelf was removed. */
  | { status: 'not-member' }
  /** Connected, but no library folder is set (custom client without a reachable Vault). */
  | { status: 'no-folder' }
  | { status: 'error'; message: string };

export interface ApplyDriveScanResult {
  books: Book[];
  /** Stub hashes whose cover still has to be fetched. */
  coversNeeded: string[];
}

/** Pure: apply a scan to the library rows (create, update, tombstone stubs). */
export const applyDriveScan = (
  _scan: DriveScanResult,
  _books: Book[],
  _now: number,
): ApplyDriveScanResult => {
  throw new Error('applyDriveScan: not implemented');
};

/**
 * Scan the library folder and update the shelf, covers and scan cache.
 * Single-flight; updates useDriveLibraryStore while it runs. `force` skips the
 * auto-rescan throttle.
 */
export const syncDriveLibrary = async (
  _appService: AppService,
  _opts?: { force?: boolean },
): Promise<DriveSyncOutcome> => {
  throw new Error('syncDriveLibrary: not implemented');
};

/**
 * Mirror each Drive book's last-used edition (a copy's reading progress and
 * status, or an audio position) onto its stub, so the shelf shows it. The
 * library page calls it when it loads.
 */
export const mirrorDriveProgress = async (_appService: AppService): Promise<void> => {
  throw new Error('mirrorDriveProgress: not implemented');
};

/** Remove every Drive stub and copy (records and files) and the scan cache. */
export const removeDriveLibrary = async (_appService: AppService): Promise<void> => {
  throw new Error('removeDriveLibrary: not implemented');
};
