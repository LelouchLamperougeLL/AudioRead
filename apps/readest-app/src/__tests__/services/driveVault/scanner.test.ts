// @vitest-environment node
import { describe, expect, it } from 'vitest';
import {
  DriveApiClient,
  type FetchLike,
  parseFolderIdFromInput,
} from '@/services/driveVault/driveApi';
import { scanDriveLibrary } from '@/services/driveVault/scanner';
import {
  type DriveFile,
  type DriveVaultBook,
  MIME_FOLDER,
  MIME_SHORTCUT,
} from '@/services/driveVault/types';

const jsonResponse = (body: unknown, status = 200): Response =>
  new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });

const buildMockFetch = (opts: {
  childrenByFolder: Record<string, DriveFile[]>;
  metaById: Record<string, DriveFile>;
  rootFolders?: DriveFile[];
  sharedFolders?: DriveFile[];
  forbiddenFolders?: Set<string>;
}): FetchLike => {
  return async (input) => {
    const url = new URL(input);

    // Individual metadata request (`/drive/v3/files/<id>`)
    const fileMatch = /^\/drive\/v3\/files\/([^/]+)$/.exec(url.pathname);
    if (fileMatch) {
      const id = decodeURIComponent(fileMatch[1]!);
      const meta = opts.metaById[id];
      return meta ? jsonResponse(meta) : jsonResponse({ error: 'not found' }, 404);
    }

    if (url.pathname === '/drive/v3/drives') {
      return jsonResponse({ drives: [] });
    }

    const q = url.searchParams.get('q') ?? '';
    if (q.includes("'root' in parents")) {
      return jsonResponse({ files: opts.rootFolders ?? [] });
    }
    if (q.includes('sharedWithMe = true')) {
      return jsonResponse({ files: opts.sharedFolders ?? [] });
    }

    const parentMatch = /^'([^']+)' in parents/.exec(q);
    if (parentMatch) {
      const folderId = parentMatch[1]!;
      if (opts.forbiddenFolders?.has(folderId)) {
        return jsonResponse({ error: { message: 'Forbidden' } }, 403);
      }
      return jsonResponse({ files: opts.childrenByFolder[folderId] ?? [] });
    }

    return jsonResponse({ files: [] });
  };
};

describe('DriveApiClient & scanner', () => {
  it('parses Google Drive folder URLs and raw IDs cleanly', () => {
    expect(
      parseFolderIdFromInput(
        'https://drive.google.com/drive/folders/1AbCdEfGhIjKlMnOp?usp=sharing',
      ),
    ).toBe('1AbCdEfGhIjKlMnOp');
    expect(parseFolderIdFromInput('https://drive.google.com/open?id=1AbCdEfGhIjKlMnOp')).toBe(
      '1AbCdEfGhIjKlMnOp',
    );
    expect(parseFolderIdFromInput('1AbCdEfGhIjKlMnOp')).toBe('1AbCdEfGhIjKlMnOp');
    expect(parseFolderIdFromInput('short')).toBeNull();
  });

  it('detects The Vault\\Audiobooks through shared shortcuts and rejects when absent', async () => {
    const fetchFound = buildMockFetch({
      metaById: {},
      sharedFolders: [
        {
          id: 'shortcut-vault',
          name: 'The Vault',
          mimeType: MIME_SHORTCUT,
          shortcutDetails: { targetId: 'real-vault-id', targetMimeType: MIME_FOLDER },
        },
      ],
      childrenByFolder: {
        'real-vault-id': [{ id: 'audiobooks-id', name: 'Audiobooks', mimeType: MIME_FOLDER }],
      },
    });
    const apiFound = new DriveApiClient({ getAccessToken: async () => 'tok', fetchFn: fetchFound });
    expect(await apiFound.verifyTheVaultAudiobooksAccess()).toEqual({
      found: true,
      vaultRootId: 'real-vault-id',
      vaultName: 'The Vault',
      audiobooksFolderId: 'audiobooks-id',
    });

    const fetchMissing = buildMockFetch({
      metaById: {},
      sharedFolders: [{ id: 'some-dir', name: 'Other Folder', mimeType: MIME_FOLDER }],
      childrenByFolder: {},
    });
    const apiMissing = new DriveApiClient({
      getAccessToken: async () => 'tok',
      fetchFn: fetchMissing,
    });
    expect(await apiMissing.verifyTheVaultAudiobooksAccess()).toEqual({ found: false });
  });

  it('scans nested series/book folders, Sync/ artifacts, natural tracks, and preserves progress on 403s', async () => {
    const api = new DriveApiClient({
      getAccessToken: async () => 'tok',
      sleep: async () => {},
      fetchFn: buildMockFetch({
        metaById: {
          'root-audio': { id: 'root-audio', name: 'Audiobooks', mimeType: MIME_FOLDER },
        },
        forbiddenFolders: new Set(['forbidden-dir']),
        childrenByFolder: {
          'root-audio': [
            { id: 'series-cosmere', name: '[Brandon Sanderson] Cosmere', mimeType: MIME_FOLDER },
            { id: 'forbidden-dir', name: 'Locked Shelf', mimeType: MIME_FOLDER },
          ],
          'series-cosmere': [
            { id: 'book-way', name: '[2010] The Way of Kings', mimeType: MIME_FOLDER },
            { id: 'book-elantris', name: 'Elantris', mimeType: MIME_FOLDER },
          ],
          'book-way': [
            { id: 'maps-dir', name: 'Maps', mimeType: MIME_FOLDER },
            { id: 'sync-dir', name: 'Sync', mimeType: MIME_FOLDER },
            {
              id: 'way-epub',
              name: 'The Way of Kings.epub',
              mimeType: 'application/epub+zip',
              size: '1200',
            },
            {
              id: 'way-m4b',
              name: 'The Way of Kings [Michael Kramer].m4b',
              mimeType: 'audio/mp4',
              size: '500000',
            },
            { id: 'way-txt', name: 'The Way of Kings.txt', mimeType: 'text/plain', size: '300' },
            {
              id: 'way-cov',
              name: 'cover.jpg',
              mimeType: 'image/jpeg',
              thumbnailLink: 'https://thumb/1',
            },
          ],
          'sync-dir': [
            { id: 'sync-m', name: 'manifest.json', mimeType: 'application/json', size: '50' },
            { id: 'sync-g', name: 'align.gnp', mimeType: 'application/octet-stream', size: '200' },
          ],
          'book-elantris': [
            { id: 'tr-10', name: 'Part 10.mp3', mimeType: 'audio/mpeg', size: '900' },
            { id: 'tr-2', name: 'Part 2.mp3', mimeType: 'audio/mpeg', size: '800' },
          ],
        },
      }),
    });

    const existingWay: DriveVaultBook = {
      bookId: 'book-way',
      title: 'Old',
      rawFolderName: '[2010] The Way of Kings',
      author: null,
      year: '2010',
      seriesPath: '',
      seriesSortKey: '',
      bookSortKey: '',
      coverDriveFileId: null,
      coverThumbnailLink: null,
      hasMapsSubfolder: false,
      hasSyncFolder: false,
      audioType: 'single_m4b',
      selectedEpubFileId: 'way-epub',
      selectedAudioKey: 'way-m4b',
      mediaFiles: [],
      importedEpubHash: 'cached-hash-123',
      lastAudioPositionSec: 420,
      audioDurationSec: 9999,
      syncedAt: 1,
    };

    const outcome = await scanDriveLibrary(api, {
      rootFolderId: 'root-audio',
      existingBooks: new Map([[existingWay.bookId, existingWay]]),
      nowEpochMs: 123456,
    });

    expect(outcome.hadErrors).toBe(true);
    expect(outcome.failedFolderIds).toEqual(['forbidden-dir']);
    expect(outcome.books).toHaveLength(2);

    const way = outcome.books.find((b) => b.bookId === 'book-way')!;
    expect(way.author).toBe('Brandon Sanderson');
    expect(way.year).toBe('2010');
    expect(way.seriesPath).toBe('Cosmere');
    expect(way.hasMapsSubfolder).toBe(true);
    expect(way.hasSyncFolder).toBe(true);
    expect(way.importedEpubHash).toBe('cached-hash-123');
    expect(way.lastAudioPositionSec).toBe(420);
    expect(way.audioDurationSec).toBe(9999);
    const m4b = way.mediaFiles.find((m) => m.role === 'm4b')!;
    expect(m4b.pairedChapterTxtFileId).toBe('way-txt');
    expect(way.mediaFiles.map((m) => m.role)).toContain('sync_gnp');

    const elantris = outcome.books.find((b) => b.bookId === 'book-elantris')!;
    expect(elantris.audioType).toBe('multi_file');
    expect(
      elantris.mediaFiles.filter((m) => m.role === 'audio_track').map((m) => m.fileName),
    ).toEqual(['Part 2.mp3', 'Part 10.mp3']);
  });
});
