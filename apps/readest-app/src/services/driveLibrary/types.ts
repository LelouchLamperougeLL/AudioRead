/**
 * Shared types for the Google Drive library ("The Vault"): the Drive REST file
 * resource, the scanner's book/edition model (ported from AudioRead 1.x's
 * LibraryScanner), parsed chapters, and the persisted scan cache.
 */

export const DRIVE_FOLDER_MIME = 'application/vnd.google-apps.folder';
export const DRIVE_SHORTCUT_MIME = 'application/vnd.google-apps.shortcut';

/** Key of the single "all loose audio tracks" edition of a multi-file book. */
export const MULTI_FILE_AUDIO_KEY = 'multi_file';

/** The Drive REST `File` fields the library requests. */
export interface DriveFile {
  id: string;
  name: string;
  mimeType: string;
  /** Bytes as a decimal string (Drive serialises int64 as a string). */
  size?: string;
  /** RFC 3339 timestamp. */
  modifiedTime?: string;
  md5Checksum?: string;
  parents?: string[];
  shortcutDetails?: { targetId?: string; targetMimeType?: string };
  thumbnailLink?: string;
  /** Asked for by `getFile` only; unset in a shared drive. */
  ownedByMe?: boolean;
}

/** The id a shortcut points at, else the file's own id. */
export const effectiveId = (file: DriveFile): string => file.shortcutDetails?.targetId || file.id;

/** The MIME type a shortcut points at, else the file's own. */
export const effectiveMimeType = (file: DriveFile): string =>
  file.shortcutDetails?.targetMimeType || file.mimeType;

export const isDriveFolder = (file: DriveFile): boolean =>
  effectiveMimeType(file) === DRIVE_FOLDER_MIME;

export const driveFileSize = (file: DriveFile): number => Number(file.size ?? 0) || 0;

/** One file of a book as the library keeps it (shortcuts already resolved). */
export interface DriveMediaFile {
  fileId: string;
  name: string;
  size: number;
  mimeType: string;
  modifiedTime?: string;
  /** Drive's content checksum (absent for Google Docs formats); part of a copy's version stamp. */
  md5Checksum?: string;
}

export interface DriveCover {
  fileId: string;
  thumbnailLink?: string;
  /** With md5Checksum, the image's version, so a replaced cover is fetched again. */
  modifiedTime?: string;
  md5Checksum?: string;
}

export interface DriveEpubEdition {
  /** The EPUB's file id. */
  key: string;
  /** Edition label from parseMediaFileName (raw Drive text; map with displayName for UI). */
  label: string;
  file: DriveMediaFile;
}

export interface DriveAudioEdition {
  /** The M4B's file id, or MULTI_FILE_AUDIO_KEY. */
  key: string;
  type: 'single' | 'multi';
  label: string;
  /** single: [the M4B]; multi: the loose tracks in natural order. */
  tracks: DriveMediaFile[];
  /** The paired chapter list (single M4B only, via findBestCompanion). */
  chapterTxt?: DriveMediaFile;
  cover?: DriveCover;
  totalSize: number;
}

export interface DriveSyncFile {
  role: 'manifest' | 'gnp' | 'marked-epub';
  label: string;
  file: DriveMediaFile;
}

/** One book: a Drive folder that directly holds EPUB and/or audio files. */
export interface DriveBook {
  folderId: string;
  /** cleanTitle of the folder name (raw Drive text). */
  title: string;
  rawFolderName: string;
  /** From the folder name, else inherited from the nearest ancestor that names one. */
  author?: string;
  year?: string;
  /** Clean titles of the ancestor series folders, outermost first; the root is excluded. */
  seriesPath: string[];
  /** Effective folder ids of the ancestor series folders, aligned with seriesPath (root excluded). */
  ancestorIds: string[];
  seriesSortKey: string;
  bookSortKey: string;
  /** Sorted with the Kotlin rule (non-annotated, non-illustrated, shorter names first). */
  epubs: DriveEpubEdition[];
  /** One per M4B (sorted by name), or one multi-file edition, or none. */
  audio: DriveAudioEdition[];
  chapterTxts: DriveMediaFile[];
  /** The first audio edition's paired cover, else the first sorted cover image. */
  cover?: DriveCover;
  /** stalign files from the book's `Sync` folder; kept for a later phase. */
  syncFiles: DriveSyncFile[];
  /** The `Sync` folder could not be listed; the saved scan keeps the previous `syncFiles`. */
  syncListingFailed?: boolean;
}

export interface DriveScanResult {
  /** The root folder id after shortcut resolution. */
  rootId: string;
  rootName: string;
  books: DriveBook[];
  failedFolderIds: string[];
  errorMessages: string[];
  foldersVisited: number;
  /** For `changes.json`; never saved with the scan cache. */
  watch?: DriveWatchSet;
}

/** What a scan saw, to tell which Drive changes matter to it. */
export interface DriveWatchSet {
  /** Every folder the scan listed (walked folders and Sync folders), by effective ID. */
  folders: string[];
  /**
   * Every child of those folders, both root IDs, and each shortcut's target, with a stamp:
   * a folder's is its name; a file's is `${name}|${modifiedTime ?? ''}|${md5Checksum ?? ''}|${size ?? ''}`;
   * a shortcut's target's is ''.
   */
  items: Record<string, string>;
  /** The resolved root's `ownedByMe`. */
  rootOwnedByMe: boolean;
}

/** One entry of Drive's changes list, with the fields the library requests. */
export interface DriveChange {
  changeType?: string;
  removed?: boolean;
  fileId?: string;
  file?: { parents?: string[]; shortcutDetails?: { targetId?: string } };
}

/** Where the next changes check starts (`drive-library/changes.json`). */
export interface DriveChangesFile {
  version: 1;
  /** Null when only a full scan can tell what changed. */
  token: string | null;
  accountKey: string;
  rootKey: string;
  scannerVersion: number;
  /** The `scannedAt` of the scan cache this token belongs to. */
  scannedAt: number;
  /** When the last full scan finished. */
  fullScanAt: number;
  watch: DriveWatchSet;
  /** The changes list missed a change on this device: every automatic run scans. */
  checksOff?: true;
}

export interface DriveChapter {
  index: number;
  title: string;
  startMs: number;
  endMs: number;
}

/** Facts read from an MP4 by byte range, cached per file version. */
export interface Mp4Facts {
  durationMs?: number;
  chapters?: DriveChapter[];
}

/** Reads `length` bytes at `offset`; may return fewer at end of file. */
export type ByteRangeReader = (offset: number, length: number) => Promise<Uint8Array>;

/** The persisted result of the last scan (`drive-library/scan.json`). */
export interface DriveScanCache {
  version: 1;
  scannedAt: number;
  scan: DriveScanResult;
  /** groupName the scan last applied per book folder (so manual regrouping survives). */
  appliedGroups: Record<string, string>;
  /** MP4 facts per file id; `stamp` is `${modifiedTime}|${size}` of the version parsed. */
  mp4: Record<string, Mp4Facts & { stamp: string }>;
  /** Stub hashes the scan itself tombstoned; only these may be revived (a user's deletion sticks). */
  scanTombstones?: string[];
  /** Per book folder id, the source version its cover.png was written from. */
  coverStamps?: Record<string, string>;
}
