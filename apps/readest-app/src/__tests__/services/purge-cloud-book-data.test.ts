// @vitest-environment node
import { beforeEach, describe, expect, test, vi } from 'vitest';
import type { SyncClient } from '@/libs/sync';
import type { SystemSettings } from '@/types/settings';
import { purgeCloudBookData } from '@/services/purgeCloudBookData';
import { useSettingsStore } from '@/store/settingsStore';

const makeSyncClient = () =>
  ({
    pullChanges: vi.fn().mockResolvedValue({ configs: [], notes: [] }),
    pushChanges: vi.fn().mockResolvedValue({}),
  }) as unknown as SyncClient & {
    pullChanges: ReturnType<typeof vi.fn>;
    pushChanges: ReturnType<typeof vi.fn>;
  };

const setSettings = (settings: Partial<SystemSettings>) => {
  useSettingsStore.setState({ settings: settings as SystemSettings });
};

beforeEach(() => {
  setSettings({});
});

describe('purgeCloudBookData', () => {
  test('skips Readest server calls when Readest Cloud is explicitly disabled (#7826)', async () => {
    setSettings({ readestCloud: { enabled: false } } as Partial<SystemSettings>);
    const syncClient = makeSyncClient();
    syncClient.pullChanges.mockRejectedValue(new Error('Network unreachable'));

    await expect(purgeCloudBookData('book-1', syncClient)).resolves.toBeUndefined();
    expect(syncClient.pullChanges).not.toHaveBeenCalled();
    expect(syncClient.pushChanges).not.toHaveBeenCalled();
  });

  test('skips Readest server calls when only a third-party provider is enabled', async () => {
    setSettings({ webdav: { enabled: true } } as Partial<SystemSettings>);
    const syncClient = makeSyncClient();

    await purgeCloudBookData('book-1', syncClient);
    expect(syncClient.pullChanges).not.toHaveBeenCalled();
    expect(syncClient.pushChanges).not.toHaveBeenCalled();
  });

  // AudioRead has no Readest Cloud, so there is never server-side book data to
  // purge: the derived default and a stale readestCloud flag both skip it.
  test.each([
    ['default settings', {}],
    [
      'a stale readestCloud flag beside WebDAV',
      { readestCloud: { enabled: true }, webdav: { enabled: true } },
    ],
  ] as const)('AudioRead: never calls the Readest server (%s)', async (_label, settings) => {
    setSettings(settings as Partial<SystemSettings>);
    const syncClient = makeSyncClient();
    syncClient.pullChanges.mockRejectedValue(new Error('Failed to pull changes'));

    await expect(purgeCloudBookData('book-1', syncClient)).resolves.toBeUndefined();
    expect(syncClient.pullChanges).not.toHaveBeenCalled();
    expect(syncClient.pushChanges).not.toHaveBeenCalled();
  });
});
