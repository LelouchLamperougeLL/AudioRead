// Opens a playback session for a Google Drive library audiobook ("The Vault").
//
// The edition is the one the picker chose (per-book Drive state), its tracks
// and chapters come from the scan cache plus a few byte-range reads, and the
// tracks stream through the loopback media proxy: it is a real origin, so the
// element's Range requests work, and the Bearer lives proxy-side, so the URL a
// media element holds survives a token refresh (see bookorbit/mediaProxy for
// the same arrangement). Web and iOS have no proxy and are out of scope.
import { AudiobookController } from '@/services/audiobook/AudiobookController';
import type { AudiobookSource } from '@/services/audiobook/AudiobookController';
import { getMediaProxyBase, proxiedMediaUrl } from '@/services/audiobook/mediaProxy';
import { probeAudioDuration } from '@/services/opds/audioStream';
import type { PlaybackSource } from '@/services/playback/playbackSource';
import { getGoogleAuth } from '@/services/sync/providers/gdrive/googleConnection';
import { ttsSessionManager } from '@/services/tts/TTSSessionManager';
import type { TTSMediaBridgeMeta } from '@/services/tts/ttsMediaBridge';
import { useLibraryStore } from '@/store/libraryStore';
import type { ABSChapter, ABSTrack } from '@/types/audiobookshelf';
import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';
import { parseDriveBookFilePath } from '@/utils/drive';
import { eventDispatcher } from '@/utils/event';
import { stubTranslation as _, uniqueId } from '@/utils/misc';
import { parseChapterTxt } from './chapterTxt';
import { createDriveApi } from './client';
import { loggableError } from './driveApi';
import { DriveAudioClock } from './driveAudioClock';
import { classifyDriveError } from './errors';
import { displayName, stripExtension } from './metadata';
import { parseChplChapters, readMp4Duration } from './mp4';
import {
  appTextStore,
  cachedMp4Facts,
  loadScanCache,
  saveScanCache,
  withMp4Facts,
} from './scanCache';
import { getAudioPosition, getLastEdition, saveAudioPosition } from './state';
import type { DriveAudioPosition } from './state';
import type {
  DriveAudioEdition,
  DriveChapter,
  DriveMediaFile,
  DriveScanCache,
  Mp4Facts,
} from './types';

export interface DriveAudiobookSession {
  bookKey: string;
  controller: AudiobookController;
}

const DRIVE_API_ORIGIN = 'https://www.googleapis.com';
/** How often the proxy's Bearer is compared with the current token. */
const REGRANT_INTERVAL_MS = 5 * 60_000;
/** A granted token stays valid at least this long, so it outlives the next check. */
const MIN_TOKEN_VALIDITY_MS = 10 * 60_000;
/** Matches the BookOrbit opener: keep the row live in the store, write to disk rarely. */
const PERSIST_THROTTLE_MS = 15000;
const MP4_FILE = /\.(m4[ab]|mp4)$/i;

let grantedToken: string | null = null;
let regrantTimer: ReturnType<typeof setInterval> | null = null;
/** The audio edition each live controller plays, so picking another one replaces it. */
const sessionEditions = new WeakMap<PlaybackSource, string>();

const toast = (message: string): void => {
  eventDispatcher.dispatch('toast', { message, type: 'error', timeout: 5000 });
};

const grant = (token: string): Promise<string | null> =>
  getMediaProxyBase({ origin: DRIVE_API_ORIGIN, authorization: `Bearer ${token}` });

/** Hands the proxy the current token when it changed since the last grant. Never rejects. */
const regrant = async (): Promise<void> => {
  try {
    const token = await getGoogleAuth().getAccessToken(MIN_TOKEN_VALIDITY_MS);
    if (token !== grantedToken && (await grant(token))) grantedToken = token;
  } catch {
    // Offline or signed out: the proxy keeps the token it has; the next try may succeed.
  }
};

/**
 * Grants the media proxy the current Drive token and returns its base, for the
 * reader's Drive narration (driveLibrary/narration.ts). Rejects when signed out.
 */
export const grantDriveMediaProxy = async (): Promise<string | null> => {
  const token = await getGoogleAuth().getAccessToken(MIN_TOKEN_VALIDITY_MS);
  const base = await grant(token);
  if (base) grantedToken = token;
  return base;
};

/** The check the regrant timer runs, for a timer of the reader's Drive narration. */
export const regrantDriveMediaProxy = (): Promise<void> => regrant();

/**
 * One timer per process: a new session replaces the last one's. Checks the
 * token once now, then every few minutes. Returns its stop.
 */
const startRegrantTimer = (): (() => void) => {
  if (regrantTimer) clearInterval(regrantTimer);
  void regrant();
  const timer = setInterval(() => void regrant(), REGRANT_INTERVAL_MS);
  regrantTimer = timer;
  return () => {
    clearInterval(timer);
    if (regrantTimer === timer) regrantTimer = null;
  };
};

/** The picker's last audio choice, else the edition listened to most recently, else the first. */
const chooseEdition = async (
  appService: AppService,
  stubHash: string,
  editions: DriveAudioEdition[],
) => {
  const last = await getLastEdition(appService, stubHash);
  const positions = await Promise.all(
    editions.map((edition) => getAudioPosition(appService, stubHash, edition.key)),
  );
  let index = last?.kind === 'audio' ? editions.findIndex((e) => e.key === last.key) : -1;
  if (index < 0) {
    let newest = Number.NEGATIVE_INFINITY;
    positions.forEach((position, i) => {
      if (position && position.updatedAt > newest) {
        newest = position.updatedAt;
        index = i;
      }
    });
  }
  index = Math.max(index, 0);
  return { edition: editions[index]!, saved: positions[index] ?? null };
};

/** A book parked at its end replays from the start, as on the other openers. */
const resolveStartAt = (saved: DriveAudioPosition | null, duration: number): number => {
  const position = saved?.positionSec ?? 0;
  if (position <= 0) return 0;
  return duration > 0 && position >= duration - 1 ? 0 : position;
};

const toPlayerChapter = (chapter: DriveChapter): ABSChapter => ({
  id: chapter.index,
  start: chapter.startMs / 1000,
  end: chapter.endMs / 1000,
  title: chapter.title,
});

const warnNotSaved = (what: string) => (error: unknown) =>
  console.warn(`[Drive] could not save the ${what}:`, loggableError(error));

/** Record the book's length on its row: the shelf reads `book.duration` (see the BookOrbit opener). */
const recordDuration = (appService: AppService, bookHash: string, duration: number): void => {
  const { library, setLibrary } = useLibraryStore.getState();
  const idx = library.findIndex((b) => b.hash === bookHash);
  if (idx === -1 || library[idx]!.duration === duration) return;
  const newLibrary = library.slice();
  newLibrary[idx] = { ...library[idx]!, duration };
  setLibrary(newLibrary);
  Promise.resolve(appService.saveLibraryBooks(newLibrary)).catch(warnNotSaved('library'));
};

/** Writes the edition's position to the Drive state and mirrors it on the stub row. */
const makeProgressSaver = (
  appService: AppService,
  bookHash: string,
  editionKey: string,
  duration: number,
) => {
  let lastPersistAt = 0;
  return (positionSec: number, force: boolean): void => {
    const { library, setLibrary } = useLibraryStore.getState();
    const idx = library.findIndex((b) => b.hash === bookHash);
    if (idx === -1) return;
    const now = Date.now();
    const progress: [number, number] = [Math.round(positionSec), Math.round(duration)];
    const newLibrary = library.slice();
    newLibrary[idx] = { ...library[idx]!, progress, updatedAt: now };
    setLibrary(newLibrary);
    if (force || now - lastPersistAt >= PERSIST_THROTTLE_MS) {
      lastPersistAt = now;
      Promise.resolve(appService.saveLibraryBooks(newLibrary)).catch(warnNotSaved('library'));
      saveAudioPosition(appService, bookHash, editionKey, {
        positionSec: progress[0],
        durationSec: progress[1],
      }).catch(warnNotSaved('position'));
    }
  };
};

const openSession = async (
  appService: AppService,
  book: Book,
  folderId: string,
  signal?: AbortSignal,
): Promise<DriveAudiobookSession | null> => {
  const store = appTextStore(appService);
  const loaded = await loadScanCache(store);
  const driveBook = loaded?.scan.books.find((b) => b.folderId === folderId);
  if (!loaded || !driveBook?.audio.length) return null;
  let cache: DriveScanCache = loaded;

  const { edition, saved } = await chooseEdition(appService, book.hash, driveBook.audio);
  const existing = ttsSessionManager.getSessionByHash(book.hash);
  if (
    existing &&
    existing.controller.kind === 'audiobook' &&
    !existing.controller.terminated &&
    sessionEditions.get(existing.controller) === edition.key
  ) {
    return { bookKey: existing.bookKey, controller: existing.controller as AudiobookController };
  }

  const token = await getGoogleAuth().getAccessToken(MIN_TOKEN_VALIDITY_MS);
  const base = await grant(token);
  if (!base) {
    toast(_('Unable to stream this Google Drive audiobook on this device'));
    return null;
  }
  grantedToken = token;
  const api = createDriveApi();
  const resolveUrl = (fileId: string) => proxiedMediaUrl(base, api.mediaUrl(fileId));
  const reader = (fileId: string) => (offset: number, length: number) =>
    api.readRange(fileId, offset, length);

  // Facts read this time, saved onto the newest cache at the end.
  const learned = new Map<string, [DriveMediaFile, Mp4Facts]>();
  const factsOf = (file: DriveMediaFile): Mp4Facts => cachedMp4Facts(cache, file) ?? {};
  const remember = (file: DriveMediaFile, facts: Mp4Facts): void => {
    const merged = { ...factsOf(file), ...facts };
    cache = withMp4Facts(cache, file, merged);
    learned.set(file.fileId, [file, merged]);
  };
  const durationOf = async (file: DriveMediaFile): Promise<number> => {
    const known = factsOf(file).durationMs;
    if (known) return known / 1000;
    let ms: number | null = null;
    let readFailed = false;
    if (MP4_FILE.test(file.name)) {
      try {
        ms = await readMp4Duration(reader(file.fileId));
      } catch (error) {
        // A failed range read falls back to the proxy probe; nothing is cached for it.
        console.warn('[Drive] could not read the MP4 duration:', loggableError(error));
        readFailed = true;
      }
    }
    const sec = ms ? ms / 1000 : await probeAudioDuration(resolveUrl(file.fileId));
    if (sec > 0 && !readFailed) remember(file, { durationMs: Math.round(sec * 1000) });
    return sec;
  };

  // Natural order, laid end to end (the scanner already sorted the files).
  const tracks: ABSTrack[] = [];
  let totalDuration = 0;
  for (const [index, file] of edition.tracks.entries()) {
    const duration = await durationOf(file);
    if (!(duration > 0)) {
      // A missing length would shift every later track and saved position.
      toast(_('Could not read the length of every track in this audiobook'));
      return null;
    }
    tracks.push({
      index,
      startOffset: totalDuration,
      duration,
      contentUrl: file.fileId,
      mimeType: file.mimeType,
      metadata: { size: file.size },
    });
    totalDuration += duration;
  }
  const totalMs = Math.round(totalDuration * 1000);

  // The paired .txt wins (a deleted one just falls through), then the M4B's
  // own chpl chapters, then one chapter per track.
  let chapters: DriveChapter[] = [];
  if (edition.chapterTxt) {
    const txt = await api.downloadText(edition.chapterTxt.fileId).catch(() => '');
    chapters = parseChapterTxt(txt, totalMs);
  }
  const m4b = edition.type === 'single' ? edition.tracks[0] : undefined;
  if (!chapters.length && m4b) {
    const cached = factsOf(m4b).chapters;
    if (cached) {
      chapters = cached;
    } else {
      try {
        chapters = await parseChplChapters(reader(m4b.fileId), totalMs);
        remember(m4b, { chapters });
      } catch (error) {
        // One chapter per track below; nothing is cached for a failed read.
        console.warn('[Drive] could not read the MP4 chapters:', loggableError(error));
      }
    }
  }

  if (learned.size) {
    // A rescan may have rewritten the cache meanwhile; add to that one. A
    // removed library has none, and must not be recreated.
    let latest = await loadScanCache(store).catch(() => null);
    if (latest) {
      for (const [file, facts] of learned.values()) latest = withMp4Facts(latest, file, facts);
      await saveScanCache(store, latest).catch(warnNotSaved('scan cache'));
    }
  }

  // The user left the player while this was opening: claim nothing.
  if (signal?.aborted) return null;

  const source: AudiobookSource = {
    itemId: edition.key,
    title: book.title,
    author: book.author,
    tracks,
    chapters: chapters.length
      ? chapters.map(toPlayerChapter)
      : tracks.map((track, i) => ({
          id: i,
          start: track.startOffset,
          end: track.startOffset + track.duration,
          title: displayName(stripExtension(edition.tracks[i]!.name)),
        })),
    resolveUrl,
    startAt: resolveStartAt(saved, totalDuration),
  };

  recordDuration(appService, book.hash, totalDuration);
  const saveProgress = makeProgressSaver(appService, book.hash, edition.key, totalDuration);
  // The proxy's access is renewed only while this session plays.
  let stopRegrant: (() => void) | null = null;
  const stopRegranting = (): void => {
    stopRegrant?.();
    stopRegrant = null;
  };

  const controller = new AudiobookController(source, new DriveAudioClock(regrant), {
    onPlay: () => {
      stopRegrant ??= startRegrantTimer();
    },
    onTick: (position) => saveProgress(position, false),
    onSeek: (position) => saveProgress(position, false),
    onPause: (position) => {
      saveProgress(position, true);
      stopRegranting();
    },
    onEnd: (position) => {
      saveProgress(position, true);
      stopRegranting();
    },
  });
  sessionEditions.set(controller, edition.key);

  const bookKey = `${book.hash}-${uniqueId()}`;
  const meta: TTSMediaBridgeMeta = {
    bookKey,
    title: source.title,
    author: source.author,
    coverImageUrl: book.coverImageUrl ?? null,
    metadataMode: 'chapter',
    ownsAudioFocus: false,
    getSectionLabel: () => controller.getCurrentChapter()?.title,
  };
  ttsSessionManager.claim(bookKey, controller, meta);

  return { bookKey, controller };
};

export const openDriveAudiobookSession = async (input: {
  appService: AppService;
  book: Book;
  signal?: AbortSignal;
}): Promise<DriveAudiobookSession | null> => {
  const { appService, book, signal } = input;
  const folderId = parseDriveBookFilePath(book.filePath);
  if (!folderId) return null;
  try {
    return await openSession(appService, book, folderId, signal);
  } catch (error) {
    // Signed out, offline, or Drive refused a read: the player route has no
    // handler for a rejection, so say so here and let it return to the library.
    console.warn('[Drive] could not open the audiobook:', loggableError(error));
    toast(
      classifyDriveError(error) === 'needs-reconnect'
        ? _('Google sign-in expired. Reconnect Google Drive.')
        : _('Could not open this audiobook from Google Drive'),
    );
    return null;
  }
};
