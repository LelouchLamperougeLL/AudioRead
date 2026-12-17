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

  test('a cut-off state.json keeps every position from the backup', async () => {
    const fake = createFakeAppService();
    const state = await import('@/services/driveLibrary/state');
    await state.saveAudioPosition(fake.appService, 'a', 'm', { positionSec: 1, durationSec: 10 });
    await state.saveAudioPosition(fake.appService, 'b', 'm', { positionSec: 2, durationSec: 20 });
    fake.files.set(fake.key('drive-library/state.json', 'Settings'), '{"version":1,"bo');

    expect(await state.getAudioPosition(fake.appService, 'a', 'm')).toMatchObject({
      positionSec: 1,
    });
    expect(await state.getAudioPosition(fake.appService, 'b', 'm')).toMatchObject({
      positionSec: 2,
    });
    expect(fake.files.get(fake.key('drive-library/state.json.corrupt', 'Settings'))).toBe(
      '{"version":1,"bo',
    );
  });

  test('a state.json with books null is treated as corrupt and recovered from the backup', async () => {
    const fake = createFakeAppService();
    const state = await import('@/services/driveLibrary/state');
    await state.saveAudioPosition(fake.appService, 'a', 'm', { positionSec: 1, durationSec: 10 });
    fake.files.set(
      fake.key('drive-library/state.json', 'Settings'),
      JSON.stringify({ version: 1, books: null }),
    );
    expect(await state.getAudioPosition(fake.appService, 'a', 'm')).toMatchObject({
      positionSec: 1,
    });
  });

  test('a read recovering a damaged state.json cannot undo an overlapping save', async () => {
    const fake = createFakeAppService();
    const state = await import('@/services/driveLibrary/state');
    await state.saveAudioPosition(fake.appService, 'a', 'm', { positionSec: 1, durationSec: 10 });
    fake.files.set(fake.key('drive-library/state.json', 'Settings'), '{"version":1,"bo');
    // The read's recovery write is slow to land.
    const writeFile = fake.appService.writeFile.bind(fake.appService);
    let slowed = false;
    fake.appService.writeFile = async (path, base, content) => {
      if (path === 'drive-library/state.json' && !slowed) {
        slowed = true;
        await new Promise((resolve) => setTimeout(resolve, 20));
      }
      await writeFile(path, base, content);
    };

    await Promise.all([
      state.getAudioPosition(fake.appService, 'a', 'm'),
      state.saveAudioPosition(fake.appService, 'b', 'm', { positionSec: 2, durationSec: 20 }),
    ]);

    expect(slowed).toBe(true);
    expect(await state.getAudioPosition(fake.appService, 'b', 'm')).toMatchObject({
      positionSec: 2,
    });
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
