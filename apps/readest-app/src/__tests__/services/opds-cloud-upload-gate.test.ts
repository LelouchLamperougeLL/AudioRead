// @vitest-environment node
import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest';
import type { Book } from '@/types/book';
import type { SystemSettings } from '@/types/settings';

vi.mock('@/services/transferManager', () => ({
  transferManager: { queueUpload: vi.fn() },
}));

import { transferManager } from '@/services/transferManager';
import { useSettingsStore } from '@/store/settingsStore';
import { queueOPDSBookUploads } from '@/services/opds/cloudUpload';

const mockedQueueUpload = vi.mocked(transferManager.queueUpload);

const makeBook = (hash: string, overrides: Partial<Book> = {}): Book =>
  ({
    hash,
    format: 'EPUB',
    title: `Book ${hash}`,
    uploadedAt: null,
    downloadedAt: 1000,
    deletedAt: null,
    ...overrides,
  }) as Book;

const setSettings = (settings: Partial<SystemSettings>) => {
  useSettingsStore.setState({ settings: settings as SystemSettings });
};

beforeEach(() => {
  vi.useFakeTimers();
  // AudioRead: Readest Cloud is never active, whatever the settings say.
  setSettings({});
});

afterEach(() => {
  vi.useRealTimers();
  vi.clearAllMocks();
});

describe('queueOPDSBookUploads', () => {
  test('AudioRead: never queues a Readest Cloud upload, even signed in', () => {
    queueOPDSBookUploads(true, useSettingsStore.getState().settings, [makeBook('b1')]);
    setSettings({ readestCloud: { enabled: true } } as Partial<SystemSettings>);
    queueOPDSBookUploads(true, useSettingsStore.getState().settings, [makeBook('b2')]);

    vi.advanceTimersByTime(3000);
    expect(mockedQueueUpload).not.toHaveBeenCalled();
  });

  test('does NOT queue when the Manage Sync "Books" category is off', () => {
    setSettings({ syncCategories: { book: false } });
    queueOPDSBookUploads(true, useSettingsStore.getState().settings, [makeBook('b1')]);

    vi.advanceTimersByTime(3000);
    expect(mockedQueueUpload).not.toHaveBeenCalled();
  });

  test('does NOT queue when logged out', () => {
    queueOPDSBookUploads(false, useSettingsStore.getState().settings, [makeBook('b1')]);

    vi.advanceTimersByTime(3000);
    expect(mockedQueueUpload).not.toHaveBeenCalled();
  });

  test('does NOT queue when Readest Cloud is switched off', () => {
    setSettings({ readestCloud: { enabled: false } } as Partial<SystemSettings>);
    queueOPDSBookUploads(true, useSettingsStore.getState().settings, [makeBook('b1')]);

    vi.advanceTimersByTime(3000);
    expect(mockedQueueUpload).not.toHaveBeenCalled();
  });
});
