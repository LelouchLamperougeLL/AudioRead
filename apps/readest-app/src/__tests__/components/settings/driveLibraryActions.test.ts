import { describe, expect, it, vi } from 'vitest';
import type { TranslationFunc } from '@/hooks/useTranslation';
import type { AppService } from '@/types/system';

vi.mock('@/services/driveLibrary/library', () => ({ syncDriveLibrary: vi.fn() }));

import { syncDriveLibrary } from '@/services/driveLibrary/library';
import {
  canScanDriveLibrary,
  runDriveLibrarySync,
} from '@/components/settings/integrations/driveLibraryActions';
import { eventDispatcher } from '@/utils/event';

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

describe('runDriveLibrarySync', () => {
  it('shows no outcome toast for a scan cancelled by a disconnect', async () => {
    vi.mocked(syncDriveLibrary).mockResolvedValue({ status: 'cancelled' });
    const dispatch = vi.spyOn(eventDispatcher, 'dispatch').mockResolvedValue(undefined);
    const _ = ((key: string) => key) as TranslationFunc;

    const outcome = await runDriveLibrarySync({} as AppService, _);

    expect(outcome).toEqual({ status: 'cancelled' });
    const messages = dispatch.mock.calls.map(
      ([, detail]) => (detail as { message: string }).message,
    );
    expect(messages).toEqual(['Scanning Google Drive…']);
  });
});
