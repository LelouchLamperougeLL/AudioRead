import { useLibraryStore } from '@/store/libraryStore';
import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';
import { md5Fingerprint } from '@/utils/md5';
import { createDriveVaultApiClient } from './driveVaultAuth';
import { fileExtension } from './metadataParser';
import { makeDriveAudioFilePath, parseDriveAudioFilePath, type DriveVaultBook } from './types';

const COVER_CACHE_SUBDIR = 'DriveVaultCovers';

export const driveVaultAudioHash = (bookId: string): string =>
  md5Fingerprint(makeDriveAudioFilePath(bookId));

const normalizeSeriesGroupName = (seriesPath: string): string | undefined => {
  const clean = seriesPath
    .split(/\s*\/\s*/)
    .map((part) => part.trim())
    .filter(Boolean)
    .join('/');
  return clean || undefined;
};

const toMainLibraryBookStub = (
  vb: DriveVaultBook,
  existing: Book | undefined,
  cachedCoverUrl: string | undefined,
  now: number,
): Book => {
  const hash = driveVaultAudioHash(vb.bookId);
  const duration = Math.round(vb.audioDurationSec ?? 0);
  const progress: [number, number] | null =
    vb.lastAudioPositionSec !== undefined
      ? [Math.round(vb.lastAudioPositionSec), duration]
      : (existing?.progress ?? null);

  const groupName = normalizeSeriesGroupName(vb.seriesPath);
  const groupId = groupName ? md5Fingerprint(groupName) : undefined;
  const coverImageUrl = cachedCoverUrl ?? existing?.coverImageUrl ?? null;

  return existing
    ? {
        ...existing,
        title: vb.title,
        author: vb.author ?? existing.author,
        filePath: makeDriveAudioFilePath(vb.bookId),
        format: 'GDRIVEAUDIO',
        groupId: groupId ?? existing.groupId,
        groupName: groupName ?? existing.groupName,
        duration: duration > 0 ? duration : existing.duration,
        progress,
        coverImageUrl,
        deletedAt: existing.deletedAt ?? null,
        updatedAt: existing.updatedAt || now,
      }
    : {
        hash,
        format: 'GDRIVEAUDIO',
        title: vb.title,
        author: vb.author ?? '',
        filePath: makeDriveAudioFilePath(vb.bookId),
        groupId,
        groupName,
        coverImageUrl,
        duration: duration > 0 ? duration : undefined,
        progress,
        createdAt: now,
        updatedAt: now,
        lastUpdated: now,
      };
};

/**
 * Merges scanned Google Drive book folders directly into Readest's main
 * `libraryStore` so books appear natively on the user's Bookshelf using
 * their folder covers and series groupings.
 */
export const syncDriveVaultBooksIntoMainLibrary = async (
  appService: AppService | null | undefined,
  vaultBooks: DriveVaultBook[],
  options: { pruneMissing?: boolean; coverUrls?: Record<string, string> } = {},
): Promise<Book[]> => {
  const { library, setLibrary } = useLibraryStore.getState();
  const byHash = new Map(library.map((b) => [b.hash, b]));
  const scannedHashes = new Set<string>();
  const now = Date.now();

  const mergedVaultBooks: Book[] = vaultBooks.map((vb) => {
    const hash = driveVaultAudioHash(vb.bookId);
    scannedHashes.add(hash);
    return toMainLibraryBookStub(vb, byHash.get(hash), options.coverUrls?.[vb.bookId], now);
  });

  const retainedNonVault = library.filter((b) => {
    if (scannedHashes.has(b.hash)) return false;
    if (options.pruneMissing && parseDriveAudioFilePath(b.filePath) !== null) {
      return false;
    }
    return true;
  });

  const nextLibrary = [...mergedVaultBooks, ...retainedNonVault];
  setLibrary(nextLibrary);
  if (appService) {
    await Promise.resolve(appService.saveLibraryBooks(nextLibrary)).catch(console.warn);
  }
  return nextLibrary;
};

/**
 * Removes Google Drive folder cards (`gdrive://`) from the main Bookshelf while
 * leaving locally imported books untouched.
 */
export const removeDriveVaultBooksFromMainLibrary = async (
  appService: AppService | null | undefined,
): Promise<void> => {
  const { library, setLibrary } = useLibraryStore.getState();
  const filtered = library.filter((b) => parseDriveAudioFilePath(b.filePath) === null);
  if (filtered.length === library.length) return;
  setLibrary(filtered);
  if (appService) {
    await Promise.resolve(appService.saveLibraryBooks(filtered)).catch(console.warn);
  }
};

export const ensureDriveBookCoverUrl = async (
  appService: AppService,
  vaultBook: DriveVaultBook,
  onCoverLoaded?: (bookId: string, url: string) => void,
): Promise<string | null> => {
  if (!vaultBook.coverDriveFileId) return null;

  const coverFile = vaultBook.mediaFiles.find((m) => m.fileId === vaultBook.coverDriveFileId);
  const ext = coverFile ? fileExtension(coverFile.fileName) || 'jpg' : 'jpg';
  const relPath = `${COVER_CACHE_SUBDIR}/${vaultBook.bookId}.${ext}`;

  try {
    if (!(await appService.exists(COVER_CACHE_SUBDIR, 'Images'))) {
      await appService.createDir(COVER_CACHE_SUBDIR, 'Images', true);
    }

    if (!(await appService.exists(relPath, 'Images'))) {
      const api = createDriveVaultApiClient();
      const bytes = await api.downloadBytes(vaultBook.coverDriveFileId);
      await appService.writeFile(relPath, 'Images', bytes.buffer as ArrayBuffer);
    }

    const fullPath = await appService.resolveFilePath(relPath, 'Images');
    const url = await appService.getImageURL(fullPath);
    onCoverLoaded?.(vaultBook.bookId, url);

    const hash = driveVaultAudioHash(vaultBook.bookId);
    const { library, setLibrary } = useLibraryStore.getState();
    const idx = library.findIndex((b) => b.hash === hash);
    if (idx >= 0 && library[idx]!.coverImageUrl !== url) {
      const updated = library.slice();
      updated[idx] = { ...updated[idx]!, coverImageUrl: url };
      setLibrary(updated);
    }
    return url;
  } catch {
    return null;
  }
};

/** Downloads folder cover images in a bounded queue (4 at a time). */
export const hydrateDriveBookCoversInBackground = async (
  appService: AppService,
  vaultBooks: DriveVaultBook[],
  existingCoverUrls: Record<string, string>,
  onCoverLoaded?: (bookId: string, url: string) => void,
): Promise<void> => {
  const queue = vaultBooks.filter(
    (b) => Boolean(b.coverDriveFileId) && !existingCoverUrls[b.bookId],
  );
  if (queue.length === 0) return;

  let cursor = 0;
  const workerCount = Math.min(4, queue.length);
  await Promise.all(
    Array.from({ length: workerCount }, async () => {
      while (cursor < queue.length) {
        const idx = cursor;
        cursor += 1;
        const item = queue[idx];
        if (item) {
          await ensureDriveBookCoverUrl(appService, item, onCoverLoaded);
        }
      }
    }),
  );

  await Promise.resolve(appService.saveLibraryBooks(useLibraryStore.getState().library)).catch(
    console.warn,
  );
};
