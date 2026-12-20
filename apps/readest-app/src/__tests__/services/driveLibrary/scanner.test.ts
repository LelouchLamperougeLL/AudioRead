// @vitest-environment node
import { describe, expect, it, vi } from 'vitest';
import { DriveApiError } from '@/services/driveLibrary/driveApi';
import { scanDriveLibrary } from '@/services/driveLibrary/scanner';
import { FileSyncError } from '@/services/sync/file/provider';
import {
  DRIVE_FOLDER_MIME,
  DRIVE_SHORTCUT_MIME,
  MULTI_FILE_AUDIO_KEY,
  type DriveBook,
  type DriveFile,
} from '@/services/driveLibrary/types';

const folder = (id: string, name: string): DriveFile => ({ id, name, mimeType: DRIVE_FOLDER_MIME });
const shortcut = (id: string, name: string, targetId: string): DriveFile => ({
  id,
  name,
  mimeType: DRIVE_SHORTCUT_MIME,
  shortcutDetails: { targetId, targetMimeType: DRIVE_FOLDER_MIME },
});
const file = (id: string, name: string, size = 1000, thumb?: string): DriveFile => ({
  id,
  name,
  mimeType: 'application/octet-stream',
  size: String(size),
  ...(thumb ? { thumbnailLink: thumb } : {}),
});

const fakeApi = (
  metadata: Record<string, DriveFile>,
  children: Record<string, DriveFile[]>,
  opts: { failing?: Record<string, Error>; delay?: (id: string) => number } = {},
) => ({
  getFile: vi.fn(async (id: string) => {
    const meta = metadata[id];
    if (!meta) throw new Error(`Missing metadata for ${id}`);
    return meta;
  }),
  listChildren: vi.fn(async (id: string) => {
    const ms = opts.delay?.(id) ?? 0;
    if (ms) await new Promise((r) => setTimeout(r, ms));
    const failure = opts.failing?.[id];
    if (failure) throw failure;
    return children[id] ?? [];
  }),
});

const byId = (books: DriveBook[], id: string) => {
  const book = books.find((b) => b.folderId === id);
  if (!book) throw new Error(`no book ${id}`);
  return book;
};

const vaultMetadata = {
  shortcut_root: shortcut('shortcut_root', 'Audiobooks', 'audiobooks_root'),
  audiobooks_root: folder('audiobooks_root', 'Audiobooks'),
};
const vaultChildren: Record<string, DriveFile[]> = {
  audiobooks_root: [
    folder('elderlings', '[Robin Hobb; 1995-2017] The Realm of the Elderlings'),
    folder('martian', '[Andy Weir; 2011] The Martian'),
    folder('multifile', '[Custom] Multi Track Book'),
  ],
  elderlings: [folder('farseer', '[1995-1997] The Farseer Trilogy')],
  farseer: [
    folder('maps_dir', 'Maps & Illustrations'),
    folder('apprentice', "[1995] Assassin's Apprentice"),
  ],
  maps_dir: [file('map_img', '001 Six Duchies.jpg')],
  apprentice: [
    file('app_epub', "Assassin's Apprentice [Robin Hobb].epub", 15_000_000),
    file('app_m4b', "Assassin's Apprentice [Joe Eyre].m4b", 900_000_000),
    file('app_txt', "Assassin's Apprentice.txt", 1200),
    file('app_png', "Assassin's Apprentice.png", 4_000_000, 'https://thumb/app'),
  ],
  martian: [
    file('martian_epub', 'The Martian [Andy Weir].epub', 2_200_000),
    file('martian_bray_m4b', 'The Martian [R.C. Bray].m4b', 954_000_000),
    file('martian_bray_txt', 'The Martian [R.C. Bray].txt', 4988),
    file('martian_wheaton_m4b', 'The Martian [Wil Wheaton].m4b', 633_000_000),
    file('martian_bare_txt', 'The Martian.txt', 5160),
    file('martian_png', 'The Martian.png', 5_200_000, 'https://thumb/martian'),
  ],
  multifile: [
    file('mf_epub', 'Book.epub'),
    file('mf_10', '10_Chapter_10.mp3'),
    file('mf_02', '02_Chapter_2.mp3'),
  ],
};

describe('the watch set', () => {
  const metadata = {
    link_root: { ...shortcut('link_root', 'My Vault', 'real_root'), ownedByMe: true },
    real_root: { ...folder('real_root', 'Audiobooks'), ownedByMe: false },
  };
  const children = {
    real_root: [
      folder('series', 'Series'),
      folder('maps', 'Maps'),
      shortcut('sc_book', 'Linked Book', 'linked_book'),
    ],
    series: [folder('book', 'Book')],
    book: [file('ep', 'Book.epub', 10), folder('sync_book', 'Sync')],
    sync_book: [file('gnp', 'Book.gnp', 20)],
    maps: [file('map_img', 'Map.jpg')],
    linked_book: [file('ep2', 'Linked Book.epub', 30)],
  };

  it('the scan returns its watch set', async () => {
    const { watch } = await scanDriveLibrary(fakeApi(metadata, children), 'link_root');

    expect([...watch!.folders].sort()).toEqual([
      'book',
      'linked_book',
      'real_root',
      'series',
      'sync_book',
    ]);
    expect(watch!.items).toEqual({
      link_root: 'My Vault',
      real_root: 'Audiobooks',
      series: 'Series',
      maps: 'Maps',
      sc_book: 'Linked Book',
      linked_book: '',
      book: 'Book',
      ep: 'Book.epub|||10',
      sync_book: 'Sync',
      gnp: 'Book.gnp|||20',
      ep2: 'Linked Book.epub|||30',
    });
    expect(watch!.rootOwnedByMe).toBe(false);
  });

  it('rootOwnedByMe is the ownedByMe of a root that is no shortcut', async () => {
    const scanOwned = async (ownedByMe?: boolean) => {
      const root = { ...folder('root', 'Audiobooks'), ownedByMe };
      return (await scanDriveLibrary(fakeApi({ root }, {}), 'root')).watch!.rootOwnedByMe;
    };
    expect(await scanOwned(true)).toBe(true);
    expect(await scanOwned(false)).toBe(false);
    expect(await scanOwned()).toBe(false);
  });

  it("a folder's stamp is its name, a file's has its modifiedTime, md5 and size", async () => {
    const version = { modifiedTime: '2026-02-02T00:00:00Z', md5Checksum: 'md5-e' };
    const { watch } = await scanDriveLibrary(
      fakeApi(
        { root: folder('root', 'Audiobooks') },
        {
          root: [
            { ...folder('b', 'Book'), modifiedTime: '2026-03-03T00:00:00Z' },
            { ...file('e', 'Loose.epub', 42), ...version },
          ],
        },
      ),
      'root',
    );
    expect(watch!.items['b']).toBe('Book');
    expect(watch!.items['e']).toBe('Loose.epub|2026-02-02T00:00:00Z|md5-e|42');
  });

  it.each([
    ['before', ['sc', 'b']],
    ['after', ['b', 'sc']],
  ])('a shortcut listed %s its target leaves the target its own stamp', async (_label, order) => {
    const entries: Record<string, DriveFile> = {
      sc: shortcut('sc', 'Link', 'b'),
      b: folder('b', 'Book'),
    };
    const { watch } = await scanDriveLibrary(
      fakeApi({ root: folder('root', 'Audiobooks') }, { root: order.map((id) => entries[id]!) }),
      'root',
    );
    expect(watch!.items['b']).toBe('Book');
  });

  it('a folder that failed to list is no watched folder and adds no children', async () => {
    const denied = new DriveApiError(403, 'Drive list failed (403)');
    const { watch, failedFolderIds } = await scanDriveLibrary(
      fakeApi(metadata, children, { failing: { sync_book: denied, linked_book: denied } }),
      'link_root',
    );
    expect(failedFolderIds).toEqual(['sync_book', 'linked_book']);
    expect([...watch!.folders].sort()).toEqual(['book', 'real_root', 'series']);
    expect(watch!.items).toHaveProperty('sync_book');
    expect(watch!.items).not.toHaveProperty('gnp');
    expect(watch!.items).not.toHaveProperty('ep2');
  });
});

describe('scanDriveLibrary', () => {
  it("carries the cover image's modifiedTime and md5Checksum on the book's cover", async () => {
    const version = { modifiedTime: '2026-02-02T00:00:00Z', md5Checksum: 'md5-c' };
    const api = fakeApi(
      { root: folder('root', 'Audiobooks') },
      {
        root: [folder('b', 'Book')],
        b: [file('e', 'Book.epub'), { ...file('c', 'Book.png'), ...version }],
      },
    );
    const result = await scanDriveLibrary(api, 'root');

    expect(byId(result.books, 'b').cover).toEqual({ fileId: 'c', ...version });
  });

  it('scans nested series, skips auxiliary folders and pairs multi-editions', async () => {
    const api = fakeApi(vaultMetadata, vaultChildren);
    const result = await scanDriveLibrary(api, 'shortcut_root');

    expect(result.rootId).toBe('audiobooks_root');
    expect(result.rootName).toBe('Audiobooks');
    expect(result.books).toHaveLength(3);
    expect(result.books.some((b) => b.folderId === 'maps_dir')).toBe(false);
    expect(api.listChildren).not.toHaveBeenCalledWith('maps_dir');

    const apprentice = byId(result.books, 'apprentice');
    expect(apprentice.title).toBe("Assassin's Apprentice");
    expect(apprentice.author).toBe('Robin Hobb');
    expect(apprentice.seriesPath).toEqual(['The Realm of the Elderlings', 'The Farseer Trilogy']);
    expect(apprentice.cover?.thumbnailLink).toBe('https://thumb/app');

    const martian = byId(result.books, 'martian');
    expect(martian.author).toBe('Andy Weir');
    expect(martian.year).toBe('2011');
    expect(martian.seriesPath).toEqual([]);
    expect(martian.epubs.map((e) => [e.key, e.label])).toEqual([['martian_epub', 'Andy Weir']]);
    const [bray, wheaton] = martian.audio;
    expect(bray!.key).toBe('martian_bray_m4b');
    expect(bray!.type).toBe('single');
    expect(bray!.label).toBe('R.C. Bray');
    expect(bray!.tracks.map((t) => t.fileId)).toEqual(['martian_bray_m4b']);
    expect(bray!.totalSize).toBe(954_000_000);
    expect(bray!.chapterTxt?.fileId).toBe('martian_bray_txt');
    expect(bray!.cover).toEqual({ fileId: 'martian_png', thumbnailLink: 'https://thumb/martian' });
    expect(wheaton!.key).toBe('martian_wheaton_m4b');
    expect(wheaton!.label).toBe('Wil Wheaton');
    expect(wheaton!.chapterTxt?.fileId).toBe('martian_bare_txt');
    expect(wheaton!.cover?.fileId).toBe('martian_png');
    expect(martian.chapterTxts.map((t) => t.fileId)).toEqual([
      'martian_bray_txt',
      'martian_bare_txt',
    ]);
    expect(martian.cover?.fileId).toBe('martian_png');

    const multi = byId(result.books, 'multifile');
    expect(multi.audio).toHaveLength(1);
    expect(multi.audio[0]!.key).toBe(MULTI_FILE_AUDIO_KEY);
    expect(multi.audio[0]!.type).toBe('multi');
    expect(multi.audio[0]!.tracks.map((t) => t.fileId)).toEqual(['mf_02', 'mf_10']);
    expect(multi.audio[0]!.totalSize).toBe(2000);

    // Final sort: (seriesSortKey, bookSortKey, title).
    expect(result.books.map((b) => b.folderId)).toEqual(['martian', 'multifile', 'apprentice']);
    expect(result.failedFolderIds).toEqual([]);
  });

  it('records a 403 folder as failed and keeps the healthy books', async () => {
    const api = fakeApi(
      { root: folder('root', 'Audiobooks') },
      {
        root: [
          folder('good_book', '[Author One] Healthy Book'),
          folder('bad_folder', 'Broken Subfolder'),
          folder('existing_book', '[Author Two] Old Book'),
        ],
        good_book: [file('g_epub', 'Healthy.epub', 1_000_000)],
        existing_book: [file('e_epub', 'Old.epub', 1_000_000)],
      },
      { failing: { bad_folder: new DriveApiError(403, 'Drive list failed (403)') } },
    );
    const result = await scanDriveLibrary(api, 'root');
    expect(result.failedFolderIds).toEqual(['bad_folder']);
    expect(result.errorMessages).toEqual(['Drive list failed (403)']);
    expect(result.books.map((b) => b.folderId).sort()).toEqual(['existing_book', 'good_book']);
    expect(result.foldersVisited).toBe(4);
  });

  it('stops the whole scan when the sign-in fails in a subfolder', async () => {
    const expired = new FileSyncError('Google Drive sign-in expired; reconnect', 'AUTH_FAILED');
    const api = fakeApi(
      { root: folder('root', 'Audiobooks') },
      {
        root: [
          folder('good_book', '[Author One] Healthy Book'),
          folder('bad_folder', 'Broken Subfolder'),
        ],
        good_book: [file('g_epub', 'Healthy.epub', 1_000_000)],
      },
      { failing: { bad_folder: expired } },
    );
    await expect(scanDriveLibrary(api, 'root')).rejects.toBe(expired);
  });

  it('stops the whole scan when the connection drops in a subfolder', async () => {
    const api = fakeApi(
      { root: folder('root', 'Audiobooks') },
      { root: [folder('bad_folder', 'Broken Subfolder')] },
      { failing: { bad_folder: new TypeError('Failed to fetch') } },
    );
    await expect(scanDriveLibrary(api, 'root')).rejects.toThrow('Failed to fetch');
  });

  it('throws when the root folder cannot be resolved', async () => {
    const api = fakeApi({}, { raw_root: [file('e', 'Solo.epub')] });
    await expect(scanDriveLibrary(api, 'raw_root')).rejects.toThrow(
      'Missing metadata for raw_root',
    );
    expect(api.listChildren).not.toHaveBeenCalled();
  });

  it('throws when listing the root folder fails', async () => {
    const api = fakeApi(vaultMetadata, vaultChildren, {
      failing: { audiobooks_root: new DriveApiError(403, 'Drive list failed (403): Forbidden') },
    });
    await expect(scanDriveLibrary(api, 'shortcut_root')).rejects.toThrow('Forbidden');
  });

  it('throws when a subfolder listing fails with 401 after the forced refresh', async () => {
    const api = fakeApi(vaultMetadata, vaultChildren, {
      failing: { farseer: new DriveApiError(401, 'Drive list failed (401): ') },
    });
    const err = await scanDriveLibrary(api, 'shortcut_root').catch((e: unknown) => e);
    expect(err).toBeInstanceOf(DriveApiError);
    expect((err as DriveApiError).status).toBe(401);
  });

  it('fills ancestorIds aligned with seriesPath, root excluded', async () => {
    const result = await scanDriveLibrary(fakeApi(vaultMetadata, vaultChildren), 'shortcut_root');
    expect(byId(result.books, 'apprentice').ancestorIds).toEqual(['elderlings', 'farseer']);
    expect(byId(result.books, 'martian').ancestorIds).toEqual([]);
  });

  it('attaches Sync files to the book and never walks Sync as a book', async () => {
    const api = fakeApi(
      { root: folder('root', 'Audiobooks') },
      {
        root: [folder('book', '[A] Book')],
        book: [
          file('ep', 'Book.epub'),
          folder('sync_dir', ' Sync '),
          folder('covers_dir', 'Covers'),
        ],
        sync_dir: [
          file('m', 'manifest.json'),
          file('g', 'Book.gnp'),
          file('me', 'Book.marked.epub'),
          file('x', 'notes.txt'),
          folder('nested', 'Nested'),
        ],
        covers_dir: [file('ce', 'Cover.epub')],
      },
    );
    const result = await scanDriveLibrary(api, 'root');
    expect(result.books.map((b) => b.folderId)).toEqual(['book']);
    expect(result.books[0]!.syncFiles).toEqual([
      { role: 'gnp', label: 'Book', file: expect.objectContaining({ fileId: 'g' }) },
      {
        role: 'marked-epub',
        label: 'Book.marked',
        file: expect.objectContaining({ fileId: 'me' }),
      },
      { role: 'manifest', label: 'manifest', file: expect.objectContaining({ fileId: 'm' }) },
    ]);
    expect(api.listChildren).not.toHaveBeenCalledWith('covers_dir');
    expect(api.listChildren.mock.calls.map(([id]) => id)).toEqual(['root', 'book', 'sync_dir']);
  });

  const syncRoot = { root: folder('root', 'Audiobooks') };
  const syncedChildren = {
    root: [folder('book', '[A] Book')],
    book: [file('ep', 'Book.epub'), folder('sync_dir', 'Sync')],
  };

  it('a failed Sync listing marks the book and records the folder', async () => {
    const api = fakeApi(syncRoot, syncedChildren, {
      failing: { sync_dir: new DriveApiError(503, 'Drive list failed (503)') },
    });
    const result = await scanDriveLibrary(api, 'root');
    expect(result.books.map((b) => b.folderId)).toEqual(['book']);
    expect(result.books[0]!.syncListingFailed).toBe(true);
    expect(result.failedFolderIds).toEqual(['sync_dir']);
    expect(result.errorMessages).toEqual(['Drive list failed (503)']);
  });

  it('a sign-in failure in a Sync listing stops the scan', async () => {
    for (const failure of [
      new FileSyncError('Google Drive sign-in expired; reconnect', 'AUTH_FAILED'),
      new DriveApiError(401, 'Drive list failed (401)'),
    ]) {
      const api = fakeApi(syncRoot, syncedChildren, { failing: { sync_dir: failure } });
      await expect(scanDriveLibrary(api, 'root')).rejects.toBe(failure);
    }
  });

  it.each([
    ['the root', 'root'],
    ["a book's Sync folder", 'sync_dir'],
  ])('an abort wins over a failing listing of %s', async (_, failingId) => {
    const controller = new AbortController();
    const api = fakeApi(syncRoot, syncedChildren);
    const list = api.listChildren.getMockImplementation()!;
    api.listChildren.mockImplementation(async (id) => {
      if (id !== failingId) return list(id);
      controller.abort();
      throw new DriveApiError(503, 'Drive list failed (503)');
    });
    await expect(
      scanDriveLibrary(api, 'root', { signal: controller.signal }),
    ).rejects.toMatchObject({ name: 'AbortError' });
  });

  describe('sole-candidate companion', () => {
    const scanBook = async (names: string[]) => {
      const api = fakeApi(
        { root: folder('root', 'Audiobooks') },
        { root: [folder('book', '[A] X')], book: names.map((n) => file(n, n)) },
      );
      return (await scanDriveLibrary(api, 'root')).books[0]!;
    };

    it('does not pair a txt or image tagged for another edition', async () => {
      const book = await scanBook([
        'X [Rosamund Pike].m4b',
        'X [Juliet Stevenson].m4b',
        'X [Juliet Stevenson].txt',
        'X [Juliet Stevenson].jpg',
      ]);
      const [stevenson, pike] = book.audio;
      expect(pike!.chapterTxt).toBeUndefined();
      expect(pike!.cover).toBeUndefined();
      expect(stevenson!.chapterTxt?.name).toBe('X [Juliet Stevenson].txt');
      expect(stevenson!.cover?.fileId).toBe('X [Juliet Stevenson].jpg');
    });

    it('still pairs a sole companion carrying the same tag, case-insensitively', async () => {
      const book = await scanBook(['X [Rosamund Pike].m4b', 'Y [rosamund pike].txt']);
      expect(book.audio[0]!.chapterTxt?.name).toBe('Y [rosamund pike].txt');
    });

    it("pairs the folder's only m4b with its sole companion whatever its tag", async () => {
      const book = await scanBook([
        'X [Rosamund Pike].m4b',
        'X [Juliet Stevenson].txt',
        'X [Juliet Stevenson].jpg',
      ]);
      expect(book.audio[0]!.chapterTxt?.name).toBe('X [Juliet Stevenson].txt');
      expect(book.audio[0]!.cover?.fileId).toBe('X [Juliet Stevenson].jpg');
    });

    it('with several m4bs pairs a sole companion tagged for neither with none', async () => {
      const book = await scanBook(['X [A].m4b', 'X [B].m4b', 'X [C].txt']);
      expect(book.audio.map((edition) => edition.chapterTxt)).toEqual([undefined, undefined]);
    });

    it('still pairs one m4b with one untagged companion', async () => {
      const book = await scanBook(['X [Rosamund Pike].m4b', 'Notes.txt', 'Art.jpg']);
      expect(book.audio[0]!.chapterTxt?.name).toBe('Notes.txt');
      expect(book.audio[0]!.cover?.fileId).toBe('Art.jpg');
    });
  });

  it('ignores desktop.ini and treats a folder as both a book and a parent', async () => {
    const api = fakeApi(
      { root: folder('root', 'Audiobooks') },
      {
        root: [folder('series', '[Author] Series'), file('ini', 'desktop.ini')],
        series: [file('omnibus', 'Omnibus.epub'), folder('vol1', '[2001] Volume 1')],
        vol1: [file('v1', 'Volume 1.m4b')],
      },
    );
    const result = await scanDriveLibrary(api, 'root');
    expect(result.books.map((b) => b.folderId)).toEqual(['series', 'vol1']);
    const vol1 = byId(result.books, 'vol1');
    expect(vol1.seriesPath).toEqual(['Series']);
    expect(vol1.author).toBe('Author');
    expect(byId(result.books, 'series').seriesPath).toEqual([]);
  });

  it('walks a folder reachable twice through a shortcut only once', async () => {
    const api = fakeApi(
      { root: folder('root', 'Audiobooks') },
      {
        root: [folder('book', 'Book'), shortcut('sc', 'Book link', 'book')],
        book: [file('ep', 'Book.epub')],
      },
    );
    const result = await scanDriveLibrary(api, 'root');
    expect(result.books).toHaveLength(1);
    expect(api.listChildren.mock.calls.filter(([id]) => id === 'book')).toHaveLength(1);
  });

  it('lets an m4b win over loose mp3 tracks in the same folder', async () => {
    const api = fakeApi(
      { root: folder('root', 'Audiobooks') },
      { root: [file('t1', '01.mp3'), file('b', 'Book.m4b'), file('t2', '02.m4a')] },
    );
    const [book] = (await scanDriveLibrary(api, 'root')).books;
    expect(book!.audio.map((a) => [a.key, a.type])).toEqual([['b', 'single']]);
  });

  it('orders EPUBs with non-annotated, non-illustrated and shorter names first', async () => {
    const api = fakeApi(
      { root: folder('root', 'Audiobooks') },
      {
        root: [
          file('ann', 'The Annotated Pride and Prejudice [Jane Austen; David M. Shapard].epub'),
          file('ill', 'Pride and Prejudice (Illustrated) [Jane Austen].epub'),
          file('long', 'Pride and Prejudice [Jane Austen].epub'),
          file('short', 'Pride and Prejudice.epub'),
        ],
      },
    );
    const [book] = (await scanDriveLibrary(api, 'root')).books;
    expect(book!.epubs.map((e) => e.key)).toEqual(['short', 'long', 'ill', 'ann']);
  });

  it('produces the same result with concurrency 1 and 4 under uneven latency', async () => {
    const delay = (id: string) => (id.length * 7) % 13;
    const sequential = await scanDriveLibrary(
      fakeApi(vaultMetadata, vaultChildren, { delay }),
      'shortcut_root',
      { concurrency: 1 },
    );
    const parallel = await scanDriveLibrary(
      fakeApi(vaultMetadata, vaultChildren, { delay }),
      'shortcut_root',
      { concurrency: 4 },
    );
    expect(parallel).toEqual(sequential);
  });

  it('reports progress and stops on abort', async () => {
    const progress: number[] = [];
    await scanDriveLibrary(fakeApi(vaultMetadata, vaultChildren), 'shortcut_root', {
      onProgress: (n) => progress.push(n),
    });
    expect(progress).toEqual([1, 2, 3, 4, 5, 6]);

    const controller = new AbortController();
    controller.abort();
    await expect(
      scanDriveLibrary(fakeApi(vaultMetadata, vaultChildren), 'shortcut_root', {
        signal: controller.signal,
      }),
    ).rejects.toThrow();
  });
});
