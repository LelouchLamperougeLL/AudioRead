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
    uninstall = installDriveShelfSync();
    installDriveShelfSync();
    const setter = vi.spyOn(useLibraryStore.getState(), 'setDriveShelfHidden');

    useSettingsStore.getState().setSettings(withDrive({ libraryHidden: 'not-member' }));

    expect(setter).toHaveBeenCalledTimes(1);
    expect(useLibraryStore.getState().driveShelfHidden).toBe(true);
  });
});
