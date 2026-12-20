import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Mock } from 'vitest';
import type {
  AudiobookProgressHooks,
  AudiobookSource,
} from '@/services/audiobook/AudiobookController';
import type { DriveApi } from '@/services/driveLibrary/driveApi';
import type { TextStore } from '@/services/driveLibrary/scanCache';
import type { DriveAudioPosition } from '@/services/driveLibrary/state';
import type {
  DriveAudioEdition,
  DriveBook,
  DriveMediaFile,
  DriveScanCache,
} from '@/services/driveLibrary/types';
import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';

const mocks = vi.hoisted(() => ({
  api: null as DriveApi | null,
  store: null as TextStore | null,
  getAccessToken: vi.fn(async (_minValidityMs?: number) => 'tok-1'),
  getMediaProxyBase: vi.fn(async (_grant?: unknown): Promise<string | null> => 'http://proxy/s'),
  probeAudioDuration: vi.fn(async (_url: string) => Number.NaN),
  getLastEdition: vi.fn(async (): Promise<{ kind: 'epub' | 'audio'; key: string } | null> => null),
  getAudioPosition: vi.fn(
    async (_app: unknown, _hash: string, _key: string): Promise<DriveAudioPosition | null> => null,
  ),
  saveAudioPosition: vi.fn(async (..._args: unknown[]) => {}),
  getSessionByHash: vi.fn(() => null as { bookKey: string; controller: unknown } | null),
  claim: vi.fn(),
  controllerCtor: vi.fn(),
  clockRegrant: null as (() => Promise<void>) | null,
}));

vi.mock('@/services/driveLibrary/client', () => ({ createDriveApi: () => mocks.api }));

vi.mock('@/services/driveLibrary/scanCache', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/driveLibrary/scanCache')>()),
  appTextStore: () => mocks.store,
}));

vi.mock('@/services/driveLibrary/state', () => ({
  getLastEdition: mocks.getLastEdition,
  getAudioPosition: mocks.getAudioPosition,
  saveAudioPosition: mocks.saveAudioPosition,
}));

vi.mock('@/services/sync/providers/gdrive/googleConnection', () => ({
  getGoogleAuth: () => ({ getAccessToken: mocks.getAccessToken }),
}));

vi.mock('@/services/audiobook/mediaProxy', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/audiobook/mediaProxy')>()),
  getMediaProxyBase: mocks.getMediaProxyBase,
}));

vi.mock('@/services/opds/audioStream', () => ({ probeAudioDuration: mocks.probeAudioDuration }));

vi.mock('@/services/tts/TTSSessionManager', () => ({
  ttsSessionManager: { getSessionByHash: mocks.getSessionByHash, claim: mocks.claim },
}));

// The controller and the clock have their own tests; here we only look at
// what the opener builds them with.
vi.mock('@/services/audiobook/AudiobookController', () => ({
  AudiobookController: vi.fn().mockImplementation(function (
    this: Record<string, unknown>,
    source: unknown,
    clock: unknown,
    hooks: unknown,
  ) {
    mocks.controllerCtor(source, clock, hooks);
    Object.assign(this, { kind: 'audiobook', terminated: false, getCurrentChapter: () => null });
  }),
}));

vi.mock('@/services/driveLibrary/driveAudioClock', () => ({
  DriveAudioClock: vi.fn().mockImplementation(function (regrant: () => Promise<void>) {
    mocks.clockRegrant = regrant;
  }),
}));

import { proxiedMediaUrl } from '@/services/audiobook/mediaProxy';
import { DriveApi as RealDriveApi } from '@/services/driveLibrary/driveApi';
import { openDriveAudiobookSession } from '@/services/driveLibrary/openDriveAudiobook';
import { SCAN_CACHE_PATH, mp4StampFor } from '@/services/driveLibrary/scanCache';
import { MULTI_FILE_AUDIO_KEY } from '@/services/driveLibrary/types';
import { FileSyncError } from '@/services/sync/file/provider';
import { useLibraryStore } from '@/store/libraryStore';
import { driveBookHash, makeDriveBookFilePath } from '@/utils/drive';
import { eventDispatcher } from '@/utils/event';

// --- MP4 bytes, read back through DriveApi.readRange ---
const concat = (...parts: Uint8Array[]) => {
  const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
  let pos = 0;
  for (const p of parts) {
    out.set(p, pos);
    pos += p.length;
  }
  return out;
};
const u32 = (v: number) => {
  const b = new Uint8Array(4);
  new DataView(b.buffer).setUint32(0, v);
  return b;
};
const u64 = (v: number) => {
  const b = new Uint8Array(8);
  new DataView(b.buffer).setBigUint64(0, BigInt(v));
  return b;
};
const text = (s: string) => new TextEncoder().encode(s);
const box = (type: string, ...payload: Uint8Array[]) => {
  const body = concat(...payload);
  return concat(u32(8 + body.length), text(type), body);
};
const mp4 = (durationMs: number, chapters: [number, string][] = []) =>
  concat(
    box('ftyp', new Uint8Array(8)),
    box(
      'moov',
      box('mvhd', new Uint8Array(12), u32(1000), u32(durationMs), new Uint8Array(80)),
      ...(chapters.length
        ? [
            box(
              'udta',
              box(
                'chpl',
                new Uint8Array([1, 0, 0, 0]),
                u32(0),
                new Uint8Array([chapters.length]),
                ...chapters.flatMap(([ms, title]) => [
                  u64(ms * 10_000),
                  new Uint8Array([text(title).length]),
                  text(title),
                ]),
              ),
            ),
          ]
        : []),
    ),
  );

// --- fixtures ---
const FOLDER_ID = 'folder-1';
const HASH = driveBookHash(FOLDER_ID);
const BASE = 'http://proxy/s';
const HOUR_MS = 3_600_000;
const REGRANT_MS = 5 * 60_000;

const stub: Book = {
  hash: HASH,
  format: 'GDRIVE',
  filePath: makeDriveBookFilePath(FOLDER_ID),
  title: 'Dune',
  author: 'Frank Herbert',
  createdAt: 0,
  updatedAt: 0,
};

const media = (fileId: string, name: string): DriveMediaFile => ({
  fileId,
  name,
  size: 1000,
  mimeType: name.endsWith('.mp3') ? 'audio/mpeg' : 'audio/mp4',
  modifiedTime: '2024-05-01T00:00:00.000Z',
});

const m4bEdition = (key: string, extra: Partial<DriveAudioEdition> = {}): DriveAudioEdition => ({
  key,
  type: 'single',
  label: key,
  tracks: [media(key, `Dune (${key}).m4b`)],
  totalSize: 1000,
  ...extra,
});

const driveBook = (audio: DriveAudioEdition[]): DriveBook => ({
  folderId: FOLDER_ID,
  title: 'Dune',
  rawFolderName: 'Dune',
  seriesPath: [],
  ancestorIds: [],
  seriesSortKey: '',
  bookSortKey: '',
  epubs: [],
  audio,
  chapterTxts: [],
  syncFiles: [],
});

let storeFiles: Map<string, string>;
let bytes: Map<string, Uint8Array>;
let texts: Map<string, string>;
let readRange: Mock<DriveApi['readRange']>;
const appService = { saveLibraryBooks: vi.fn(async () => {}) } as unknown as AppService;

const writeCache = (audio: DriveAudioEdition[], mp4Facts: DriveScanCache['mp4'] = {}) => {
  const cache: DriveScanCache = {
    version: 1,
    scannedAt: 0,
    scan: {
      rootId: 'root',
      rootName: 'Audiobooks',
      books: [driveBook(audio)],
      failedFolderIds: [],
      errorMessages: [],
      foldersVisited: 1,
    },
    appliedGroups: {},
    mp4: mp4Facts,
  };
  storeFiles.set(SCAN_CACHE_PATH, JSON.stringify(cache));
};
const readCache = () => JSON.parse(storeFiles.get(SCAN_CACHE_PATH)!) as DriveScanCache;

const open = async () => {
  const session = await openDriveAudiobookSession({ appService, book: stub });
  const call = mocks.controllerCtor.mock.lastCall as
    | [AudiobookSource, unknown, AudiobookProgressHooks]
    | undefined;
  return { session, source: call?.[0], hooks: call?.[2] };
};

const trackKeys = (source: AudiobookSource | undefined) =>
  source?.tracks.map((track) => track.contentUrl);

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
  vi.clearAllMocks();
  mocks.getAccessToken.mockResolvedValue('tok-1');
  mocks.getMediaProxyBase.mockResolvedValue(BASE);
  mocks.getLastEdition.mockResolvedValue(null);
  mocks.getAudioPosition.mockResolvedValue(null);
  mocks.probeAudioDuration.mockResolvedValue(Number.NaN);
  mocks.getSessionByHash.mockReturnValue(null);
  storeFiles = new Map();
  bytes = new Map([
    ['m4b-a', mp4(HOUR_MS)],
    ['m4b-b', mp4(2 * HOUR_MS)],
  ]);
  texts = new Map();
  mocks.store = {
    read: async (path) => storeFiles.get(path) ?? null,
    write: async (path, value) => void storeFiles.set(path, value),
  };
  const api = new RealDriveApi({ fetchFn: vi.fn(), getAccessToken: async () => 'unused' });
  readRange = vi.fn<DriveApi['readRange']>(async (fileId, offset, length) =>
    (bytes.get(fileId) ?? new Uint8Array(0)).slice(offset, offset + length),
  );
  api.readRange = readRange;
  api.downloadText = vi.fn(async (fileId: string) => texts.get(fileId) ?? '');
  mocks.api = api;
  useLibraryStore.getState().setLibrary([stub]);
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  useLibraryStore.getState().setLibrary([]);
});

describe('openDriveAudiobookSession', () => {
  describe('edition choice', () => {
    it('plays the last edition the picker chose when it is audio and still exists', async () => {
      writeCache([m4bEdition('m4b-a'), m4bEdition('m4b-b')]);
      mocks.getLastEdition.mockResolvedValue({ kind: 'audio', key: 'm4b-b' });
      mocks.getAudioPosition.mockImplementation(async (_app, _hash, key) =>
        key === 'm4b-a' ? { positionSec: 5, durationSec: 3600, updatedAt: 999 } : null,
      );

      const { source } = await open();

      expect(trackKeys(source)).toEqual(['m4b-b']);
    });

    it('falls back to the edition with the newest saved position', async () => {
      writeCache([m4bEdition('m4b-a'), m4bEdition('m4b-b')]);
      mocks.getLastEdition.mockResolvedValue({ kind: 'epub', key: 'm4b-a' });
      mocks.getAudioPosition.mockImplementation(async (_app, _hash, key) =>
        key === 'm4b-a'
          ? { positionSec: 5, durationSec: 3600, updatedAt: 100 }
          : { positionSec: 9, durationSec: 7200, updatedAt: 200 },
      );

      const { source } = await open();

      expect(trackKeys(source)).toEqual(['m4b-b']);
    });

    it('falls back to the first edition when the last one is gone and nothing was played', async () => {
      writeCache([m4bEdition('m4b-a'), m4bEdition('m4b-b')]);
      mocks.getLastEdition.mockResolvedValue({ kind: 'audio', key: 'deleted' });

      const { source } = await open();

      expect(trackKeys(source)).toEqual(['m4b-a']);
    });
  });

  describe('single M4B', () => {
    it('takes the duration from mvhd by byte range and caches it under the file stamp', async () => {
      const edition = m4bEdition('m4b-a');
      writeCache([edition]);

      const { source } = await open();

      expect(readRange).toHaveBeenCalled();
      expect(source?.tracks).toEqual([
        expect.objectContaining({ index: 0, startOffset: 0, duration: 3600, contentUrl: 'm4b-a' }),
      ]);
      expect(readCache().mp4['m4b-a']).toMatchObject({
        durationMs: HOUR_MS,
        stamp: mp4StampFor(edition.tracks[0]!),
      });
    });

    it('falls back to the proxy duration probe, caching nothing, when the byte-range read throws', async () => {
      vi.spyOn(console, 'warn').mockImplementation(() => {});
      readRange.mockRejectedValue(new Error('network down'));
      mocks.probeAudioDuration.mockResolvedValue(3600);
      writeCache([m4bEdition('m4b-a')]);

      const { source } = await open();

      expect(mocks.probeAudioDuration).toHaveBeenCalledWith(source?.resolveUrl('m4b-a'));
      expect(source?.tracks[0]?.duration).toBe(3600);
      expect(source?.chapters).toEqual([{ id: 0, start: 0, end: 3600, title: 'Dune (m4b-a)' }]);
      expect(readCache().mp4['m4b-a']).toBeUndefined();
    });

    it('reads nothing from Drive when the cache holds this file version', async () => {
      const edition = m4bEdition('m4b-a');
      writeCache([edition], {
        'm4b-a': {
          durationMs: 2 * HOUR_MS,
          chapters: [{ index: 0, title: 'Cached', startMs: 0, endMs: 2 * HOUR_MS }],
          stamp: mp4StampFor(edition.tracks[0]!),
        },
      });

      const { source } = await open();

      expect(readRange).not.toHaveBeenCalled();
      expect(source?.tracks[0]?.duration).toBe(7200);
      expect(source?.chapters).toEqual([{ id: 0, start: 0, end: 7200, title: 'Cached' }]);
    });
  });

  describe('chapters', () => {
    it('prefers the paired .txt over the chpl chapters', async () => {
      bytes.set('m4b-a', mp4(HOUR_MS, [[0, 'Chpl One']]));
      texts.set('txt-a', '00:00:00 Opening\n00:30:00.500 Middle\n');
      writeCache([m4bEdition('m4b-a', { chapterTxt: media('txt-a', 'Dune.txt') })]);

      const { source } = await open();

      expect(source?.chapters).toEqual([
        { id: 0, start: 0, end: 1800.5, title: 'Opening' },
        { id: 1, start: 1800.5, end: 3600, title: 'Middle' },
      ]);
    });

    it('falls back to the chpl chapters and caches them', async () => {
      bytes.set(
        'm4b-a',
        mp4(HOUR_MS, [
          [0, 'Part One'],
          [1_800_000, 'Part Two'],
        ]),
      );
      writeCache([m4bEdition('m4b-a')]);

      const { source } = await open();

      expect(source?.chapters).toEqual([
        { id: 0, start: 0, end: 1800, title: 'Part One' },
        { id: 1, start: 1800, end: 3600, title: 'Part Two' },
      ]);
      expect(readCache().mp4['m4b-a']?.chapters).toHaveLength(2);
    });

    it('falls back to one chapter per track, caching nothing, when the chpl read throws', async () => {
      vi.spyOn(console, 'warn').mockImplementation(() => {});
      const edition = m4bEdition('m4b-a');
      writeCache([edition], {
        'm4b-a': { durationMs: HOUR_MS, stamp: mp4StampFor(edition.tracks[0]!) },
      });
      readRange.mockRejectedValue(new Error('network down'));

      const { source } = await open();

      expect(readRange).toHaveBeenCalled();
      expect(source?.chapters).toEqual([{ id: 0, start: 0, end: 3600, title: 'Dune (m4b-a)' }]);
      expect(readCache().mp4['m4b-a']?.chapters).toBeUndefined();
    });

    it('falls back to one chapter per track', async () => {
      writeCache([m4bEdition('m4b-a')]);

      const { source } = await open();

      expect(source?.chapters).toEqual([{ id: 0, start: 0, end: 3600, title: 'Dune (m4b-a)' }]);
    });
  });

  it('lays multi-file tracks end to end: m4a from mvhd, mp3 from a metadata load through the proxy', async () => {
    bytes.set('t2', mp4(50_000));
    mocks.probeAudioDuration.mockResolvedValue(100);
    writeCache([
      {
        key: MULTI_FILE_AUDIO_KEY,
        type: 'multi',
        label: 'Standard',
        tracks: [media('t1', '01 Start.mp3'), media('t2', '02 End.m4a')],
        totalSize: 2000,
      },
    ]);

    const { source } = await open();

    expect(mocks.probeAudioDuration).toHaveBeenCalledWith(source?.resolveUrl('t1'));
    expect(source?.tracks.map((t) => [t.contentUrl, t.startOffset, t.duration])).toEqual([
      ['t1', 0, 100],
      ['t2', 100, 50],
    ]);
    expect(source?.chapters).toEqual([
      { id: 0, start: 0, end: 100, title: '01 Start' },
      { id: 1, start: 100, end: 150, title: '02 End' },
    ]);
  });

  it('streams through the proxy, which holds the Bearer for www.googleapis.com', async () => {
    writeCache([m4bEdition('m4b-a')]);

    const { source } = await open();

    expect(mocks.getAccessToken).toHaveBeenCalledWith(10 * 60_000);
    expect(mocks.getMediaProxyBase).toHaveBeenCalledWith({
      origin: 'https://www.googleapis.com',
      authorization: 'Bearer tok-1',
    });
    expect(source?.resolveUrl('m4b-a')).toBe(
      proxiedMediaUrl(
        BASE,
        'https://www.googleapis.com/drive/v3/files/m4b-a?alt=media&supportsAllDrives=true',
      ),
    );
  });

  it('re-grants every five minutes only while playing', async () => {
    writeCache([m4bEdition('m4b-a')]);
    const { hooks } = await open();
    expect(mocks.getMediaProxyBase).toHaveBeenCalledTimes(1);

    const idle = mocks.getAccessToken.mock.calls.length;
    await vi.advanceTimersByTimeAsync(2 * REGRANT_MS);
    expect(mocks.getAccessToken).toHaveBeenCalledTimes(idle); // opened, not playing

    hooks?.onPlay?.();
    await vi.advanceTimersByTimeAsync(0);
    expect(mocks.getAccessToken).toHaveBeenCalledTimes(idle + 1); // the check on play
    expect(mocks.getAccessToken).toHaveBeenLastCalledWith(10 * 60_000);
    mocks.getAccessToken.mockResolvedValue('tok-2');
    await vi.advanceTimersByTimeAsync(REGRANT_MS);
    expect(mocks.getMediaProxyBase).toHaveBeenLastCalledWith({
      origin: 'https://www.googleapis.com',
      authorization: 'Bearer tok-2',
    });

    hooks?.onPause?.(0);
    const paused = mocks.getAccessToken.mock.calls.length;
    await vi.advanceTimersByTimeAsync(2 * REGRANT_MS);
    expect(mocks.getAccessToken).toHaveBeenCalledTimes(paused);

    hooks?.onPlay?.();
    hooks?.onEnd?.(0);
    const ended = mocks.getAccessToken.mock.calls.length;
    await vi.advanceTimersByTimeAsync(2 * REGRANT_MS);
    expect(mocks.getAccessToken).toHaveBeenCalledTimes(ended);
  });

  it('keeps one timer when a second session replaces the first', async () => {
    writeCache([m4bEdition('m4b-a')]);
    const first = await open();
    const second = await open();
    first.hooks?.onPlay?.();
    second.hooks?.onPlay?.();
    await vi.advanceTimersByTimeAsync(0);
    first.hooks?.onEnd?.(0); // the replaced session ending must not stop the new one

    const tokenReads = mocks.getAccessToken.mock.calls.length;
    await vi.advanceTimersByTimeAsync(REGRANT_MS);

    expect(mocks.getAccessToken).toHaveBeenCalledTimes(tokenReads + 1);
  });

  it('makes one immediate check for two plays in one session', async () => {
    writeCache([m4bEdition('m4b-a')]);
    const { hooks } = await open();
    const idle = mocks.getAccessToken.mock.calls.length;

    hooks?.onPlay?.();
    hooks?.onPlay?.();
    await vi.advanceTimersByTimeAsync(0);
    expect(mocks.getAccessToken).toHaveBeenCalledTimes(idle + 1);

    await vi.advanceTimersByTimeAsync(REGRANT_MS);
    expect(mocks.getAccessToken).toHaveBeenCalledTimes(idle + 2); // one timer, not two
  });

  it('hands the clock a fresh grant on resume after a pause longer than the token lives', async () => {
    writeCache([m4bEdition('m4b-a')]);
    const { hooks } = await open();
    hooks?.onPlay?.();
    hooks?.onPause?.(0);
    mocks.getAccessToken.mockResolvedValue('tok-after-pause');
    await vi.advanceTimersByTimeAsync(HOUR_MS); // paused: nothing renews the grant
    expect(mocks.getMediaProxyBase).toHaveBeenCalledTimes(1);

    await mocks.clockRegrant?.(); // what the clock awaits before the element plays

    expect(mocks.getMediaProxyBase).toHaveBeenLastCalledWith({
      origin: 'https://www.googleapis.com',
      authorization: 'Bearer tok-after-pause',
    });
  });

  it('gives the clock the same re-grant', async () => {
    writeCache([m4bEdition('m4b-a')]);
    await open();
    mocks.getAccessToken.mockResolvedValue('tok-9');

    await mocks.clockRegrant?.();

    expect(mocks.getMediaProxyBase).toHaveBeenLastCalledWith({
      origin: 'https://www.googleapis.com',
      authorization: 'Bearer tok-9',
    });
  });

  it("starts at the edition's saved position", async () => {
    writeCache([m4bEdition('m4b-a')]);
    mocks.getAudioPosition.mockResolvedValue({
      positionSec: 1234,
      durationSec: 3600,
      updatedAt: 1,
    });

    const { source } = await open();

    expect(source?.startAt).toBe(1234);
  });

  it('starts over when the saved position is within a second of the end', async () => {
    writeCache([m4bEdition('m4b-a')]);
    mocks.getAudioPosition.mockResolvedValue({
      positionSec: 3599.2,
      durationSec: 3600,
      updatedAt: 1,
    });

    const { source } = await open();

    expect(source?.startAt).toBe(0);
  });

  it('saves progress to the Drive state and the stub row, throttled and forced on pause and end', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval', 'Date'] });
    vi.setSystemTime(1_000_000);
    writeCache([m4bEdition('m4b-a')]);
    const { hooks } = await open();
    const saveLibraryBooks = vi.mocked(appService.saveLibraryBooks);
    const row = () => useLibraryStore.getState().library.find((b) => b.hash === HASH);
    expect(row()?.duration).toBe(3600);
    saveLibraryBooks.mockClear();

    hooks?.onTick?.(10.4);
    expect(mocks.saveAudioPosition).toHaveBeenLastCalledWith(appService, HASH, 'm4b-a', {
      positionSec: 10,
      durationSec: 3600,
    });
    expect(saveLibraryBooks).toHaveBeenCalledTimes(1);
    expect(row()).toMatchObject({ progress: [10, 3600], updatedAt: 1_000_000 });

    vi.setSystemTime(1_005_000);
    hooks?.onSeek?.(20);
    expect(row()).toMatchObject({ progress: [20, 3600], updatedAt: 1_005_000 });
    expect(mocks.saveAudioPosition).toHaveBeenCalledTimes(1);
    expect(saveLibraryBooks).toHaveBeenCalledTimes(1);

    hooks?.onPause?.(25);
    expect(mocks.saveAudioPosition).toHaveBeenCalledTimes(2);
    expect(mocks.saveAudioPosition).toHaveBeenLastCalledWith(appService, HASH, 'm4b-a', {
      positionSec: 25,
      durationSec: 3600,
    });
    expect(saveLibraryBooks).toHaveBeenCalledTimes(2);

    vi.setSystemTime(1_006_000);
    hooks?.onEnd?.(3600);
    expect(mocks.saveAudioPosition).toHaveBeenCalledTimes(3);
    expect(row()?.progress).toEqual([3600, 3600]);
  });

  it('logs a failed save without the URL its error names', async () => {
    const failure = () => new Error('failed for url (https://a.example/SENTINEL-ID)');
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    const saveLibraryBooks = vi.mocked(appService.saveLibraryBooks);
    const { write } = mocks.store!;
    writeCache([m4bEdition('m4b-a')]);
    saveLibraryBooks.mockRejectedValueOnce(failure()); // the duration
    mocks.store!.write = async () => {
      throw failure();
    };
    const { hooks } = await open();
    mocks.store!.write = write;
    saveLibraryBooks.mockRejectedValueOnce(failure()); // the progress on the row
    mocks.saveAudioPosition.mockRejectedValueOnce(failure());
    hooks?.onPause?.(25);

    await vi.waitFor(() => expect(warn).toHaveBeenCalledTimes(4));
    for (const call of warn.mock.calls) {
      expect(call).toEqual([expect.any(String), 'Error: failed for url (<url>)']);
    }
  });

  it('claims the session for the stub', async () => {
    writeCache([m4bEdition('m4b-a')]);

    const { session } = await open();

    expect(session?.bookKey.startsWith(`${HASH}-`)).toBe(true);
    expect(mocks.claim).toHaveBeenCalledWith(
      session?.bookKey,
      session?.controller,
      expect.objectContaining({ title: 'Dune', author: 'Frank Herbert' }),
    );
  });

  it('neither claims nor starts a timer when the open is abandoned midway', async () => {
    writeCache([m4bEdition('m4b-a')]);
    const abort = new AbortController();
    const read = readRange.getMockImplementation()!;
    readRange.mockImplementation(async (...args) => {
      abort.abort(); // the user left the player while Drive was being read
      return read(...args);
    });

    const session = await openDriveAudiobookSession({
      appService,
      book: stub,
      signal: abort.signal,
    });

    expect(session).toBeNull();
    expect(mocks.claim).not.toHaveBeenCalled();
    expect(mocks.controllerCtor).not.toHaveBeenCalled();
    const tokenReads = mocks.getAccessToken.mock.calls.length;
    await vi.advanceTimersByTimeAsync(REGRANT_MS);
    expect(mocks.getAccessToken).toHaveBeenCalledTimes(tokenReads);
  });

  it('does not write the scan cache back when the library was removed during the open', async () => {
    writeCache([m4bEdition('m4b-a')]);
    const read = readRange.getMockImplementation()!;
    readRange.mockImplementation(async (...args) => {
      storeFiles.delete(SCAN_CACHE_PATH); // disconnect removed the Drive library
      return read(...args);
    });

    await open();

    expect(storeFiles.has(SCAN_CACHE_PATH)).toBe(false);
  });

  it('reuses a live session of the same edition and replaces one of another edition', async () => {
    writeCache([m4bEdition('m4b-a'), m4bEdition('m4b-b')]);
    mocks.getLastEdition.mockResolvedValue({ kind: 'audio', key: 'm4b-a' });
    const { session } = await open();
    mocks.getSessionByHash.mockReturnValue({
      bookKey: session!.bookKey,
      controller: session!.controller,
    });

    expect(await openDriveAudiobookSession({ appService, book: stub })).toEqual(session);
    expect(mocks.controllerCtor).toHaveBeenCalledTimes(1);

    mocks.getLastEdition.mockResolvedValue({ kind: 'audio', key: 'm4b-b' });
    const { source } = await open();
    expect(mocks.controllerCtor).toHaveBeenCalledTimes(2);
    expect(trackKeys(source)).toEqual(['m4b-b']);
  });

  it('returns null and says so where there is no media proxy', async () => {
    writeCache([m4bEdition('m4b-a')]);
    mocks.getMediaProxyBase.mockResolvedValue(null);
    const dispatch = vi.spyOn(eventDispatcher, 'dispatch');

    const { session } = await open();

    expect(session).toBeNull();
    expect(dispatch).toHaveBeenCalledWith('toast', expect.objectContaining({ type: 'error' }));
    expect(mocks.controllerCtor).not.toHaveBeenCalled();
    expect(mocks.claim).not.toHaveBeenCalled();
  });

  it('refuses a timeline with a track of unknown length', async () => {
    mocks.probeAudioDuration.mockResolvedValue(Number.NaN);
    writeCache([
      {
        key: MULTI_FILE_AUDIO_KEY,
        type: 'multi',
        label: 'Standard',
        tracks: [media('t1', '01.mp3')],
        totalSize: 1000,
      },
    ]);

    const { session } = await open();

    expect(session).toBeNull();
    expect(mocks.controllerCtor).not.toHaveBeenCalled();
  });

  it('returns null with a toast instead of rejecting when Google or Drive fails', async () => {
    writeCache([m4bEdition('m4b-a')]);
    mocks.getAccessToken.mockRejectedValue(new Error('Google Drive is not connected'));
    const dispatch = vi.spyOn(eventDispatcher, 'dispatch');
    vi.spyOn(console, 'warn').mockImplementation(() => {});

    const { session } = await open();

    expect(session).toBeNull();
    expect(dispatch).toHaveBeenCalledWith('toast', expect.objectContaining({ type: 'error' }));
    expect(mocks.claim).not.toHaveBeenCalled();
  });

  it('tells the user to reconnect when the Google sign-in has expired', async () => {
    writeCache([m4bEdition('m4b-a')]);
    mocks.getAccessToken.mockRejectedValue(
      new FileSyncError('Google Drive sign-in expired; reconnect', 'AUTH_FAILED'),
    );
    const dispatch = vi.spyOn(eventDispatcher, 'dispatch');
    vi.spyOn(console, 'warn').mockImplementation(() => {});

    const { session } = await open();

    expect(session).toBeNull();
    expect(dispatch).toHaveBeenCalledWith(
      'toast',
      expect.objectContaining({
        type: 'error',
        message: 'Google sign-in expired. Reconnect Google Drive.',
      }),
    );
  });
});
