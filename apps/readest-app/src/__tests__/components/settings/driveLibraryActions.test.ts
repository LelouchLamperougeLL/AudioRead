import { describe, expect, it } from 'vitest';
import { canScanDriveLibrary } from '@/components/settings/integrations/driveLibraryActions';

describe('canScanDriveLibrary', () => {
  it('scans whenever Google is connected with drive.readonly, whether or not a folder is chosen', () => {
    expect(canScanDriveLibrary({ connected: true, driveReadonly: true })).toBe(true);
  });

  it('asks for the account when not connected, drive.readonly is missing or the state is unknown', () => {
    expect(canScanDriveLibrary({ connected: false, driveReadonly: false })).toBe(false);
    expect(canScanDriveLibrary({ connected: true, driveReadonly: false })).toBe(false);
    expect(canScanDriveLibrary(null)).toBe(false);
  });
});
