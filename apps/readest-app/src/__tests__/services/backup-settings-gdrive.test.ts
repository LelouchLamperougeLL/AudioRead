import { describe, expect, it } from 'vitest';
import { mergeRestoredSettings, sanitizeSettingsForBackup } from '@/services/backupService';
import type { SystemSettings } from '@/types/settings';

const rec = (value: unknown): Record<string, unknown> => value as Record<string, unknown>;

const withDrive = (googleDrive: Record<string, unknown>) =>
  ({ googleDrive }) as unknown as SystemSettings;

describe('backup: device-local Google Drive client and library', () => {
  it('leaves the custom client id and the library folder out of a backup', () => {
    const out = rec(
      sanitizeSettingsForBackup(
        withDrive({
          enabled: true,
          customClientId: 'custom.apps.googleusercontent.com',
          library: { folderId: 'AB', folderName: 'Audiobooks', lastScanAt: 1 },
        }),
      ),
    );
    expect(rec(out['googleDrive'])['customClientId']).toBeUndefined();
    expect(rec(out['googleDrive'])['library']).toBeUndefined();
    expect(rec(out['googleDrive'])['enabled']).toBe(true);
  });

  it('leaves the reconnect and hidden-shelf state out of a backup', () => {
    const out = rec(
      sanitizeSettingsForBackup(
        withDrive({ enabled: true, needsReconnect: true, libraryHidden: 'not-member' }),
      ),
    );
    expect(rec(out['googleDrive'])['needsReconnect']).toBeUndefined();
    expect(rec(out['googleDrive'])['libraryHidden']).toBeUndefined();
  });

  it('restoring another device backup keeps this device values', () => {
    const current = withDrive({
      enabled: true,
      customClientId: 'mine.apps.googleusercontent.com',
      library: { folderId: 'MINE', folderName: 'Audiobooks' },
    });
    const backup = sanitizeSettingsForBackup(
      withDrive({
        enabled: true,
        customClientId: 'theirs.apps.googleusercontent.com',
        library: { folderId: 'THEIRS', folderName: 'Audiobooks' },
      }),
    ) as SystemSettings;
    const merged = rec(rec(mergeRestoredSettings(current, backup))['googleDrive']);
    expect(merged['customClientId']).toBe('mine.apps.googleusercontent.com');
    expect(merged['library']).toEqual({ folderId: 'MINE', folderName: 'Audiobooks' });
  });
});
