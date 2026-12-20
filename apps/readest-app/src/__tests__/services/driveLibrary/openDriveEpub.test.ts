import { beforeEach, describe, expect, test, vi } from 'vitest';

vi.mock('@/services/driveLibrary/client', () => ({ createDriveApi: vi.fn() }));

import type { Book } from '@/types/book';
import type { DriveApi } from '@/services/driveLibrary/driveApi';
import { createDriveApi } from '@/services/driveLibrary/client';
import { openDriveEpub } from '@/services/driveLibrary/openDriveEpub';
import { appTextStore, saveScanCache } from '@/services/driveLibrary/scanCache';
import { getCopyStamp, getLastEdition } from '@/services/driveLibrary/state';
import { type BookData, useBookDataStore } from '@/store/bookDataStore';
import { useLibraryStore } from '@/store/libraryStore';
import { getLocalBookFilename } from '@/utils/book';
import { driveBookHash, driveCopyHash } from '@/utils/drive';
import { book, cacheOf, createFakeAppService, driveBook, media, scanOf } from './driveTestUtils';

type DownloadOpts = { onProgress?: (loaded: number, total: number) => void; signal?: AbortSignal };

describe('openDriveEpub', () => {
  const download = vi.fn();
  let fake: ReturnType<typeof createFakeAppService>;
  let stub: Book;

  const writeCache = (modifiedTime: string, md5Checksum: string) =>
    saveScanCache(
      appTextStore(fake.appService),
      cacheOf(
        scanOf([
          driveBook('f1', 'A', {
            epubs: [
              {
                key: 'e1',
                label: 'Standard',
                file: media('e1', 'A.epub', { modifiedTime, md5Checksum }),
              },
            ],
          }),
        ]),
      ),
    );
  const fileBytes = (copy: Book) =>
    Array.from(
      new Uint8Array(fake.files.get(fake.key(getLocalBookFilename(copy), 'Books')) as ArrayBuffer),
    );

  beforeEach(async () => {
    vi.clearAllMocks();
    fake = createFakeAppService();
    vi.mocked(createDriveApi).mockReturnValue({ download } as unknown as DriveApi);
    download.mockResolvedValue(new Uint8Array([1, 2, 3]));
    await writeCache('t1', 'm1');
    stub = book(driveBookHash('f1'), {
      format: 'GDRIVE',
      filePath: 'gdrive://f1',
      title: 'A Title',
      author: 'An Author',
      updatedAt: 10,
    });
    useLibraryStore.getState().setLibrary([stub]);
    fake.files.set(fake.key(`${stub.hash}/cover.png`, 'Books'), new ArrayBuffer(2));
  });

  test('downloads the edition into a hidden copy record and stamps it', async () => {
    download.mockImplementation(async (_id: string, opts: DownloadOpts) => {
      opts.onProgress?.(2, 4);
      opts.onProgress?.(4, 4);
      return new Uint8Array([1, 2, 3, 4]);
    });
    const onProgress = vi.fn();
    const copy = await openDriveEpub(fake.appService, stub, 'e1', { onProgress });

    expect(download).toHaveBeenCalledWith('e1', expect.objectContaining({ onProgress }));
    expect(onProgress).toHaveBeenLastCalledWith(4, 4);
    expect(copy).toMatchObject({
      hash: driveCopyHash('e1'),
      format: 'EPUB',
      driveBook: stub.hash,
      title: 'A Title',
      author: 'An Author',
      downloadedAt: expect.any(Number),
      coverHash: `cover-${copy.hash}`,
    });
    expect(fileBytes(copy)).toEqual([1, 2, 3, 4]);
    expect(fake.files.has(fake.key(`${copy.hash}/cover.png`, 'Books'))).toBe(true);
    expect(await getCopyStamp(fake.appService, stub.hash, 'e1')).toEqual({
      modifiedTime: 't1',
      md5Checksum: 'm1',
    });
    expect(await getLastEdition(fake.appService, stub.hash)).toEqual({ kind: 'epub', key: 'e1' });
    const library = useLibraryStore.getState().library;
    expect(library.find((b) => b.hash === stub.hash)!.updatedAt).toBeGreaterThan(10);
    expect(library.find((b) => b.hash === copy.hash)).toEqual(copy);
    expect(fake.saved.at(-1)).toEqual(library);
  });

  test('a failed cover copy is logged without the URL its error names', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    vi.spyOn(fake.appService, 'copyFile').mockRejectedValueOnce(
      new Error('failed for url (https://a.example/SENTINEL-ID)'),
    );
    await openDriveEpub(fake.appService, stub, 'e1');
    expect(warn.mock.calls).toEqual([
      ['[DriveLibrary] copy cover failed', 'Error: failed for url (<url>)'],
    ]);
    warn.mockRestore();
  });

  test('reuses a current copy without downloading', async () => {
    const first = await openDriveEpub(fake.appService, stub, 'e1');
    download.mockClear();
    const again = await openDriveEpub(fake.appService, stub, 'e1');
    expect(download).not.toHaveBeenCalled();
    expect(again.hash).toBe(first.hash);
  });

  test('re-downloads a changed Drive version into the same record', async () => {
    const first = await openDriveEpub(fake.appService, stub, 'e1');
    await writeCache('t2', 'm2');
    download.mockClear();
    download.mockResolvedValue(new Uint8Array([9]));
    // The reader left the old parsed book under the hash the new file reuses.
    useBookDataStore.setState({ booksData: { [first.hash]: {} as BookData } });
    const again = await openDriveEpub(fake.appService, stub, 'e1');

    expect(useBookDataStore.getState().getBookData(first.hash)).toBeNull();
    expect(download).toHaveBeenCalledTimes(1);
    expect(again.hash).toBe(first.hash);
    expect(fileBytes(again)).toEqual([9]);
    expect(await getCopyStamp(fake.appService, stub.hash, 'e1')).toEqual({
      modifiedTime: 't2',
      md5Checksum: 'm2',
    });
    const copies = useLibraryStore.getState().library.filter((b) => b.hash === first.hash);
    expect(copies).toHaveLength(1);
  });

  test('an aborted download leaves no record, file or stamp', async () => {
    const controller = new AbortController();
    download.mockImplementation(async (_id: string, opts: DownloadOpts) => {
      controller.abort();
      opts.signal?.throwIfAborted();
      return new Uint8Array([1]);
    });
    await expect(
      openDriveEpub(fake.appService, stub, 'e1', { signal: controller.signal }),
    ).rejects.toThrow();
    expect(useLibraryStore.getState().library.map((b) => b.hash)).toEqual([stub.hash]);
    expect(fake.saved).toEqual([]);
    expect(await getCopyStamp(fake.appService, stub.hash, 'e1')).toBeNull();
    expect(await getLastEdition(fake.appService, stub.hash)).toBeNull();
  });
});
