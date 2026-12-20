/**
 * The Drive library on the bookshelf: scan the library folder, turn each Drive
 * book into a GDRIVE stub record (grouped by series, cover cached), and keep
 * the scan cache the edition picker reads.
 */
import { fetch as tauriFetch } from '@tauri-apps/plugin-http';
import type { BookMetadata } from '@/libs/document';
import envConfig, { isTauriAppPlatform } from '@/services/environment';
import {
  getGoogleConnectionState,
  isVaultMembershipCurrent,
  saveGoogleDriveSettings,
} from '@/services/sync/providers/gdrive/googleConnection';
import { ttsSessionManager } from '@/services/tts/TTSSessionManager';
import { useDriveLibraryStore } from '@/store/driveLibraryStore';
import { useLibraryStore } from '@/store/libraryStore';
import { useSettingsStore } from '@/store/settingsStore';
import type { Book } from '@/types/book';
import type { GoogleDriveSettings } from '@/types/settings';
import type { AppService, SaveLibraryBooksOptions } from '@/types/system';
import { getCoverFilename, getDir } from '@/utils/book';
import {
  driveBookHash,
  driveCopyHash,
  isDriveBook,
  isDriveRecord,
  makeDriveBookFilePath,
  parseDriveBookFilePath,
} from '@/utils/drive';
import { md5Fingerprint } from '@/utils/md5';
import {
  CHANGES_FOR_MEMBERS,
  type ChangeCheck,
  checkDriveChanges,
  DRIVE_CHANGES_PATH,
  DRIVE_SCANNER_VERSION,
  FULL_SCAN_MAX_AGE_MS,
  loadDriveChanges,
  mergeWatchSets,
  sameWatchSet,
  saveDriveChanges,
} from './changes';
import { createDriveApi } from './client';
import { loggableError, type DriveApi } from './driveApi';
import { classifyDriveError, type DriveErrorKind } from './errors';
import { displayName } from './metadata';
import { extractCoverArt, looksLikeValidImage, upgradeDriveThumbnailUrl } from './mp4';
import {
  appTextStore,
  DRIVE_LIBRARY_BASE_DIR,
  loadScanCache,
  mp4StampFor,
  SCAN_CACHE_PATH,
  saveScanCache,
} from './scanCache';
import { scanDriveLibrary } from './scanner';
import { DRIVE_STATE_PATH, loadDriveBookStates } from './state';
import type { DriveBook, DriveChangesFile, DriveScanCache, DriveScanResult } from './types';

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
  /** The user cancelled, or the library was hidden or removed, mid-scan; nothing to report. */
  | { status: 'cancelled' }
  /** The Google grant is dead; the user has to reconnect. */
  | { status: 'needs-reconnect' }
  | { status: 'error'; kind: DriveErrorKind };

export interface ApplyDriveScanResult {
  books: Book[];
  /** Stub hashes whose cover still has to be fetched. */
  coversNeeded: string[];
  /** The groupName this scan derived per book folder (scan cache `appliedGroups`). */
  appliedGroups: Record<string, string>;
  /** Stub hashes tombstoned by a scan (scan cache `scanTombstones`). */
  scanTombstones: string[];
}

// Automatic scans: one at every app start, then at most every 30 minutes (OWNER-1).
const AUTO_RESCAN_MS = 30 * 60 * 1000;
let launchScanDone = false;
/** When the last scan of a folder started, whatever came of it. Kept in memory only. */
let lastAttempt: { folderId: string; at: number } | null = null;
/** Tests only. */
export const _resetDriveLaunchScan = (): void => {
  launchScanDone = false;
  lastAttempt = null;
};
const COVER_SIZE_PX = 800;
const COVER_CONCURRENCY = 4;

/** Nested group path of the series folders; a "/" inside a title never adds a level. */
const seriesGroupName = (seriesPath: string[]): string =>
  seriesPath.map((segment) => displayName(segment).replace(/\//g, '∕')).join('/');

/** The M4B whose embedded art is the cover of a book without a cover image. */
const coverTrack = (book: DriveBook) =>
  book.audio.find((edition) => edition.type === 'single')?.tracks[0];

/** The version of the Drive file a book's cover comes from; null when it has no cover source. */
const coverStampFor = (book: DriveBook): string | null => {
  if (book.cover) {
    const { fileId, modifiedTime, md5Checksum } = book.cover;
    return `cover:${fileId}|${modifiedTime ?? ''}|${md5Checksum ?? ''}`;
  }
  const track = coverTrack(book);
  return track ? `m4b:${track.fileId}|${mp4StampFor(track)}` : null;
};

const sameValue = (a: unknown, b: unknown): boolean => JSON.stringify(a) === JSON.stringify(b);

/** Pure: a book whose Sync folder couldn't be listed keeps the last scan's sync files. */
export const keepPreviousSyncFiles = (
  scan: DriveScanResult,
  prev: DriveScanCache | null,
): DriveScanResult => {
  const previous = new Map(prev?.scan.books.map((b) => [b.folderId, b.syncFiles]));
  return {
    ...scan,
    books: scan.books.map((b) =>
      b.syncListingFailed ? { ...b, syncFiles: previous.get(b.folderId) ?? [] } : b,
    ),
  };
};

/**
 * Pure: apply a scan to the library rows (create, update, tombstone stubs).
 * `prev` is the last scan cache: its appliedGroups keep a manual regroup until
 * the Drive series path changes, its scanTombstones are the only tombstones a
 * scan may revive, its books give a vanished stub's ancestry, and its
 * coverStamps tell which covers changed.
 */
export const applyDriveScan = (
  scan: DriveScanResult,
  books: Book[],
  now: number,
  prev?: DriveScanCache | null,
): ApplyDriveScanResult => {
  const next = new Map(books.map((book) => [book.hash, book]));
  const revivable = new Set(prev?.scanTombstones ?? []);
  const appliedGroups: Record<string, string> = {};
  const scanTombstones = new Set<string>();
  const coversNeeded: string[] = [];
  const seriesCounts = new Map<string, number>();

  for (const driveBook of scan.books) {
    const hash = driveBookHash(driveBook.folderId);
    const parentId = driveBook.ancestorIds.at(-1);
    const seriesIndex = parentId ? (seriesCounts.get(parentId) ?? 0) + 1 : undefined;
    if (parentId) seriesCounts.set(parentId, seriesIndex!);
    const groupName = seriesGroupName(driveBook.seriesPath);
    appliedGroups[driveBook.folderId] = groupName;

    const existing = next.get(hash);
    // R11: a stub the user deleted stays deleted.
    if (existing?.deletedAt && !revivable.has(hash)) continue;

    const title = displayName(driveBook.title);
    const author = displayName(driveBook.author ?? '');
    const series = driveBook.seriesPath.at(-1);
    const regroup = !existing || prev?.appliedGroups[driveBook.folderId] !== groupName;
    const fields = {
      format: 'GDRIVE' as const,
      filePath: makeDriveBookFilePath(driveBook.folderId),
      title,
      author,
      metadata: {
        ...existing?.metadata,
        title,
        author,
        series: series === undefined ? undefined : displayName(series),
        seriesIndex,
      } as BookMetadata,
      ...(regroup
        ? {
            groupName: groupName || undefined,
            groupId: groupName ? md5Fingerprint(groupName) : undefined,
          }
        : {}),
    };

    let stub: Book;
    if (!existing) {
      stub = { hash, createdAt: now, updatedAt: now, ...fields };
    } else if (
      existing.deletedAt ||
      Object.entries(fields).some(([key, value]) => !sameValue(existing[key as keyof Book], value))
    ) {
      stub = { ...existing, ...fields, deletedAt: null, updatedAt: now };
    } else {
      stub = existing;
    }
    next.set(hash, stub);
    // A cover the user picked (only Book Details sets coverUpdatedAt) is never replaced.
    const stamp = stub.coverUpdatedAt ? null : coverStampFor(driveBook);
    if (stamp && (!stub.coverHash || prev?.coverStamps?.[driveBook.folderId] !== stamp)) {
      coversNeeded.push(hash);
    }
  }

  const seen = new Set(scan.books.map((b) => driveBookHash(b.folderId)));
  const failed = new Set(scan.failedFolderIds);
  const previousAncestors = new Map(prev?.scan.books.map((b) => [b.folderId, b.ancestorIds]));
  for (const book of next.values()) {
    if (!isDriveBook(book) || seen.has(book.hash)) continue;
    if (book.deletedAt) {
      if (revivable.has(book.hash)) scanTombstones.add(book.hash);
      continue;
    }
    const folderId = parseDriveBookFilePath(book.filePath);
    if (!folderId) continue;
    // R2: a folder that failed to list (or sits under one) did not vanish.
    const ancestors = previousAncestors.get(folderId);
    const unreachable =
      failed.has(folderId) ||
      (ancestors ? ancestors.some((id) => failed.has(id)) : failed.size > 0);
    if (unreachable) continue;
    next.set(book.hash, { ...book, deletedAt: now, updatedAt: now });
    scanTombstones.add(book.hash);
  }

  return {
    books: Array.from(next.values()),
    coversNeeded,
    appliedGroups,
    scanTombstones: Array.from(scanTombstones),
  };
};

export const saveLibrary = async (
  appService: AppService,
  books: Book[],
  options?: SaveLibraryBooksOptions,
): Promise<void> => {
  useLibraryStore.getState().setLibrary(books);
  await appService.saveLibraryBooks(books, options);
};

const isLibraryFolder = (folderId: string): boolean =>
  useSettingsStore.getState().settings.googleDrive?.library?.folderId === folderId;

/** Saves a run's result; does nothing when the user picked another folder while it ran. */
const saveLibrarySettings = async (
  folderId: string,
  patch: Partial<NonNullable<GoogleDriveSettings['library']>>,
): Promise<void> => {
  const { settings, setSettings, saveSettings } = useSettingsStore.getState();
  const library = settings.googleDrive?.library;
  if (library?.folderId !== folderId) return;
  const next = {
    ...settings,
    googleDrive: { ...settings.googleDrive, library: { ...library, ...patch } },
  };
  setSettings(next);
  await saveSettings(envConfig, next);
};

const toArrayBuffer = (bytes: Uint8Array): ArrayBuffer =>
  bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength) as ArrayBuffer;

/** Thumbnails are served by googleusercontent.com, so they are fetched without the token. */
const fetchThumbnail = async (url: string): Promise<Uint8Array | null> => {
  const fetchFn = isTauriAppPlatform() ? tauriFetch : globalThis.fetch;
  const res = await fetchFn(url, { headers: { Accept: 'image/*' } });
  return res.ok ? new Uint8Array(await res.arrayBuffer()) : null;
};

/**
 * The thumbnail, else the cover file, else the first M4B's embedded art. A replaced cover skips
 * the thumbnail: Drive may still serve the old one. For a book with a cover image the M4B art is
 * only a stand-in, taken when the stub has no cover yet.
 */
const loadCoverBytes = async (
  api: DriveApi,
  book: DriveBook,
  replaced: boolean,
  hasCover: boolean,
): Promise<{ bytes: Uint8Array; standIn: boolean } | null> => {
  const link = replaced ? undefined : book.cover?.thumbnailLink;
  const thumbnail = upgradeDriveThumbnailUrl(link, COVER_SIZE_PX);
  if (thumbnail) {
    const bytes = await fetchThumbnail(thumbnail).catch(() => null);
    if (bytes && looksLikeValidImage(bytes)) return { bytes, standIn: false };
  }
  if (book.cover) {
    const bytes = await api.download(book.cover.fileId).catch(() => null);
    if (bytes && looksLikeValidImage(bytes)) return { bytes, standIn: false };
    if (hasCover) return null;
  }
  const m4b = coverTrack(book);
  if (!m4b) return null;
  const bytes = await extractCoverArt((offset, length) =>
    api.readRange(m4b.fileId, offset, length),
  ).catch(() => null);
  return bytes && { bytes, standIn: !!book.cover };
};

/**
 * Best effort: write each queued cover to Books/<hash>/cover.png and set its cover fields.
 * Returns, per folder id it wrote, the stamp to save. A stand-in gets none, or keeps the old one
 * if the image was replaced, so the next scan still knows to skip the thumbnail.
 */
const fetchCovers = async (
  appService: AppService,
  api: DriveApi,
  scan: DriveScanResult,
  hashes: string[],
  previousStamps: Record<string, string>,
  signal: AbortSignal,
): Promise<Map<string, string | null>> => {
  const driveBooks = new Map(scan.books.map((b) => [driveBookHash(b.folderId), b]));
  const covers = new Map<string, Pick<Book, 'coverHash' | 'coverImageUrl'>>();
  const written = new Map<string, string | null>();
  const queue = [...hashes];
  const findStub = (hash: string) =>
    useLibraryStore.getState().library.find((b) => b.hash === hash);
  const worker = async () => {
    for (let hash = queue.shift(); hash && !signal.aborted; hash = queue.shift()) {
      const stub = findStub(hash);
      const driveBook = driveBooks.get(hash);
      if (!stub || !driveBook) continue;
      try {
        const previous = previousStamps[driveBook.folderId];
        const replaced = previous !== undefined && previous !== coverStampFor(driveBook);
        const cover = await loadCoverBytes(api, driveBook, replaced, !!stub.coverHash);
        // The user may have picked a cover while this one was queued or downloading.
        if (!cover || signal.aborted || findStub(hash)?.coverUpdatedAt) continue;
        await appService.writeFile(getCoverFilename(stub), 'Books', toArrayBuffer(cover.bytes));
        covers.set(hash, {
          coverHash: await appService.computeCoverHash(stub),
          coverImageUrl: await appService.generateCoverImageUrl(stub),
        });
        const standInStamp = replaced ? previous : null;
        written.set(driveBook.folderId, cover.standIn ? standInStamp : coverStampFor(driveBook));
      } catch (error) {
        console.warn('[DriveLibrary] cover fetch failed', loggableError(error));
      }
    }
  };
  await Promise.all(Array.from({ length: COVER_CONCURRENCY }, worker));
  if (!covers.size || signal.aborted) return written;
  const books = useLibraryStore
    .getState()
    .library.map((b) =>
      covers.has(b.hash) && !b.coverUpdatedAt ? { ...b, ...covers.get(b.hash) } : b,
    );
  await saveLibrary(appService, books);
  return written;
};

/** Saves the failure's kind and turns it into an outcome. */
const scanFailed = async (folderId: string, error: unknown): Promise<DriveSyncOutcome> => {
  const kind = classifyDriveError(error);
  await saveLibrarySettings(folderId, { lastScanError: kind });
  return kind === 'needs-reconnect' ? { status: 'needs-reconnect' } : { status: 'error', kind };
};

/**
 * The generation of the Drive library: a cancel, hide or remove aborts and
 * replaces it, so a scan that was running then stops and writes nothing afterwards.
 */
let generation = new AbortController();

/** The executing run got past the changes check, so whoever joins it gets a full scan. */
let fullScanRunning = false;

const shelfCount = (): number =>
  useLibraryStore.getState().library.filter((b) => isDriveBook(b) && !b.deletedAt).length;

const runDriveSync = async (
  appService: AppService,
  force: boolean,
  launch: boolean,
  signal: AbortSignal,
): Promise<DriveSyncOutcome> => {
  const status = useDriveLibraryStore.getState();
  const finish = (outcome: DriveSyncOutcome): DriveSyncOutcome => {
    status.setLastOutcome(outcome);
    return outcome;
  };
  const connection = await getGoogleConnectionState();
  if (!connection.connected) return finish({ status: 'not-connected' });
  if (connection.needsReconnect) return finish({ status: 'needs-reconnect' });
  if (!connection.driveReadonly) return finish({ status: 'needs-drive-access' });
  if (!(await isVaultMembershipCurrent())) {
    // Never delete on a membership change: a release whose list misses an
    // address must not cost that person their Drive data (VAULT-M1).
    // Once is enough: every return to the app comes through here.
    if (useSettingsStore.getState().settings.googleDrive?.libraryHidden !== 'not-member') {
      await hideDriveLibrary('not-member');
    }
    return finish({ status: 'not-member' });
  }
  // Hidden, removed or cancelled before this run began or at the gates: don't show the shelf again.
  if (signal.aborted) return finish({ status: 'cancelled' });
  await showDriveLibrary();
  const folder = useSettingsStore.getState().settings.googleDrive?.library;
  if (!folder?.folderId) return finish({ status: 'no-folder' });
  // An attempt counts too, so a cancelled or failed scan isn't retried at every return.
  const attemptedAt = lastAttempt?.folderId === folder.folderId ? lastAttempt.at : 0;
  const lastRunAt = Math.max(folder.lastScanAt ?? 0, attemptedAt);
  const launchScan = launch && !launchScanDone;
  if (!force && !launchScan && Date.now() - lastRunAt < AUTO_RESCAN_MS) {
    // Not through finish: a throttled run must not replace the last real outcome.
    return { status: 'ok', books: shelfCount(), hadErrors: !!folder.lastScanError };
  }
  launchScanDone = true;
  lastAttempt = { folderId: folder.folderId, at: Date.now() };

  const textStore = appTextStore(appService);
  const api = createDriveApi();
  const accountKey = connection.accountLabel ? md5Fingerprint(connection.accountLabel) : '';
  let stored: DriveChangesFile | null = null;
  let checked: ChangeCheck | null = null;
  let daily = false;
  try {
    // A forced run doesn't check, but it clears this file's token and keeps its checksOff.
    stored = await loadDriveChanges(textStore);
    const cache = stored ? await loadScanCache(textStore) : null;
    if (
      !force &&
      stored?.token &&
      !stored.checksOff &&
      accountKey &&
      stored.accountKey === accountKey &&
      stored.rootKey === folder.folderId &&
      stored.scannerVersion === DRIVE_SCANNER_VERSION &&
      stored.scannedAt === cache?.scannedAt &&
      (CHANGES_FOR_MEMBERS || stored.watch.rootOwnedByMe)
    ) {
      daily = Date.now() - stored.fullScanAt > FULL_SCAN_MAX_AGE_MS;
      checked = await checkDriveChanges(api, stored.token, stored.watch);
    }
    if (signal.aborted) return finish({ status: 'cancelled' });
    if (stored && checked?.kind === 'unchanged' && !daily) {
      if (isLibraryFolder(folder.folderId)) {
        await saveDriveChanges(textStore, { ...stored, token: checked.token });
        if (signal.aborted) return finish({ status: 'cancelled' });
        await saveLibrarySettings(folder.folderId, {
          lastScanAt: Date.now(),
          lastScanError: undefined,
        });
        if (signal.aborted) return finish({ status: 'cancelled' });
      }
      return finish({ status: 'ok', books: shelfCount(), hadErrors: false });
    }
  } catch {
    // A failed load, check or save: the full scan runs, and reports its own errors.
    if (signal.aborted) return finish({ status: 'cancelled' });
    checked = null;
  }

  fullScanRunning = true;
  status.setScanning(true);
  try {
    // Before the scan, so a change made while it runs shows up in the next check.
    let startToken: string | null = null;
    try {
      startToken = await api.getStartPageToken();
    } catch {
      // No token: the next automatic run scans again.
    }
    signal.throwIfAborted();
    let scanned: DriveScanResult;
    try {
      scanned = await scanDriveLibrary(api, folder.folderId, {
        signal,
        onProgress: (count) => status.setFoldersVisited(count),
      });
    } catch (error) {
      signal.throwIfAborted();
      // The root or the token failed: the shelf is left exactly as it was.
      console.warn('[drive-library] scan failed', loggableError(error));
      return finish(await scanFailed(folder.folderId, error));
    }
    signal.throwIfAborted();
    const prev = await loadScanCache(textStore);
    signal.throwIfAborted();
    // The watch set goes into changes.json, not into the scan cache.
    const { watch, ...unwatched } = scanned;
    const scan = keepPreviousSyncFiles(unwatched, prev);
    // From here the shelf moves on from the stored token. Until this scan has saved everything,
    // there must be no token to check from, so a scan that stops halfway is followed by another.
    await saveDriveChanges(
      textStore,
      stored
        ? { ...stored, token: null }
        : {
            version: 1,
            token: null,
            accountKey,
            rootKey: folder.folderId,
            scannerVersion: DRIVE_SCANNER_VERSION,
            scannedAt: 0,
            fullScanAt: 0,
            watch: watch ?? { folders: [], items: {}, rootOwnedByMe: false },
          },
    );
    signal.throwIfAborted();
    const now = Date.now();
    const applied = applyDriveScan(scan, useLibraryStore.getState().library, now, prev);
    // Stamps stay for the folders in the scan and for live stubs it couldn't reach. A cover
    // that isn't in `written` keeps its old one, so the next scan tries again.
    const stampedFolders = [
      ...scan.books.map((b) => b.folderId),
      ...applied.books
        .filter((b) => isDriveBook(b) && !b.deletedAt)
        .map((b) => parseDriveBookFilePath(b.filePath)),
    ];
    const saveCache = async (written: Map<string, string | null>): Promise<void> => {
      const coverStamps: Record<string, string> = {};
      for (const folderId of stampedFolders) {
        if (!folderId) continue;
        const stamp = written.has(folderId) ? written.get(folderId) : prev?.coverStamps?.[folderId];
        if (stamp) coverStamps[folderId] = stamp;
      }
      // Reload: the player may have cached MP4 facts since the last load.
      signal.throwIfAborted();
      const latest = await loadScanCache(textStore);
      signal.throwIfAborted();
      await saveScanCache(textStore, {
        version: 1,
        scannedAt: now,
        scan,
        appliedGroups: applied.appliedGroups,
        scanTombstones: applied.scanTombstones,
        mp4: { ...prev?.mp4, ...latest?.mp4 },
        coverStamps,
      });
      signal.throwIfAborted();
    };
    await saveLibrary(appService, applied.books);
    // Before the covers, which can take minutes: a cancel or the app closing meanwhile must
    // not leave the cache behind the shelf (lost scanTombstones, unknown new books).
    // A book queued despite a current stamp has no cover, and loses that stamp: it may get a
    // stand-in, and a scan that stops before the second save must not leave the stand-in stamped
    // as the current image. A differing stamp stays, since it tells that the image was replaced.
    const queued = new Set(applied.coversNeeded);
    const unstamped = scan.books.filter(
      (b) =>
        queued.has(driveBookHash(b.folderId)) &&
        prev?.coverStamps?.[b.folderId] === coverStampFor(b),
    );
    await saveCache(new Map(unstamped.map((b) => [b.folderId, null])));
    const written = await fetchCovers(
      appService,
      api,
      scan,
      applied.coversNeeded,
      prev?.coverStamps ?? {},
      signal,
    );
    await saveCache(written);
    const hadErrors = scan.failedFolderIds.length > 0;
    await saveLibrarySettings(folder.folderId, {
      lastScanAt: now,
      lastScanError: hadErrors ? 'partial' : undefined,
    });
    signal.throwIfAborted();

    let checksOff = stored?.scannerVersion === DRIVE_SCANNER_VERSION && !!stored.checksOff;
    if (
      stored &&
      watch &&
      daily &&
      checked?.kind === 'unchanged' &&
      !hadErrors &&
      !sameWatchSet(stored.watch, watch)
    ) {
      // The check saw nothing, yet the scan differs. Ask again from where the check ended: a
      // change made since then shows up now; if none does, the check missed one.
      const again = await checkDriveChanges(
        api,
        checked.token,
        mergeWatchSets(stored.watch, watch),
      ).catch(() => null);
      signal.throwIfAborted();
      if (again?.kind === 'unchanged') {
        checksOff = true;
        console.warn('[drive-library] the changes list missed a change; full scans from now on');
      }
    }
    if (watch && accountKey && isLibraryFolder(folder.folderId)) {
      try {
        await saveDriveChanges(textStore, {
          version: 1,
          token: hadErrors ? null : startToken,
          accountKey,
          rootKey: folder.folderId,
          scannerVersion: DRIVE_SCANNER_VERSION,
          scannedAt: now,
          fullScanAt: now,
          watch,
          ...(checksOff ? { checksOff } : {}),
        });
      } catch (e) {
        // The stored token is still cleared, so the next automatic run scans.
        console.warn('[drive-library] changes.json not saved', loggableError(e));
      }
    }
    return finish({ status: 'ok', books: scan.books.length, hadErrors });
  } catch (error) {
    // Cancelled, or the Drive library was hidden or removed, while this scan ran.
    if (signal.aborted) return finish({ status: 'cancelled' });
    return finish({ status: 'error', kind: classifyDriveError(error) });
  } finally {
    fullScanRunning = false;
    status.setScanning(false);
  }
};

interface DriveRun {
  promise: Promise<DriveSyncOutcome>;
  forced: boolean;
  signal: AbortSignal;
}
/** Runs queue up, one at a time: the one that started last, and the last one in the queue. */
let executing: DriveRun | null = null;
let lastQueued: DriveRun | null = null;

/**
 * Scan the library folder and update the shelf, covers and scan cache. An automatic run asks
 * Drive's changes list first and skips the scan when nothing changed; `force` always scans.
 * Single-flight; updates useDriveLibraryStore while it runs. `force` skips the
 * auto-rescan throttle, and so does the first `launch` call of an app run. Neither may join a
 * run that could end without its scan or check, and no call joins a cancelled run: they wait
 * for the queue, then start their own.
 */
export const syncDriveLibrary = (
  appService: AppService,
  opts?: { force?: boolean; launch?: boolean },
): Promise<DriveSyncOutcome> => {
  const force = !!opts?.force;
  const launch = !!opts?.launch;
  const needsOwnRun = force || (launch && !launchScanDone);
  if (lastQueued && !lastQueued.signal.aborted && (!needsOwnRun || lastQueued.forced)) {
    return lastQueued.promise;
  }
  // The scan itself, not the last in the queue: a launch call waiting behind it may be throttled.
  if (needsOwnRun && fullScanRunning && executing && !executing.signal.aborted) {
    return executing.promise;
  }
  // Taken now, not when a waiting run starts: a hide, remove or cancel meanwhile stops it too.
  const { signal } = generation;
  const before = lastQueued?.promise.catch(() => undefined) ?? Promise.resolve();
  const promise = before
    .then(() => {
      executing = run;
      return runDriveSync(appService, force, launch, signal);
    })
    .finally(() => {
      // A run that waits behind this one has already replaced it.
      if (lastQueued === run) lastQueued = null;
    });
  const run: DriveRun = { promise, forced: force, signal };
  lastQueued = run;
  return promise;
};

/**
 * Mirror each Drive book's last-used edition (a copy's reading progress and
 * status, or an audio position) onto its stub, so the shelf shows it. The
 * library page calls it when it loads.
 */
export const mirrorDriveProgress = async (appService: AppService): Promise<void> => {
  const states = await loadDriveBookStates(appService);
  const library = useLibraryStore.getState().library;
  const byHash = new Map(library.map((b) => [b.hash, b]));
  let changed = false;
  const books = library.map((book) => {
    const state = isDriveBook(book) && !book.deletedAt ? states[book.hash] : undefined;
    const last = state?.lastEdition;
    let mirrored: Partial<Book> | null = null;
    if (last?.kind === 'epub') {
      const copy = byHash.get(driveCopyHash(last.key));
      if (copy && !copy.deletedAt && copy.progress) {
        mirrored = {
          progress: copy.progress,
          duration: undefined,
          ...(copy.readingStatus ? { readingStatus: copy.readingStatus } : {}),
        };
      }
    } else if (last?.kind === 'audio') {
      const position = state?.audio?.[last.key];
      if (position) {
        mirrored = {
          progress: [Math.round(position.positionSec), Math.round(position.durationSec)],
          duration: position.durationSec,
        };
      }
    }
    if (
      !mirrored ||
      Object.entries(mirrored).every(([key, value]) => sameValue(book[key as keyof Book], value))
    ) {
      return book;
    }
    changed = true;
    return { ...book, ...mirrored };
  });
  if (changed) await saveLibrary(appService, books);
};

/**
 * Stop the running scan and hide nothing. It ends as `cancelled` at its next
 * checkpoint, after any request already in flight.
 */
export const cancelDriveScan = (): void => {
  generation.abort();
  generation = new AbortController();
};

/** Hide the Drive shelf on this device; every record and file stays. */
export const hideDriveLibrary = async (reason: 'disconnected' | 'not-member'): Promise<void> => {
  generation.abort();
  generation = new AbortController();
  // No scan follows a disconnect, so an old failure would stay on screen.
  if (reason === 'disconnected') useDriveLibraryStore.getState().setLastOutcome(null);
  const active = ttsSessionManager.getActiveSession();
  const library = useLibraryStore.getState().library;
  if (active && library.some((b) => isDriveRecord(b) && b.hash === active.bookHash)) {
    await ttsSessionManager.stopActive('deleted');
  }
  useLibraryStore.getState().setDriveShelfHidden(true);
  await saveGoogleDriveSettings({ libraryHidden: reason });
};

/** Show the Drive shelf again; a no-op when it isn't hidden. */
export const showDriveLibrary = async (): Promise<void> => {
  if (!useSettingsStore.getState().settings.googleDrive?.libraryHidden) return;
  useLibraryStore.getState().setDriveShelfHidden(false);
  await saveGoogleDriveSettings({ libraryHidden: undefined });
};

/** Remove every Drive stub and copy (records and files) and the scan cache. */
export const removeDriveLibrary = async (appService: AppService): Promise<void> => {
  generation.abort();
  generation = new AbortController();
  useDriveLibraryStore.getState().setLastOutcome(null);
  const drive = useLibraryStore.getState().library.filter(isDriveRecord);
  // A Drive book still playing would stream from a library that is gone.
  const active = ttsSessionManager.getActiveSession();
  if (active && drive.some((book) => book.hash === active.bookHash)) {
    await ttsSessionManager.stopActive('deleted');
  }
  for (const book of drive) {
    await appService.deleteDir(getDir(book), 'Books', true).catch(() => {});
  }
  // Again: a run started since the first abort would write the cache and the token back after
  // these deletes, and an empty shelf with a valid token shows nothing until the daily scan.
  cancelDriveScan();
  for (const base of [SCAN_CACHE_PATH, DRIVE_STATE_PATH, DRIVE_CHANGES_PATH]) {
    for (const suffix of ['', '.bak', '.corrupt']) {
      const path = `${base}${suffix}`;
      if (await appService.exists(path, DRIVE_LIBRARY_BASE_DIR)) {
        await appService.deleteFile(path, DRIVE_LIBRARY_BASE_DIR);
      }
    }
  }
  // Hard removal, no tombstones: file sync never sees Drive records.
  if (drive.length) {
    await saveLibrary(
      appService,
      useLibraryStore.getState().library.filter((b) => !isDriveRecord(b)),
      { remove: drive.map((b) => b.hash) },
    );
  }
};
