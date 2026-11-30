import type { DriveApiClient } from './driveApi';
import {
  fileExtension,
  naturalSortKey,
  parseFolderName,
  parseMediaFileName,
  stripExtension,
} from './metadataParser';
import type {
  DriveAudioType,
  DriveFile,
  DriveMediaRole,
  DriveScanOutcome,
  DriveVaultBook,
  DriveVaultMediaFile,
  ScanProgress,
} from './types';
import { isEffectiveFolder, parseSizeBytes, resolveEffectiveId } from './types';

export const MULTI_FILE_AUDIO_KEY = 'multi_file';

const AUXILIARY_FOLDER_NAMES = new Set([
  'maps',
  'maps & illustrations',
  'covers',
  'illustrations',
  'artwork',
  'extras',
]);

const SYNC_FOLDER_NAME = 'sync';
const AUDIO_TRACK_EXTENSIONS = new Set(['mp3', 'm4a', 'opus', 'ogg', 'flac', 'aac']);
const IMAGE_EXTENSIONS = new Set(['png', 'jpg', 'jpeg', 'webp']);

interface AncestorInfo {
  cleanTitle: string;
  author: string | null;
  sortKey: string;
}

const syncRoleForFileName = (fileName: string): DriveMediaRole | null => {
  const lower = fileName.trim().toLowerCase();
  if (lower === 'manifest.json') return 'sync_manifest';
  if (lower.endsWith('.gnp')) return 'sync_gnp';
  if (lower.endsWith('.marked.epub')) return 'sync_marked_epub';
  return null;
};

const buildSyncMediaFiles = (bookId: string, syncChildren: DriveFile[]): DriveVaultMediaFile[] => {
  const matched = syncChildren
    .filter((file) => !isEffectiveFolder(file))
    .map((file) => ({ file, role: syncRoleForFileName(file.name) }))
    .filter((entry): entry is { file: DriveFile; role: DriveMediaRole } => entry.role !== null)
    .sort((a, b) => a.file.name.toLowerCase().localeCompare(b.file.name.toLowerCase()));

  return matched.map(({ file, role }, idx) => ({
    fileId: resolveEffectiveId(file),
    bookId,
    fileName: file.name,
    mimeType: file.mimeType,
    role,
    editionLabel: stripExtension(file.name),
    sizeBytes: parseSizeBytes(file.size),
    sortOrder: idx,
  }));
};

const findBestCompanion = (
  primary: DriveFile,
  baseTitle: string,
  candidates: DriveFile[],
  allowSoleFallback: boolean,
): DriveFile | undefined => {
  if (candidates.length === 0) return undefined;
  const primaryStem = stripExtension(primary.name).toLowerCase();

  // 1. Exact stem match (`The Martian [R.C. Bray].m4b` <-> `The Martian [R.C. Bray].txt`)
  const exactMatch = candidates.find((c) => stripExtension(c.name).toLowerCase() === primaryStem);
  if (exactMatch) return exactMatch;

  // 2. Bare stem match without `[bracket]` or `(paren)` qualifiers
  const normalizedBase = baseTitle.toLowerCase();
  const bareMatch = candidates.find((c) => {
    const stem = stripExtension(c.name);
    return !stem.includes('[') && !stem.includes('(') && stem.toLowerCase() === normalizedBase;
  });
  if (bareMatch) return bareMatch;

  const noBracket = candidates.find((c) => !stripExtension(c.name).includes('['));
  if (noBracket && allowSoleFallback) return noBracket;

  return allowSoleFallback && candidates.length === 1 ? candidates[0] : undefined;
};

const buildBookResultIfApplicable = (params: {
  folderId: string;
  folderName: string;
  files: DriveFile[];
  ancestors: AncestorInfo[];
  hasMapsSubfolder: boolean;
  syncMediaFiles: DriveVaultMediaFile[];
  existingBook?: DriveVaultBook;
  nowEpochMs: number;
}): DriveVaultBook | null => {
  const {
    folderId,
    folderName,
    files,
    ancestors,
    hasMapsSubfolder,
    syncMediaFiles,
    existingBook,
    nowEpochMs,
  } = params;

  const epubs = files.filter((f) => fileExtension(f.name) === 'epub');
  const m4bs = files.filter((f) => fileExtension(f.name) === 'm4b');
  const audioTracks = files.filter((f) => AUDIO_TRACK_EXTENSIONS.has(fileExtension(f.name)));

  if (epubs.length === 0 && m4bs.length === 0 && audioTracks.length === 0) {
    return null;
  }

  const parsedFolder = parseFolderName(folderName);
  const inheritedAuthor =
    parsedFolder.author ??
    [...ancestors].reverse().find((a) => Boolean(a.author?.trim()))?.author ??
    existingBook?.author ??
    null;
  const seriesPath = ancestors.map((a) => a.cleanTitle).join('/');
  const seriesSortKey = ancestors.map((a) => a.sortKey).join('/');

  const txts = files.filter((f) => fileExtension(f.name) === 'txt');
  const covers = files.filter((f) => IMAGE_EXTENSIONS.has(fileExtension(f.name)));
  const mediaFiles: DriveVaultMediaFile[] = [];

  const sortedEpubs = [...epubs].sort((a, b) => {
    const annA = Number(a.name.toLowerCase().includes('annotated'));
    const annB = Number(b.name.toLowerCase().includes('annotated'));
    if (annA !== annB) return annA - annB;
    const illA = Number(a.name.toLowerCase().includes('illustrated'));
    const illB = Number(b.name.toLowerCase().includes('illustrated'));
    if (illA !== illB) return illA - illB;
    if (a.name.length !== b.name.length) return a.name.length - b.name.length;
    return a.name.toLowerCase().localeCompare(b.name.toLowerCase());
  });

  sortedEpubs.forEach((epub, idx) => {
    const meta = parseMediaFileName(epub.name, inheritedAuthor);
    mediaFiles.push({
      fileId: resolveEffectiveId(epub),
      bookId: folderId,
      fileName: epub.name,
      mimeType: epub.mimeType,
      role: 'epub',
      editionLabel: meta.editionLabel,
      sizeBytes: parseSizeBytes(epub.size),
      sortOrder: idx,
    });
  });

  const sortedM4bs = [...m4bs].sort((a, b) =>
    a.name.toLowerCase().localeCompare(b.name.toLowerCase()),
  );
  const sortedTracks = [...audioTracks].sort((a, b) =>
    naturalSortKey(a.name).localeCompare(naturalSortKey(b.name)),
  );

  let audioType: DriveAudioType = 'none';
  if (sortedM4bs.length > 0) {
    audioType = 'single_m4b';
    const allowSoleTxt = sortedM4bs.length === 1;
    sortedM4bs.forEach((m4b, idx) => {
      const meta = parseMediaFileName(m4b.name, inheritedAuthor);
      const pairedTxt = findBestCompanion(m4b, meta.baseTitle, txts, allowSoleTxt);
      const pairedCover = findBestCompanion(m4b, meta.baseTitle, covers, true);
      mediaFiles.push({
        fileId: resolveEffectiveId(m4b),
        bookId: folderId,
        fileName: m4b.name,
        mimeType: m4b.mimeType,
        role: 'm4b',
        editionLabel: meta.editionLabel,
        sizeBytes: parseSizeBytes(m4b.size),
        pairedChapterTxtFileId: pairedTxt ? resolveEffectiveId(pairedTxt) : undefined,
        pairedCoverFileId: pairedCover ? resolveEffectiveId(pairedCover) : undefined,
        pairedCoverThumbnailLink: pairedCover?.thumbnailLink,
        sortOrder: idx,
      });
    });
  } else if (sortedTracks.length > 0) {
    audioType = 'multi_file';
    sortedTracks.forEach((track, idx) => {
      const meta = parseMediaFileName(track.name, inheritedAuthor);
      mediaFiles.push({
        fileId: resolveEffectiveId(track),
        bookId: folderId,
        fileName: track.name,
        mimeType: track.mimeType,
        role: 'audio_track',
        editionLabel: meta.baseTitle,
        sizeBytes: parseSizeBytes(track.size),
        sortOrder: idx,
      });
    });
  }

  txts.forEach((txt, idx) => {
    mediaFiles.push({
      fileId: resolveEffectiveId(txt),
      bookId: folderId,
      fileName: txt.name,
      mimeType: txt.mimeType,
      role: 'chapter_txt',
      editionLabel: stripExtension(txt.name),
      sizeBytes: parseSizeBytes(txt.size),
      sortOrder: idx,
    });
  });

  const sortedCovers = [...covers].sort((a, b) => {
    const brA = Number(a.name.includes('['));
    const brB = Number(b.name.includes('['));
    if (brA !== brB) return brA - brB;
    if (a.name.length !== b.name.length) return a.name.length - b.name.length;
    return a.name.toLowerCase().localeCompare(b.name.toLowerCase());
  });

  sortedCovers.forEach((img, idx) => {
    mediaFiles.push({
      fileId: resolveEffectiveId(img),
      bookId: folderId,
      fileName: img.name,
      mimeType: img.mimeType,
      role: 'cover',
      editionLabel: stripExtension(img.name),
      sizeBytes: parseSizeBytes(img.size),
      pairedCoverThumbnailLink: img.thumbnailLink,
      sortOrder: idx,
    });
  });

  if (syncMediaFiles.length > 0) {
    mediaFiles.push(...syncMediaFiles);
  }

  const epubIds = new Set(sortedEpubs.map(resolveEffectiveId));
  const selectedEpubFileId =
    existingBook?.selectedEpubFileId && epubIds.has(existingBook.selectedEpubFileId)
      ? existingBook.selectedEpubFileId
      : sortedEpubs[0]
        ? resolveEffectiveId(sortedEpubs[0])
        : null;

  let selectedAudioKey: string | null = null;
  if (audioType === 'single_m4b') {
    const m4bIds = new Set(sortedM4bs.map(resolveEffectiveId));
    selectedAudioKey =
      existingBook?.selectedAudioKey && m4bIds.has(existingBook.selectedAudioKey)
        ? existingBook.selectedAudioKey
        : sortedM4bs[0]
          ? resolveEffectiveId(sortedM4bs[0])
          : null;
  } else if (audioType === 'multi_file') {
    selectedAudioKey = MULTI_FILE_AUDIO_KEY;
  }

  const selectedM4bEntity = mediaFiles.find(
    (m) => m.role === 'm4b' && m.fileId === selectedAudioKey,
  );
  const defaultCover = sortedCovers[0];
  const coverDriveFileId =
    selectedM4bEntity?.pairedCoverFileId ??
    (defaultCover ? resolveEffectiveId(defaultCover) : null);
  const coverThumbnailLink =
    selectedM4bEntity?.pairedCoverThumbnailLink ?? defaultCover?.thumbnailLink ?? null;

  const sameEpubSelected =
    Boolean(existingBook) && existingBook?.selectedEpubFileId === selectedEpubFileId;

  return {
    bookId: folderId,
    title: parsedFolder.cleanTitle,
    rawFolderName: folderName,
    author: inheritedAuthor,
    year: parsedFolder.year,
    seriesPath,
    seriesSortKey,
    bookSortKey: parsedFolder.sortKey,
    coverDriveFileId,
    coverThumbnailLink,
    hasMapsSubfolder,
    hasSyncFolder: syncMediaFiles.length > 0,
    audioType,
    selectedEpubFileId,
    selectedAudioKey,
    mediaFiles,
    // Always preserve progress, edition state, and cached audio duration across rescans.
    importedEpubHash: sameEpubSelected ? (existingBook?.importedEpubHash ?? null) : null,
    importedEpubHashes: existingBook?.importedEpubHashes,
    audioDurationSec: existingBook?.audioDurationSec,
    lastAudioPositionSec: existingBook?.lastAudioPositionSec,
    lastAudioTrackIndex: existingBook?.lastAudioTrackIndex,
    playbackSpeed: existingBook?.playbackSpeed,
    lastOpenedAt: existingBook?.lastOpenedAt,
    syncedAt: nowEpochMs,
  };
};

export interface ScanLibraryOptions {
  rootFolderId: string;
  existingBooks?: Map<string, DriveVaultBook>;
  nowEpochMs?: number;
  onProgress?: (progress: ScanProgress) => void;
  signal?: AbortSignal;
}

/**
 * Recursively scans a Google Drive folder (following shortcuts) for books,
 * companion chapter markers, covers, and Readest/AudioRead `Sync/` artifacts.
 * Isolates folder errors so a single inaccessible subfolder never aborts the scan.
 */
export const scanDriveLibrary = async (
  driveApi: DriveApiClient,
  options: ScanLibraryOptions,
): Promise<DriveScanOutcome> => {
  const { rootFolderId, existingBooks = new Map(), onProgress, signal } = options;
  const nowEpochMs = options.nowEpochMs ?? Date.now();

  let resolvedRootId = rootFolderId.trim();
  let rootName = 'Drive Library';
  try {
    const meta = await driveApi.getFileMetadata(resolvedRootId);
    resolvedRootId = resolveEffectiveId(meta);
    if (meta.name?.trim()) rootName = meta.name.trim();
  } catch {
    // Fall back cleanly if root metadata fails; walkFolder will surface real errors.
  }

  const visitedFolders = new Set<string>();
  const results: DriveVaultBook[] = [];
  const failedFolderIds: string[] = [];
  const errorMessages: string[] = [];
  let foldersVisited = 0;

  const walkFolder = async (
    folderId: string,
    folderName: string,
    ancestors: AncestorInfo[],
  ): Promise<void> => {
    if (signal?.aborted) return;
    if (visitedFolders.has(folderId)) return;
    visitedFolders.add(folderId);
    foldersVisited += 1;
    onProgress?.({ foldersVisited, booksFound: results.length, currentFolderName: folderName });

    let children: DriveFile[];
    try {
      children = await driveApi.listChildren(folderId);
    } catch (err) {
      failedFolderIds.push(folderId);
      errorMessages.push(err instanceof Error ? err.message : `Failed to list ${folderName}`);
      return;
    }

    const subFolders: DriveFile[] = [];
    const files: DriveFile[] = [];
    for (const child of children) {
      if (isEffectiveFolder(child)) {
        subFolders.push(child);
      } else {
        files.push(child);
      }
    }

    const hasMapsSubfolder = subFolders.some((f) =>
      AUXILIARY_FOLDER_NAMES.has(f.name.trim().toLowerCase()),
    );
    const syncFolder = subFolders.find((f) => f.name.trim().toLowerCase() === SYNC_FOLDER_NAME);

    let syncFiles: DriveVaultMediaFile[] = [];
    if (syncFolder) {
      try {
        const syncChildren = await driveApi.listChildren(resolveEffectiveId(syncFolder));
        syncFiles = buildSyncMediaFiles(folderId, syncChildren);
      } catch {
        // Non-fatal: keep book even if Sync/ folder listing fails.
      }
    }

    const candidate = buildBookResultIfApplicable({
      folderId,
      folderName,
      files,
      ancestors,
      hasMapsSubfolder,
      syncMediaFiles: syncFiles,
      existingBook: existingBooks.get(folderId),
      nowEpochMs,
    });

    if (candidate) {
      results.push(candidate);
      onProgress?.({
        foldersVisited,
        booksFound: results.length,
        currentFolderName: candidate.title,
      });
    }

    const parsedSelf = parseFolderName(folderName);
    const nextAncestors =
      ancestors.length === 0 && folderId === resolvedRootId
        ? ancestors
        : [
            ...ancestors,
            {
              cleanTitle: parsedSelf.cleanTitle,
              author: parsedSelf.author,
              sortKey: parsedSelf.sortKey,
            },
          ];

    for (const sub of subFolders) {
      const lower = sub.name.trim().toLowerCase();
      if (AUXILIARY_FOLDER_NAMES.has(lower) || lower === SYNC_FOLDER_NAME) {
        continue;
      }
      await walkFolder(resolveEffectiveId(sub), sub.name, nextAncestors);
    }
  };

  await walkFolder(resolvedRootId, rootName, []);

  // Preserve previously cached books that weren't visited only because of failed folder requests
  if (failedFolderIds.length > 0 && results.length === 0 && existingBooks.size > 0) {
    for (const prev of existingBooks.values()) {
      results.push(prev);
    }
  }

  results.sort((a, b) => {
    const s = a.seriesSortKey.localeCompare(b.seriesSortKey);
    if (s !== 0) return s;
    const k = a.bookSortKey.localeCompare(b.bookSortKey);
    if (k !== 0) return k;
    return a.title.toLowerCase().localeCompare(b.title.toLowerCase());
  });

  return {
    books: results,
    failedFolderIds,
    errorMessages,
    hadErrors: failedFolderIds.length > 0 || errorMessages.length > 0,
  };
};
