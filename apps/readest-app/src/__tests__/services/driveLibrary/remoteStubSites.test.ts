// @vitest-environment node
import { describe, expect, test, vi } from 'vitest';

import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';
import type { FileSystem } from '@/types/system';
import type { TranslationFunc } from '@/hooks/useTranslation';
import type { ReadingWidgetInstance } from '@/utils/bridge';

const mocks = vi.hoisted(() => ({ library: [] as Book[] }));

vi.mock('@/utils/bridge', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/utils/bridge')>()),
  updateReadingWidget: vi.fn().mockResolvedValue({ failed: 0 }),
  getReadingWidgetInstances: vi.fn().mockResolvedValue({ instances: [] }),
}));
vi.mock('@/services/statistics/statisticsDb', () => ({
  StatisticsDb: {
    open: vi.fn().mockResolvedValue({
      getBookByMd5: vi.fn().mockResolvedValue(null),
      getMedianPageDurationSecs: vi.fn().mockResolvedValue(null),
    }),
  },
}));

import { getTimeRemainingMinutes, selectRecentShelfBooks } from '@/app/library/utils/libraryUtils';
import { getCarMediaLibraryBooks } from '@/components/CarMediaLibraryBridge';
import { isBookAvailable } from '@/services/bookService';
import { transferManager } from '@/services/transferManager';
import { refreshReadingWidget } from '@/services/widget/readingWidget';
import { useLibraryStore } from '@/store/libraryStore';
import { splitLibraryOpenIds } from '@/utils/audiobook';
import { getReadingWidgetInstances, updateReadingWidget } from '@/utils/bridge';
import { driveBookHash, driveCopyHash } from '@/utils/drive';

const mk = (hash: string, over: Partial<Book> = {}): Book => ({
  hash,
  title: hash,
  author: 'A',
  format: 'EPUB',
  createdAt: 1,
  updatedAt: 1,
  ...over,
});
// A Drive stub whose last edition was audio: progress is [seconds, seconds].
const stub = mk(driveBookHash('f1'), {
  format: 'GDRIVE',
  filePath: 'gdrive://f1',
  readingStatus: 'reading',
  progress: [600, 3600],
  duration: 3600,
  updatedAt: 5,
});
const copy = mk(driveCopyHash('e1'), {
  driveBook: stub.hash,
  downloadedAt: 2,
  readingStatus: 'reading',
  progress: [3, 10],
  updatedAt: 9,
});

describe('Drive stubs at the remote-stub call sites', () => {
  test('time remaining reads a Drive stub progress as seconds', () => {
    expect(getTimeRemainingMinutes(stub)).toBe(50);
  });

  test('isBookAvailable never probes the file system for a Drive stub', async () => {
    const fs = new Proxy({} as FileSystem, {
      get: () => () => {
        throw new Error('probed');
      },
    });
    expect(await isBookAvailable(fs, stub)).toBe(true);
  });

  test('the transfer queue refuses a Drive stub', () => {
    const ready = transferManager as unknown as { isInitialized: boolean; appService: unknown };
    ready.isInitialized = true;
    ready.appService = {};
    try {
      expect(transferManager.queueDownload(stub)).toBeNull();
      expect(transferManager.queueUpload(stub)).toBeNull();
    } finally {
      ready.isInitialized = false;
      ready.appService = null;
    }
  });

  test('a multi-book open leaves Drive stubs out of the reader ids', () => {
    const lookup = (hash: string) => [stub, mk('n1')].find((b) => b.hash === hash);
    expect(splitLibraryOpenIds([stub.hash, 'n1'], lookup)).toEqual({
      audiobookHash: null,
      readerIds: ['n1'],
      droppedAudiobooks: true,
    });
  });

  test('the reading widget shows no page stats for a Drive stub', async () => {
    mocks.library = [stub];
    useLibraryStore.setState({ library: [stub] });
    const instance: ReadingWidgetInstance = {
      appWidgetId: 9001,
      showTimeLeft: true,
      showPageCount: true,
      showPagesRemaining: true,
      showHeader: true,
      showPercent: true,
      referencePages: false,
    };
    vi.mocked(getReadingWidgetInstances).mockResolvedValueOnce({ instances: [instance] });
    const appService = {
      isMobileApp: true,
      isAndroidApp: true,
      resolveFilePath: vi.fn().mockResolvedValue('/data/Books'),
      loadBookConfig: vi.fn(async () => ({ viewSettings: {} })),
    } as unknown as AppService;
    const _: TranslationFunc = (key, options) =>
      key.replace(/{{(\w+)}}/g, (_m, name) => String(options?.[name] ?? ''));
    await refreshReadingWidget(appService, _);
    const { stats } = vi.mocked(updateReadingWidget).mock.lastCall![0];
    expect(stats.some((s) => s.includes('pages left') || s.includes(' / '))).toBe(false);
  });
});

describe('Drive records stay off the listers', () => {
  test('the car library leaves Drive stubs and copies out', () => {
    const local = mk('n1', { downloadedAt: 1 });
    expect(getCarMediaLibraryBooks([stub, copy, local]).map((b) => b.hash)).toEqual(['n1']);
  });

  test('recent shelf books (reading widgets) skip hidden copies', () => {
    expect(selectRecentShelfBooks([stub, copy], 5).map((b) => b.hash)).toEqual([stub.hash]);
  });

  test('the visible library hides copies', () => {
    useLibraryStore.getState().setLibrary([stub, copy]);
    expect(
      useLibraryStore
        .getState()
        .getVisibleLibrary()
        .map((b) => b.hash),
    ).toEqual([stub.hash]);
  });
});
