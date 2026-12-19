// @vitest-environment happy-dom
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { renderHook } from '@testing-library/react';

import type { AppService } from '@/types/system';

const h = vi.hoisted(() => ({
  syncDriveLibrary: vi.fn(async () => ({ status: 'ok' })),
  mirrorDriveProgress: vi.fn(async () => {}),
  getGoogleConnectionState: vi.fn(),
  onActiveChanged: (_isActive: boolean) => {},
}));

vi.mock('@/services/driveLibrary/library', () => ({
  syncDriveLibrary: h.syncDriveLibrary,
  mirrorDriveProgress: h.mirrorDriveProgress,
}));
vi.mock('@/services/sync/providers/gdrive/googleConnection', () => ({
  getGoogleConnectionState: h.getGoogleConnectionState,
}));
vi.mock('@/services/environment', () => ({ isTauriAppPlatform: () => true }));
vi.mock('@/app/reader/hooks/useWindowActiveChanged', () => ({
  useWindowActiveChanged: (callback: (isActive: boolean) => void) => {
    h.onActiveChanged = callback;
  },
}));

const { useDriveLibraryAutoScan } = await import('@/app/library/hooks/useDriveLibraryAutoScan');

const appService = {} as AppService;
const settle = () => new Promise((resolve) => setTimeout(resolve, 0));
const mount = async () => {
  const rendered = renderHook(() => useDriveLibraryAutoScan(appService, true));
  await settle();
  return rendered;
};

beforeEach(() => {
  vi.clearAllMocks();
  h.getGoogleConnectionState.mockResolvedValue({ connected: true, driveReadonly: true });
});

describe('useDriveLibraryAutoScan', () => {
  it('scans with launch on mount when Drive is readable', async () => {
    await mount();

    expect(h.mirrorDriveProgress).toHaveBeenCalledWith(appService);
    expect(h.syncDriveLibrary.mock.calls).toEqual([[appService, { launch: true }]]);
  });

  it('scans again when the app comes back to the front', async () => {
    await mount();
    h.syncDriveLibrary.mockClear();

    h.onActiveChanged(false);
    await settle();
    expect(h.syncDriveLibrary).not.toHaveBeenCalled();

    h.onActiveChanged(true);
    await settle();
    expect(h.syncDriveLibrary.mock.calls).toEqual([[appService]]);
  });

  it('does nothing without a Drive-readable grant', async () => {
    h.getGoogleConnectionState.mockResolvedValue({ connected: true, driveReadonly: false });
    await mount();
    h.onActiveChanged(true);
    await settle();

    expect(h.mirrorDriveProgress).not.toHaveBeenCalled();
    expect(h.syncDriveLibrary).not.toHaveBeenCalled();
  });

  it('starts nothing after unmount', async () => {
    const { unmount } = await mount();
    h.syncDriveLibrary.mockClear();

    unmount();
    h.onActiveChanged(true);
    await settle();

    expect(h.syncDriveLibrary).not.toHaveBeenCalled();
  });

  it('waits for the library to load', async () => {
    renderHook(() => useDriveLibraryAutoScan(appService, false));
    h.onActiveChanged(true);
    await settle();

    expect(h.syncDriveLibrary).not.toHaveBeenCalled();
  });
});
