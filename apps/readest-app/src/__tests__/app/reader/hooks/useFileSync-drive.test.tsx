// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest';
import { act, cleanup, renderHook } from '@testing-library/react';

const h = vi.hoisted(() => {
  const settings = {
    webdav: { enabled: true, serverUrl: 'https://dav', strategy: 'silent', syncBooks: true },
  };
  const book: { hash: string; title: string; format: string; driveBook?: string } = {
    hash: 'h1',
    title: 'Dune',
    format: 'EPUB',
  };
  const config = { booknotes: [], location: 'epubcfi(/6/4)' };
  const data = {
    getConfig: () => config,
    setConfig: vi.fn(),
    getBookData: () => ({ book }),
    saveConfig: vi.fn(async () => {}),
  };
  const store = { settings, setSettings: vi.fn(), saveSettings: vi.fn(async () => {}) };
  return {
    env: { appService: {}, envConfig: {} },
    translate: (s: string) => s,
    data,
    book,
    store,
    pushBookConfig: vi.fn(),
    pullBookConfig: vi.fn(),
    pushBookFile: vi.fn(),
    pushBookCover: vi.fn(),
  };
});

vi.mock('@/context/EnvContext', () => ({ useEnv: () => h.env }));
vi.mock('@/hooks/useTranslation', () => ({ useTranslation: () => h.translate }));
vi.mock('@/hooks/useQuotaStats', () => ({ useQuotaStats: () => ({ userProfilePlan: 'pro' }) }));
vi.mock('@/store/bookDataStore', () => ({
  useBookDataStore: (selector: (s: typeof h.data) => unknown) => selector(h.data),
}));
vi.mock('@/store/readerStore', () => {
  const state = {
    getViewsById: () => [],
    getView: () => null,
    getViewState: () => ({ previewMode: false }),
  };
  return {
    useReaderStore: Object.assign((selector: (s: typeof state) => unknown) => selector(state), {
      getState: () => state,
    }),
  };
});
vi.mock('@/store/readerProgressStore', () => ({
  useBookProgress: () => ({ location: 'epubcfi(/6/4)' }),
}));
vi.mock('@/store/settingsStore', () => ({
  useSettingsStore: Object.assign(() => h.store, { getState: () => h.store }),
}));
vi.mock('@/services/sync/file/providerRegistry', () => ({
  createFileSyncProvider: vi.fn(async () => ({})),
}));
vi.mock('@/services/sync/file/appLocalStore', () => ({ createAppLocalStore: () => ({}) }));
vi.mock('@/services/sync/file/runLibrarySync', () => ({ canBackendRun: () => true }));
vi.mock('@/services/sync/file/engine', () => ({
  FileSyncEngine: class {
    pushBookConfig = h.pushBookConfig;
    pullBookConfig = h.pullBookConfig;
    pushBookFile = h.pushBookFile;
    pushBookCover = h.pushBookCover;
  },
}));
vi.mock('@/app/reader/hooks/useWindowActiveChanged', () => ({ useWindowActiveChanged: () => {} }));

import { useFileSync } from '@/app/reader/hooks/useFileSync';

describe('useFileSync with Drive library records', () => {
  beforeEach(() => {
    localStorage.clear();
    h.pushBookConfig.mockReset().mockResolvedValue(undefined);
    h.pullBookConfig.mockReset().mockResolvedValue({ applied: false });
    h.pushBookFile.mockReset().mockResolvedValue({ uploaded: false });
    h.pushBookCover.mockReset().mockResolvedValue(undefined);
    h.book.format = 'EPUB';
    delete h.book.driveBook;
    vi.spyOn(console, 'warn').mockImplementation(() => {});
  });

  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  const syncEverything = async () => {
    const { result } = renderHook(() => useFileSync('k'));
    await act(async () => {
      await result.current.pushNow();
      await result.current.pullNow();
    });
    // pushBookFileNow / pushBookCoverNow are internal; the mount and
    // window-focus effects drive them. Let those settle.
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 50));
    });
  };

  test('still syncs an ordinary book (control)', async () => {
    await syncEverything();
    expect(h.pushBookConfig).toHaveBeenCalled();
    expect(h.pullBookConfig).toHaveBeenCalled();
    expect(h.pushBookCover).toHaveBeenCalled();
    expect(h.pushBookFile).toHaveBeenCalled();
  });

  test.each([
    ['a Drive copy', { driveBook: 'stub-hash' }],
    ['a Drive stub', { format: 'GDRIVE' }],
  ])('never reaches the sync engine for %s', async (_label, patch) => {
    Object.assign(h.book, patch);
    await syncEverything();
    expect(h.pushBookConfig).not.toHaveBeenCalled();
    expect(h.pullBookConfig).not.toHaveBeenCalled();
    expect(h.pushBookCover).not.toHaveBeenCalled();
    expect(h.pushBookFile).not.toHaveBeenCalled();
  });
});
