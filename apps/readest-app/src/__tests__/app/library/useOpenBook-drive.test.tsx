// @vitest-environment happy-dom
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { renderHook } from '@testing-library/react';

import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';
import type { EnvConfigType } from '@/services/environment';
import { useDrivePickerStore } from '@/store/drivePickerStore';

const isBookAvailable = vi.hoisted(() => vi.fn(async () => true));
const navigateToReader = vi.hoisted(() => vi.fn());
const routerPush = vi.hoisted(() => vi.fn());

vi.mock('@/hooks/useTranslation', () => ({
  useTranslation: () => (text: string) => text,
}));

vi.mock('@/hooks/useAppRouter', () => ({
  useAppRouter: () => ({ push: routerPush, replace: vi.fn() }),
}));

vi.mock('@/utils/nav', () => ({
  navigateToReader,
  showReaderWindow: vi.fn(),
}));

vi.mock('@/services/sync/cloudSyncProvider', () => ({
  getActiveFileSyncBackends: () => [],
}));

const appService = { isBookAvailable, hasWindow: false } as unknown as AppService;
const envConfig = { getAppService: async () => appService } as unknown as EnvConfigType;

vi.mock('@/context/EnvContext', () => ({
  useEnv: () => ({ envConfig, appService }),
}));

const { useOpenBook } = await import('@/app/library/hooks/useOpenBook');

const driveStub: Book = {
  hash: 'drive-stub',
  format: 'GDRIVE',
  filePath: 'gdrive://folder-1',
  title: 'Mistborn',
  author: 'Brandon Sanderson',
  createdAt: 1,
  updatedAt: 1,
};

beforeEach(() => {
  vi.clearAllMocks();
  useDrivePickerStore.setState({ book: null });
});

describe('useOpenBook with a Drive library book', () => {
  it('opens the edition picker instead of the player or the reader', async () => {
    const { result } = renderHook(() =>
      useOpenBook({ setLoading: vi.fn(), handleBookDownload: vi.fn(async () => true) }),
    );

    await result.current.openBook(driveStub);
    await new Promise((resolve) => setTimeout(resolve, 0));

    expect(useDrivePickerStore.getState().book?.hash).toBe('drive-stub');
    expect(routerPush).not.toHaveBeenCalled();
    expect(navigateToReader).not.toHaveBeenCalled();
    expect(isBookAvailable).not.toHaveBeenCalled();
  });
});
