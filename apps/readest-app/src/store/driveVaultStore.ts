import { create } from 'zustand';
import { getInitializedAppService } from '@/services/environment';
import { createDriveVaultApiClient, driveVaultAuth } from '@/services/driveVault/driveVaultAuth';
import {
  hydrateDriveBookCoversInBackground,
  syncDriveVaultBooksIntoMainLibrary,
} from '@/services/driveVault/driveVaultBookshelf';
import { scanDriveLibrary } from '@/services/driveVault/scanner';
import type {
  DriveScanOutcome,
  DriveVaultBook,
  DriveVaultRootCandidate,
  ScanProgress,
  TheVaultCheckResult,
} from '@/services/driveVault/types';
import { MIME_FOLDER, resolveEffectiveId } from '@/services/driveVault/types';

const CATALOG_FILENAME = 'drive-vault-catalog.json';
const WEB_CATALOG_KEY = 'audioread_drive_vault_catalog_v1';

interface PersistedCatalog {
  version: 1;
  books: DriveVaultBook[];
  coverUrls?: Record<string, string>;
}

const persistCatalogToDisk = async (books: DriveVaultBook[]): Promise<void> => {
  const payload = JSON.stringify({ version: 1, books } satisfies PersistedCatalog);
  const appService = getInitializedAppService();
  if (appService) {
    try {
      await appService.writeFile(CATALOG_FILENAME, 'Settings', payload);
      return;
    } catch (err) {
      console.warn('[DriveVault] Failed saving catalog to AppSettings:', err);
    }
  }
  if (typeof window !== 'undefined' && window.localStorage) {
    window.localStorage.setItem(WEB_CATALOG_KEY, payload);
  }
};

const loadCatalogFromDisk = async (): Promise<DriveVaultBook[]> => {
  const appService = getInitializedAppService();
  if (appService) {
    try {
      if (await appService.exists(CATALOG_FILENAME, 'Settings')) {
        const raw = await appService.readFile(CATALOG_FILENAME, 'Settings', 'text');
        const parsed = JSON.parse(raw as string) as Partial<PersistedCatalog>;
        if (Array.isArray(parsed.books)) return parsed.books;
      }
    } catch (err) {
      console.warn('[DriveVault] Failed reading catalog from AppSettings:', err);
    }
  }
  if (typeof window !== 'undefined' && window.localStorage) {
    try {
      const raw = window.localStorage.getItem(WEB_CATALOG_KEY);
      if (raw) {
        const parsed = JSON.parse(raw) as Partial<PersistedCatalog>;
        if (Array.isArray(parsed.books)) return parsed.books;
      }
    } catch {
      return [];
    }
  }
  return [];
};

interface DriveVaultState {
  books: DriveVaultBook[];
  loaded: boolean;
  scanning: boolean;
  scanProgress: ScanProgress | null;
  scanError: string | null;
  failedFolderIds: string[];
  rootCandidates: DriveVaultRootCandidate[];
  loadingRoots: boolean;
  coverUrls: Record<string, string>;
  activePickerBookId: string | null;
  connectModalOpen: boolean;

  setActivePickerBookId: (bookId: string | null) => void;
  setConnectModalOpen: (open: boolean) => void;
  loadCatalog: () => Promise<DriveVaultBook[]>;
  clearCatalog: () => Promise<void>;
  refreshRootCandidates: (explicitVaultId?: string) => Promise<DriveVaultRootCandidate[]>;
  scanRoot: (rootFolderId: string) => Promise<DriveScanOutcome | null>;
  updateBook: (bookId: string, patch: Partial<DriveVaultBook>) => Promise<void>;
  setCoverUrl: (bookId: string, url: string) => void;
  getBook: (bookId: string) => DriveVaultBook | undefined;
}

let activeScanAbort: AbortController | null = null;

export const useDriveVaultStore = create<DriveVaultState>((set, get) => ({
  books: [],
  loaded: false,
  scanning: false,
  scanProgress: null,
  scanError: null,
  failedFolderIds: [],
  rootCandidates: [],
  loadingRoots: false,
  coverUrls: {},
  activePickerBookId: null,
  connectModalOpen: false,

  setActivePickerBookId: (bookId) => set({ activePickerBookId: bookId }),
  setConnectModalOpen: (open) => set({ connectModalOpen: open }),

  loadCatalog: async () => {
    if (get().loaded) return get().books;
    const books = await loadCatalogFromDisk();
    set({ books, loaded: true });
    if (books.length > 0) {
      const appService = getInitializedAppService();
      void syncDriveVaultBooksIntoMainLibrary(appService, books, {
        coverUrls: get().coverUrls,
      });
      if (appService) {
        void hydrateDriveBookCoversInBackground(appService, books, get().coverUrls, (id, url) =>
          get().setCoverUrl(id, url),
        );
      }
    }
    return books;
  },

  clearCatalog: async () => {
    activeScanAbort?.abort();
    activeScanAbort = null;
    set({
      books: [],
      loaded: true,
      scanning: false,
      scanProgress: null,
      scanError: null,
      failedFolderIds: [],
      rootCandidates: [],
      activePickerBookId: null,
    });
    await persistCatalogToDisk([]);
  },

  refreshRootCandidates: async (explicitVaultId?: string) => {
    set({ loadingRoots: true });
    try {
      const api = createDriveVaultApiClient();
      const [vaultCheck, myRoot, sharedWithMe, sharedDrives] = await Promise.all([
        api
          .verifyTheVaultAudiobooksAccess(explicitVaultId)
          .catch((): TheVaultCheckResult => ({ found: false })),
        api.listRootFolders().catch(() => []),
        api.listSharedWithMeFolders().catch(() => []),
        api.listSharedDrives().catch(() => []),
      ]);

      const candidates: DriveVaultRootCandidate[] = [];
      const seen = new Set<string>();

      if (vaultCheck.found && vaultCheck.audiobooksFolderId) {
        candidates.push({
          id: vaultCheck.audiobooksFolderId,
          name: 'The Vault / Audiobooks (Auto-detected)',
          kind: 'the_vault',
          audiobooksFolderId: vaultCheck.audiobooksFolderId,
        });
        seen.add(vaultCheck.audiobooksFolderId);
      }

      for (const f of sharedWithMe) {
        const effId = resolveEffectiveId(f);
        if (!effId || seen.has(effId)) continue;
        seen.add(effId);
        candidates.push({ id: effId, name: f.name, kind: 'shared_with_me' });
      }

      for (const d of sharedDrives) {
        if (!d.id || seen.has(d.id)) continue;
        seen.add(d.id);
        candidates.push({ id: d.id, name: d.name, kind: 'shared_drive' });
      }

      for (const f of myRoot) {
        const effId = resolveEffectiveId(f);
        if (!effId || seen.has(effId)) continue;
        if (f.mimeType !== MIME_FOLDER && !f.shortcutDetails?.targetId) continue;
        seen.add(effId);
        candidates.push({ id: effId, name: f.name, kind: 'my_drive' });
      }

      set({ rootCandidates: candidates, loadingRoots: false });
      return candidates;
    } catch (err) {
      set({ loadingRoots: false });
      throw err;
    }
  },

  scanRoot: async (rootFolderId: string) => {
    const cleanRoot = rootFolderId.trim();
    if (!cleanRoot) return null;

    if (get().scanning) {
      return null;
    }

    if (!get().loaded) {
      await get().loadCatalog();
    }

    activeScanAbort?.abort();
    const controller = new AbortController();
    activeScanAbort = controller;

    set({
      scanning: true,
      scanProgress: { foldersVisited: 0, booksFound: 0, currentFolderName: 'Starting scan...' },
      scanError: null,
      failedFolderIds: [],
    });

    try {
      await driveVaultAuth.getAccessToken();
      const api = createDriveVaultApiClient();
      const existingMap = new Map(get().books.map((b) => [b.bookId, b]));

      const outcome = await scanDriveLibrary(api, {
        rootFolderId: cleanRoot,
        existingBooks: existingMap,
        onProgress: (progress) => set({ scanProgress: progress }),
        signal: controller.signal,
      });

      const scanErr = outcome.errorMessages.length > 0 ? outcome.errorMessages[0]! : null;

      set({
        books: outcome.books,
        loaded: true,
        scanning: false,
        scanProgress: null,
        scanError: scanErr,
        failedFolderIds: outcome.failedFolderIds,
      });

      await persistCatalogToDisk(outcome.books);

      const appService = getInitializedAppService();
      await syncDriveVaultBooksIntoMainLibrary(appService, outcome.books, {
        pruneMissing: !outcome.hadErrors,
        coverUrls: get().coverUrls,
      });
      if (appService) {
        void hydrateDriveBookCoversInBackground(
          appService,
          outcome.books,
          get().coverUrls,
          (id, url) => get().setCoverUrl(id, url),
        );
      }

      return outcome;
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Drive scan failed';
      set({
        scanning: false,
        scanProgress: null,
        scanError: message,
      });
      throw err;
    } finally {
      if (activeScanAbort === controller) {
        activeScanAbort = null;
      }
    }
  },

  updateBook: async (bookId: string, patch: Partial<DriveVaultBook>) => {
    const current = get().books;
    const idx = current.findIndex((b) => b.bookId === bookId);
    if (idx === -1) return;
    const updated = current.slice();
    updated[idx] = { ...updated[idx]!, ...patch };
    set({ books: updated });
    await persistCatalogToDisk(updated);
  },

  setCoverUrl: (bookId: string, url: string) => {
    set((state) => ({
      coverUrls: { ...state.coverUrls, [bookId]: url },
    }));
  },

  getBook: (bookId: string) => get().books.find((b) => b.bookId === bookId),
}));
