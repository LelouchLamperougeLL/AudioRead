import { describe, expect, test, vi } from 'vitest';
import { createFakeAppService } from './driveTestUtils';

describe('Drive library state', () => {
  test('round-trips the last edition, audio positions and copy stamps through state.json', async () => {
    const fake = createFakeAppService();
    const state = await import('@/services/driveLibrary/state');
    await state.setLastEdition(fake.appService, 'stub1', { kind: 'audio', key: 'm4b' });
    await state.saveAudioPosition(fake.appService, 'stub1', 'm4b', {
      positionSec: 12,
      durationSec: 99,
    });
    await state.setCopyStamp(fake.appService, 'stub1', 'epub1', {
      modifiedTime: 't1',
      md5Checksum: 'm1',
    });
    expect(fake.files.has(fake.key('drive-library/state.json', 'Settings'))).toBe(true);

    vi.resetModules();
    const fresh = await import('@/services/driveLibrary/state');
    expect(await fresh.getLastEdition(fake.appService, 'stub1')).toEqual({
      kind: 'audio',
      key: 'm4b',
    });
    expect(await fresh.getAudioPosition(fake.appService, 'stub1', 'm4b')).toEqual({
      positionSec: 12,
      durationSec: 99,
      updatedAt: expect.any(Number),
    });
    expect(await fresh.getCopyStamp(fake.appService, 'stub1', 'epub1')).toEqual({
      modifiedTime: 't1',
      md5Checksum: 'm1',
    });
    expect(await fresh.getLastEdition(fake.appService, 'other')).toBeNull();
    expect(await fresh.getAudioPosition(fake.appService, 'stub1', 'other')).toBeNull();
    expect(await fresh.getCopyStamp(fake.appService, 'stub1', 'other')).toBeNull();
  });

  test('concurrent writes do not lose each other', async () => {
    const fake = createFakeAppService();
    const state = await import('@/services/driveLibrary/state');
    await Promise.all([
      state.setLastEdition(fake.appService, 'a', { kind: 'epub', key: 'e' }),
      state.saveAudioPosition(fake.appService, 'b', 'm', { positionSec: 1, durationSec: 2 }),
    ]);
    expect(await state.getLastEdition(fake.appService, 'a')).toEqual({ kind: 'epub', key: 'e' });
    expect(await state.getAudioPosition(fake.appService, 'b', 'm')).not.toBeNull();
  });
});
