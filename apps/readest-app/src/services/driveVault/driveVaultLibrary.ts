import type { useAppRouter } from '@/hooks/useAppRouter';
import { ingestFile } from '@/services/ingestService';
import { ttsSessionManager } from '@/services/tts/TTSSessionManager';
import { useDriveVaultStore } from '@/store/driveVaultStore';
import { useLibraryStore } from '@/store/libraryStore';
import type { Book } from '@/types/book';
import type { SystemSettings } from '@/types/settings';
import type { AppService } from '@/types/system';
import { navigateToReader } from '@/utils/nav';
import { createDriveVaultApiClient } from './driveVaultAuth';
import {
  driveVaultAudioHash,
  ensureDriveBookCoverUrl as ensureCoverFromBookshelf,
} from './driveVaultBookshelf';
import { makeDriveAudioFilePath, type DriveVaultBook, type DriveVaultMediaFile } from './types';

export { driveVaultAudioHash };

const SYNC_CACHE_SUBDIR = 'DriveVaultSync';

/**
 * Ensures a streaming `'GDRIVEAUDIO'` entry exists in Readest's main `libraryStore`
 * so `/player?id=<hash>`, Recent Shelf, and `NowPlayingBar` open seamlessly.
 */
export const ensureDriveAudioBookInLibrary = async (
  appService: AppService,
  vaultBook: DriveVaultBook,
): Promise<Book> => {
  const hash = driveVaultAudioHash(vaultBook.bookId);
  const { library, setLibrary } = useLibraryStore.getState();
  const coverUrl = useDriveVaultStore.getState().coverUrls[vaultBook.bookId] ?? null;
  const now = Date.now();
  const existingIdx = library.findIndex((b) => b.hash === hash);

  const duration = Math.round(vaultBook.audioDurationSec ?? 0);
  const progress: [number, number] | null =
    vaultBook.lastAudioPositionSec !== undefined
      ? [Math.round(vaultBook.lastAudioPositionSec), duration]
      : existingIdx >= 0
        ? (library[existingIdx]!.progress ?? null)
        : null;

  const stub: Book =
    existingIdx >= 0
      ? {
          ...library[existingIdx]!,
          title: vaultBook.title,
          author: vaultBook.author ?? library[existingIdx]!.author,
          filePath: makeDriveAudioFilePath(vaultBook.bookId),
          format: 'GDRIVEAUDIO',
          duration: duration > 0 ? duration : library[existingIdx]!.duration,
          progress,
          coverImageUrl: coverUrl ?? library[existingIdx]!.coverImageUrl,
          deletedAt: null,
          updatedAt: now,
        }
      : {
          hash,
          format: 'GDRIVEAUDIO',
          title: vaultBook.title,
          author: vaultBook.author ?? '',
          filePath: makeDriveAudioFilePath(vaultBook.bookId),
          coverImageUrl: coverUrl,
          duration: duration > 0 ? duration : undefined,
          progress,
          createdAt: now,
          updatedAt: now,
          lastUpdated: now,
        };

  const nextLibrary =
    existingIdx >= 0 ? library.map((b, i) => (i === existingIdx ? stub : b)) : [stub, ...library];

  setLibrary(nextLibrary);
  await Promise.resolve(appService.saveLibraryBooks(nextLibrary)).catch(console.warn);
  return stub;
};

export const ensureDriveBookCoverUrl = async (
  appService: AppService,
  vaultBook: DriveVaultBook,
): Promise<string | null> =>
  ensureCoverFromBookshelf(appService, vaultBook, (id, url) =>
    useDriveVaultStore.getState().setCoverUrl(id, url),
  );

/** Caches `Sync/` folder artifacts (`manifest.json`, `.gnp`, `.marked.epub`) for Stage 2 Read-Along. */
export const cacheDriveSyncArtifacts = async (
  appService: AppService,
  vaultBook: DriveVaultBook,
): Promise<void> => {
  const syncFiles = vaultBook.mediaFiles.filter(
    (m) => m.role === 'sync_manifest' || m.role === 'sync_gnp' || m.role === 'sync_marked_epub',
  );
  if (syncFiles.length === 0) return;

  const api = createDriveVaultApiClient();
  const folder = `${SYNC_CACHE_SUBDIR}/${vaultBook.bookId}`;
  await appService.createDir(folder, 'Settings', true).catch(() => {});

  for (const syncFile of syncFiles) {
    const rel = `${folder}/${syncFile.fileName}`;
    try {
      if (await appService.exists(rel, 'Settings')) continue;
      const bytes = await api.downloadBytes(syncFile.fileId);
      await appService.writeFile(rel, 'Settings', bytes.buffer as ArrayBuffer);
    } catch (err) {
      console.warn(`[DriveVault] Failed caching sync artifact ${syncFile.fileName}:`, err);
    }
  }
};

export const getImportedHashForDriveEpub = (
  vaultBook: DriveVaultBook,
  epubFileId: string,
): string | null => {
  const mapped = vaultBook.importedEpubHashes?.[epubFileId];
  if (mapped) return mapped;
  if (vaultBook.selectedEpubFileId === epubFileId && vaultBook.importedEpubHash) {
    return vaultBook.importedEpubHash;
  }
  return null;
};

/**
 * Downloads the selected Drive EPUB edition into Readest's library if needed,
 * caches any `Sync/` artifacts, and navigates straight to the reader.
 */
export const openDriveVaultEpub = async (params: {
  vaultBook: DriveVaultBook;
  epubFile?: DriveVaultMediaFile;
  appService: AppService;
  settings: SystemSettings;
  isLoggedIn: boolean;
  router: ReturnType<typeof useAppRouter>;
  onProgress?: (loadedBytes: number, totalBytes: number) => void;
}): Promise<string | null> => {
  const { vaultBook, appService, settings, isLoggedIn, router, onProgress } = params;
  const chosenEpub =
    params.epubFile ??
    vaultBook.mediaFiles.find(
      (m) => m.role === 'epub' && m.fileId === vaultBook.selectedEpubFileId,
    ) ??
    vaultBook.mediaFiles.find((m) => m.role === 'epub');

  if (!chosenEpub) {
    throw new Error('No EPUB edition available for this book.');
  }

  const { library, setLibrary } = useLibraryStore.getState();

  const knownHash = getImportedHashForDriveEpub(vaultBook, chosenEpub.fileId);
  if (knownHash) {
    const existingBook = library.find((b) => b.hash === knownHash && !b.deletedAt);
    if (existingBook && (await appService.isBookAvailable(existingBook))) {
      await useDriveVaultStore.getState().updateBook(vaultBook.bookId, {
        selectedEpubFileId: chosenEpub.fileId,
        importedEpubHash: existingBook.hash,
        lastOpenedAt: Date.now(),
      });
      navigateToReader(router, [existingBook.hash]);
      return existingBook.hash;
    }
  }

  const api = createDriveVaultApiClient();
  const bytes = await api.downloadBytes(chosenEpub.fileId, onProgress);
  const fileObj = new File([bytes.slice().buffer], chosenEpub.fileName, {
    type: 'application/epub+zip',
  });

  const imported = await ingestFile(
    {
      file: fileObj,
      books: library,
      groupName: vaultBook.seriesPath || undefined,
    },
    {
      appService,
      settings,
      isLoggedIn,
    },
  );

  if (!imported) {
    throw new Error('Failed importing Drive EPUB into library.');
  }

  const updatedLibrary = library.some((b) => b.hash === imported.hash)
    ? library
    : [imported, ...library];
  setLibrary(updatedLibrary);
  await Promise.resolve(appService.saveLibraryBooks(updatedLibrary)).catch(console.warn);

  await useDriveVaultStore.getState().updateBook(vaultBook.bookId, {
    selectedEpubFileId: chosenEpub.fileId,
    importedEpubHash: imported.hash,
    importedEpubHashes: {
      ...(vaultBook.importedEpubHashes ?? {}),
      [chosenEpub.fileId]: imported.hash,
    },
    lastOpenedAt: Date.now(),
  });

  // Best-effort cache of companion `Sync/` read-along assets for Stage 2.
  void cacheDriveSyncArtifacts(appService, vaultBook);

  navigateToReader(router, [imported.hash]);
  return imported.hash;
};

/**
 * Ensures the streaming stub exists in Readest's library and opens `/player`
 * to stream audio tracks/M4B live through Readest's `AudiobookController`.
 */
export const openDriveVaultAudiobook = async (params: {
  vaultBook: DriveVaultBook;
  audioFile?: DriveVaultMediaFile;
  appService: AppService;
  router: ReturnType<typeof useAppRouter>;
}): Promise<void> => {
  const { vaultBook, audioFile, appService, router } = params;
  const stubHash = driveVaultAudioHash(vaultBook.bookId);

  if (audioFile && vaultBook.selectedAudioKey !== audioFile.fileId) {
    const active = ttsSessionManager.getSessionByHash(stubHash);
    if (active) {
      await ttsSessionManager.stopActive('replaced');
    }
    await useDriveVaultStore.getState().updateBook(vaultBook.bookId, {
      selectedAudioKey: audioFile.fileId,
    });
    vaultBook.selectedAudioKey = audioFile.fileId;
  }

  const stub = await ensureDriveAudioBookInLibrary(appService, vaultBook);
  router.push(`/player?id=${stub.hash}`);
};
