import { beforeEach, describe, expect, test } from 'vitest';

import type { Book } from '@/types/book';
import { loadDrivePickerModel } from '@/services/driveLibrary/editions';
import { appTextStore, saveScanCache } from '@/services/driveLibrary/scanCache';
import { saveAudioPosition, setCopyStamp, setLastEdition } from '@/services/driveLibrary/state';
import { useLibraryStore } from '@/store/libraryStore';
import { getLocalBookFilename } from '@/utils/book';
import { driveBookHash, driveCopyHash } from '@/utils/drive';
import { book, cacheOf, createFakeAppService, driveBook, media, scanOf } from './driveTestUtils';

describe('loadDrivePickerModel', () => {
  let fake: ReturnType<typeof createFakeAppService>;
  let stub: Book;
  let copy: Book;
  const STAMP = { modifiedTime: '2026-01-01T00:00:00Z', md5Checksum: 'md5-e1' };

  beforeEach(async () => {
    fake = createFakeAppService();
    const scan = scanOf([
      driveBook('f1', 'Elantris', {
        epubs: [
          { key: 'e1', label: 'Standard', file: media('e1', 'Elantris.epub', { size: 1000 }) },
          { key: 'e2', label: 'Annotated꞉ Notes', file: media('e2', 'E (A).epub', { size: 2000 }) },
        ],
        audio: [
          {
            key: 'm1',
            type: 'single',
            label: 'Jack ∕ Garrett',
            tracks: [media('m1', 'Elantris.m4b', { mimeType: 'audio/mp4', size: 5000 })],
            totalSize: 5000,
          },
        ],
      }),
    ]);
    await saveScanCache(appTextStore(fake.appService), cacheOf(scan));
    stub = book(driveBookHash('f1'), {
      format: 'GDRIVE',
      filePath: 'gdrive://f1',
      title: 'Elantris',
      author: 'Brandon Sanderson',
    });
    copy = book(driveCopyHash('e1'), { driveBook: stub.hash, downloadedAt: 5, title: 'Elantris' });
    useLibraryStore.getState().setLibrary([stub, copy]);
    fake.files.set(fake.key(getLocalBookFilename(copy), 'Books'), new ArrayBuffer(4));
    await setCopyStamp(fake.appService, stub.hash, 'e1', STAMP);
    await setLastEdition(fake.appService, stub.hash, { kind: 'audio', key: 'm1' });
    await saveAudioPosition(fake.appService, stub.hash, 'm1', {
      positionSec: 30,
      durationSec: 600,
    });
  });

  test('lists the editions with display labels, the offline flag and positions', async () => {
    expect(await loadDrivePickerModel(fake.appService, stub)).toEqual({
      title: 'Elantris',
      author: 'Brandon Sanderson',
      lastEdition: { kind: 'audio', key: 'm1' },
      available: true,
      epubs: [
        { key: 'e1', label: 'Standard', size: 1000, offline: true },
        { key: 'e2', label: 'Annotated: Notes', size: 2000, offline: false },
      ],
      audio: [
        {
          key: 'm1',
          label: 'Jack / Garrett',
          trackCount: 1,
          size: 5000,
          positionSec: 30,
          durationSec: 600,
        },
      ],
    });
  });

  test('a copy whose file is missing is not offline', async () => {
    fake.files.delete(fake.key(getLocalBookFilename(copy), 'Books'));
    const model = await loadDrivePickerModel(fake.appService, stub);
    expect(model.epubs[0]!.offline).toBe(false);
  });

  test('a copy of an older Drive version is not offline', async () => {
    await setCopyStamp(fake.appService, stub.hash, 'e1', { ...STAMP, md5Checksum: 'old' });
    const model = await loadDrivePickerModel(fake.appService, stub);
    expect(model.epubs[0]!.offline).toBe(false);
  });

  test('a book missing from the scan cache is unavailable', async () => {
    const other = { ...stub, hash: driveBookHash('zz'), filePath: 'gdrive://zz' };
    expect(await loadDrivePickerModel(fake.appService, other)).toMatchObject({
      available: false,
      epubs: [],
      audio: [],
    });
  });
});
