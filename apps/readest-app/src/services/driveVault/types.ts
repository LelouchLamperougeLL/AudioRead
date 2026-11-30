/**
 * Core domain models for AudioRead's Google Drive Vault integration.
 */

export const DRIVE_VAULT_AUDIO_SCHEME = 'gdrive://';

export const DRIVE_VAULT_ORIGIN = 'https://www.googleapis.com';

export type DriveVaultAuthMode = 'vault_member' | 'personal_client';

export interface DriveVaultSettings {
  enabled: boolean;
  mode?: DriveVaultAuthMode;
  accountLabel?: string;
  /** Folder ID currently scanned as the library root (e.g. `The Vault`). */
  rootFolderId?: string;
  rootFolderName?: string;
  /** Verified Audiobooks child folder ID inside `The Vault` (if accessible). */
  vaultAudiobooksFolderId?: string;
  /** Optional user-supplied Google Cloud OAuth Client ID. */
  customClientId?: string;
  /** Optional client secret (needed only for user-supplied Google Desktop OAuth clients). */
  customClientSecret?: string;
  lastSyncedAt?: number;
}

export interface DriveShortcutDetails {
  targetId?: string;
  targetMimeType?: string;
}

export interface DriveFile {
  id: string;
  name: string;
  mimeType: string;
  size?: string | number;
  parents?: string[];
  shortcutDetails?: DriveShortcutDetails;
  thumbnailLink?: string;
}

export interface DriveSharedDrive {
  id: string;
  name: string;
}

export type DriveMediaRole =
  | 'epub'
  | 'm4b'
  | 'audio_track'
  | 'chapter_txt'
  | 'cover'
  | 'sync_manifest'
  | 'sync_gnp'
  | 'sync_marked_epub';

export type DriveAudioType = 'single_m4b' | 'multi_file' | 'none';

export interface DriveVaultMediaFile {
  fileId: string;
  bookId: string;
  fileName: string;
  mimeType?: string;
  role: DriveMediaRole;
  editionLabel: string;
  sizeBytes: number;
  sortOrder: number;
  pairedChapterTxtFileId?: string;
  pairedCoverFileId?: string;
  pairedCoverThumbnailLink?: string;
}

export interface DriveAudioChapter {
  index: number;
  title: string;
  startSec: number;
  endSec: number;
}

export interface DriveVaultBook {
  bookId: string;
  title: string;
  rawFolderName: string;
  author: string | null;
  year: string | null;
  seriesPath: string;
  seriesSortKey: string;
  bookSortKey: string;
  coverDriveFileId: string | null;
  coverThumbnailLink: string | null;
  hasMapsSubfolder: boolean;
  hasSyncFolder: boolean;
  audioType: DriveAudioType;
  selectedEpubFileId: string | null;
  selectedAudioKey: string | null;
  mediaFiles: DriveVaultMediaFile[];
  /** Local Readest library book hash once the EPUB has been downloaded/imported. */
  importedEpubHash?: string | null;
  /** Map of Drive EPUB fileId -> local Readest library book hash (for multi-edition folders). */
  importedEpubHashes?: Record<string, string>;
  /** Cached audio duration (seconds), populated on first playback probe. */
  audioDurationSec?: number;
  /** Local playback progress in seconds, preserved across catalog rescans. */
  lastAudioPositionSec?: number;
  lastAudioTrackIndex?: number;
  playbackSpeed?: number;
  lastOpenedAt?: number;
  syncedAt: number;
}

export interface DriveVaultRootCandidate {
  id: string;
  name: string;
  kind: 'the_vault' | 'my_drive' | 'shared_with_me' | 'shared_drive' | 'custom';
  audiobooksFolderId?: string;
}

export interface ScanProgress {
  foldersVisited: number;
  booksFound: number;
  currentFolderName: string;
}

export interface DriveScanOutcome {
  books: DriveVaultBook[];
  failedFolderIds: string[];
  errorMessages: string[];
  hadErrors: boolean;
}

export interface TheVaultCheckResult {
  found: boolean;
  vaultRootId?: string;
  vaultName?: string;
  audiobooksFolderId?: string;
}

export const MIME_FOLDER = 'application/vnd.google-apps.folder';
export const MIME_SHORTCUT = 'application/vnd.google-apps.shortcut';

export const resolveEffectiveId = (
  file: Pick<DriveFile, 'id' | 'mimeType' | 'shortcutDetails'>,
): string =>
  file.mimeType === MIME_SHORTCUT && file.shortcutDetails?.targetId
    ? file.shortcutDetails.targetId
    : file.id;

export const resolveEffectiveMimeType = (
  file: Pick<DriveFile, 'mimeType' | 'shortcutDetails'>,
): string =>
  file.mimeType === MIME_SHORTCUT && file.shortcutDetails?.targetMimeType
    ? file.shortcutDetails.targetMimeType
    : file.mimeType;

export const isEffectiveFolder = (file: Pick<DriveFile, 'mimeType' | 'shortcutDetails'>): boolean =>
  resolveEffectiveMimeType(file) === MIME_FOLDER;

export const parseSizeBytes = (size: string | number | undefined): number => {
  if (typeof size === 'number') return Number.isFinite(size) && size >= 0 ? size : 0;
  if (typeof size === 'string') {
    const n = Number(size);
    return Number.isFinite(n) && n >= 0 ? n : 0;
  }
  return 0;
};

export const makeDriveAudioFilePath = (bookId: string): string =>
  `${DRIVE_VAULT_AUDIO_SCHEME}${bookId}`;

export const parseDriveAudioFilePath = (filePath: string | undefined): string | null => {
  if (!filePath || !filePath.startsWith(DRIVE_VAULT_AUDIO_SCHEME)) return null;
  const bookId = filePath.slice(DRIVE_VAULT_AUDIO_SCHEME.length).trim();
  return bookId || null;
};
