// @vitest-environment node
import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest';

vi.mock('@/services/environment', () => ({
  isTauriAppPlatform: () => false,
}));

import { installDriveShelfSync } from '@/services/driveLibrary/shelfVisibility';
import { useLibraryStore } from '@/store/libraryStore';
import { useSettingsStore } from '@/store/settingsStore';
import type { SystemSettings } from '@/types/settings';

const withDrive = (googleDrive: Record<string, unknown> | undefined) =>
  ({ ...useSettingsStore.getState().settings, googleDrive }) as unknown as SystemSettings;

describe('installDriveShelfSync', () => {
  let uninstall = () => {};
  beforeEach(() => {
    useLibraryStore.getState().setDriveShelfHidden(false);
  });
  afterEach(() => {
    uninstall();
    useSettingsStore.getState().setSettings(withDrive(undefined));
  });

  test('applies the saved flag now and follows later changes', () => {
    useSettingsStore.getState().setSettings(withDrive({ libraryHidden: 'disconnected' }));
    uninstall = installDriveShelfSync();
    expect(useLibraryStore.getState().driveShelfHidden).toBe(true);

    useSettingsStore.getState().setSettings(withDrive({}));
    expect(useLibraryStore.getState().driveShelfHidden).toBe(false);
  });

  test('installing twice subscribes once', () => {
    // Zustand notifies synchronously and the second listener would find the flag already
    // set, so the setter count cannot tell one subscription from two: count subscribe calls.
    const subscribe = vi.spyOn(useSettingsStore, 'subscribe');
    try {
      uninstall = installDriveShelfSync();
      installDriveShelfSync();
      expect(subscribe).toHaveBeenCalledTimes(1);

      useSettingsStore.getState().setSettings(withDrive({ libraryHidden: 'not-member' }));
      expect(useLibraryStore.getState().driveShelfHidden).toBe(true);
    } finally {
      subscribe.mockRestore();
    }
  });

  test('the returned function unsubscribes, so a later install subscribes again', () => {
    const subscribe = vi.spyOn(useSettingsStore, 'subscribe');
    try {
      installDriveShelfSync()();
      uninstall = installDriveShelfSync();
      expect(subscribe).toHaveBeenCalledTimes(2);
    } finally {
      subscribe.mockRestore();
    }
  });
});
