import { BlobAudioClock, HtmlAudioClock } from '@/services/audiobook/AudiobookClock';
import {
  AudiobookController,
  type AudiobookSource,
} from '@/services/audiobook/AudiobookController';
import { getMediaProxyBase, proxiedMediaUrl } from '@/services/audiobook/mediaProxy';
import { ttsSessionManager } from '@/services/tts/TTSSessionManager';
import type { TTSMediaBridgeMeta } from '@/services/tts/ttsMediaBridge';
import { useLibraryStore } from '@/store/libraryStore';
import { useDriveVaultStore } from '@/store/driveVaultStore';
import { useSettingsStore } from '@/store/settingsStore';
import type { ABSChapter, ABSTrack } from '@/types/audiobookshelf';
import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';
import { uniqueId } from '@/utils/misc';
import { id3TagSize, parseMp3Duration } from '@/utils/mp3Duration';
import type { DriveApiClient } from './driveApi';
import { createDriveVaultApiClient, driveVaultAuth } from './driveVaultAuth';
import { fileExtension } from './metadataParser';
import { parseChapterTxt, parseMp4Metadata } from './mp4Parser';
import {
  DRIVE_VAULT_ORIGIN,
  parseDriveAudioFilePath,
  type DriveVaultBook,
  type DriveVaultMediaFile,
} from './types';

export interface DriveVaultAudioSession {
  bookKey: string;
  controller: AudiobookController;
}

const PERSIST_THROTTLE_MS = 15_000;
const BEARER_REFRESH_INTERVAL_MS = 20 * 60 * 1000;
const MP3_PROBE_BYTES = 16 * 1024;
const ELEMENT_PROBE_TIMEOUT_MS = 10_000;

const MIME_BY_EXT: Record<string, string> = {
  m4b: 'audio/mp4',
  m4a: 'audio/mp4',
  mp3: 'audio/mpeg',
  opus: 'audio/opus',
  ogg: 'audio/ogg',
  flac: 'audio/flac',
  aac: 'audio/aac',
};

const mimeForFile = (file: Pick<DriveVaultMediaFile, 'fileName' | 'mimeType'>): string =>
  file.mimeType || MIME_BY_EXT[fileExtension(file.fileName)] || 'audio/mpeg';

const probeDurationViaAudioElement = (url: string): Promise<number> =>
  new Promise<number>((resolve) => {
    if (typeof Audio === 'undefined') {
      resolve(0);
      return;
    }
    const audio = new Audio();
    audio.preload = 'metadata';
    let settled = false;
    const finish = (sec: number) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      audio.src = '';
      audio.load();
      resolve(Number.isFinite(sec) && sec > 0 ? sec : 0);
    };
    const timer = setTimeout(() => finish(0), ELEMENT_PROBE_TIMEOUT_MS);
    audio.onloadedmetadata = () => finish(audio.duration);
    audio.onerror = () => finish(0);
    audio.src = url;
  });

const probeMp3DurationFromDrive = async (
  api: DriveApiClient,
  file: DriveVaultMediaFile,
): Promise<number> => {
  try {
    const reader = api.createRangeReader(file.fileId);
    const head = await reader(0, MP3_PROBE_BYTES);
    const totalBytes = file.sizeBytes || head.length;
    const direct = parseMp3Duration(head, totalBytes);
    if (Number.isFinite(direct) && direct > 0) return direct;

    const tagSize = id3TagSize(head);
    if (tagSize > head.length && tagSize < totalBytes) {
      const afterTag = await reader(tagSize, MP3_PROBE_BYTES);
      const afterDur = parseMp3Duration(afterTag, totalBytes - tagSize);
      if (Number.isFinite(afterDur) && afterDur > 0) return afterDur;
    }
  } catch {
    // Fall through to metadata probe
  }
  return 0;
};

let bearerTimer: ReturnType<typeof setInterval> | null = null;

const registerDriveProxyGrant = async (): Promise<string | null> => {
  const token = await driveVaultAuth.getAccessToken();
  return getMediaProxyBase({
    origin: DRIVE_VAULT_ORIGIN,
    authorization: `Bearer ${token}`,
  });
};

const startProxyBearerRefresh = (): void => {
  if (bearerTimer) return;
  bearerTimer = setInterval(async () => {
    try {
      const next = await driveVaultAuth.forceRefreshToken();
      if (next) {
        await getMediaProxyBase({
          origin: DRIVE_VAULT_ORIGIN,
          authorization: `Bearer ${next}`,
        });
      }
    } catch {
      // Transient failures keep current token until next tick.
    }
  }, BEARER_REFRESH_INTERVAL_MS);
};

const stopProxyBearerRefreshIfIdle = (): void => {
  if (!ttsSessionManager.getActiveSession() && bearerTimer) {
    clearInterval(bearerTimer);
    bearerTimer = null;
  }
};

const readLocalStartPosition = (
  book: Book,
  vaultBook: DriveVaultBook,
  durationSec: number,
): number => {
  const pos = vaultBook.lastAudioPositionSec ?? book.progress?.[0] ?? 0;
  if (pos <= 0) return 0;
  return durationSec > 0 && pos >= durationSec - 1 ? 0 : pos;
};

const persistDriveBookProgress = (
  appService: AppService,
  bookHash: string,
  vaultBookId: string,
  durationSec: number,
) => {
  let lastDiskSave = 0;
  return (positionSec: number, force: boolean): void => {
    const roundedPos = Math.round(positionSec);
    const roundedDur = Math.round(durationSec);
    const now = Date.now();

    const { library, setLibrary } = useLibraryStore.getState();
    const idx = library.findIndex((b) => b.hash === bookHash);
    if (idx !== -1) {
      const updated = library.slice();
      updated[idx] = {
        ...updated[idx]!,
        duration: roundedDur > 0 ? roundedDur : updated[idx]!.duration,
        progress: [roundedPos, roundedDur],
        updatedAt: now,
      };
      setLibrary(updated);
      if (force || now - lastDiskSave >= PERSIST_THROTTLE_MS) {
        lastDiskSave = now;
        Promise.resolve(appService.saveLibraryBooks(updated)).catch(console.warn);
      }
    }

    if (force || now - lastDiskSave >= PERSIST_THROTTLE_MS) {
      void useDriveVaultStore.getState().updateBook(vaultBookId, {
        audioDurationSec: roundedDur > 0 ? roundedDur : undefined,
        lastAudioPositionSec: positionSec,
        lastOpenedAt: now,
      });
    }
  };
};

const resolveSingleM4bSessionData = async (
  api: DriveApiClient,
  vaultBook: DriveVaultBook,
  proxyBase: string | null,
): Promise<{ tracks: ABSTrack[]; chapters: ABSChapter[]; durationSec: number }> => {
  const m4bs = vaultBook.mediaFiles.filter((m) => m.role === 'm4b');
  const selectedM4b = m4bs.find((m) => m.fileId === vaultBook.selectedAudioKey) ?? m4bs[0];
  if (!selectedM4b) {
    throw new Error('No M4B file found in Drive folder');
  }

  let durationSec = vaultBook.audioDurationSec ?? 0;
  let mp4Chapters: ABSChapter[] = [];

  try {
    const mp4Meta = await parseMp4Metadata(api.createRangeReader(selectedM4b.fileId), durationSec);
    if (mp4Meta.durationSec > 0) durationSec = mp4Meta.durationSec;
    mp4Chapters = mp4Meta.chapters.map((c) => ({
      id: c.index,
      start: c.startSec,
      end: c.endSec,
      title: c.title,
    }));
  } catch (err) {
    console.warn('[DriveVault] Byte-range MP4 metadata parse failed:', err);
  }

  if (durationSec <= 0 && proxyBase) {
    durationSec = await probeDurationViaAudioElement(
      proxiedMediaUrl(proxyBase, api.mediaStreamUrl(selectedM4b.fileId)),
    );
  }

  let chapters = mp4Chapters;
  if (selectedM4b.pairedChapterTxtFileId) {
    try {
      const txt = await api.downloadText(selectedM4b.pairedChapterTxtFileId);
      const txtChapters = parseChapterTxt(txt, durationSec);
      if (txtChapters.length > 0) {
        chapters = txtChapters.map((c) => ({
          id: c.index,
          start: c.startSec,
          end: c.endSec,
          title: c.title,
        }));
      }
    } catch (err) {
      console.warn('[DriveVault] Companion chapter txt load failed:', err);
    }
  }

  if (chapters.length === 0) {
    chapters = [{ id: 0, start: 0, end: durationSec, title: vaultBook.title }];
  }

  const tracks: ABSTrack[] = [
    {
      index: 0,
      startOffset: 0,
      duration: durationSec,
      contentUrl: api.mediaStreamUrl(selectedM4b.fileId),
      mimeType: mimeForFile(selectedM4b),
      title: selectedM4b.editionLabel || vaultBook.title,
      metadata: { filename: selectedM4b.fileName, size: selectedM4b.sizeBytes },
    },
  ];

  return { tracks, chapters, durationSec };
};

const resolveMultiFileSessionData = async (
  api: DriveApiClient,
  vaultBook: DriveVaultBook,
  proxyBase: string | null,
): Promise<{ tracks: ABSTrack[]; chapters: ABSChapter[]; durationSec: number }> => {
  const rawTracks = vaultBook.mediaFiles
    .filter((m) => m.role === 'audio_track')
    .sort((a, b) => a.sortOrder - b.sortOrder);

  if (rawTracks.length === 0) {
    throw new Error('No audio tracks found in Drive folder');
  }

  const durations = await Promise.all(
    rawTracks.map(async (track) => {
      const ext = fileExtension(track.fileName);
      if (ext === 'm4a' || ext === 'm4b') {
        const meta = await parseMp4Metadata(api.createRangeReader(track.fileId)).catch(() => null);
        if (meta && meta.durationSec > 0) return meta.durationSec;
      } else if (ext === 'mp3') {
        const dur = await probeMp3DurationFromDrive(api, track);
        if (dur > 0) return dur;
      }
      if (proxyBase) {
        return probeDurationViaAudioElement(
          proxiedMediaUrl(proxyBase, api.mediaStreamUrl(track.fileId)),
        );
      }
      return 0;
    }),
  );

  let startOffset = 0;
  const tracks: ABSTrack[] = [];
  const trackChapters: ABSChapter[] = [];

  rawTracks.forEach((track, idx) => {
    const dur = durations[idx] ?? 0;
    tracks.push({
      index: idx,
      startOffset,
      duration: dur,
      contentUrl: api.mediaStreamUrl(track.fileId),
      mimeType: mimeForFile(track),
      title: track.editionLabel || track.fileName,
      metadata: { filename: track.fileName, size: track.sizeBytes },
    });
    trackChapters.push({
      id: idx,
      start: startOffset,
      end: startOffset + dur,
      title: track.editionLabel || `Track ${idx + 1}`,
    });
    startOffset += dur;
  });

  const totalDuration = startOffset;
  let chapters = trackChapters;
  const firstTxt = vaultBook.mediaFiles.find((m) => m.role === 'chapter_txt');
  if (firstTxt) {
    try {
      const parsed = parseChapterTxt(await api.downloadText(firstTxt.fileId), totalDuration);
      if (parsed.length > 0) {
        chapters = parsed.map((c) => ({
          id: c.index,
          start: c.startSec,
          end: c.endSec,
          title: c.title,
        }));
      }
    } catch {
      // Keep track-based chapters
    }
  }

  return { tracks, chapters, durationSec: totalDuration };
};

export const openDriveVaultAudiobookSession = async (input: {
  appService: AppService;
  book: Book;
}): Promise<DriveVaultAudioSession | null> => {
  const { appService, book } = input;
  const vaultBookId = parseDriveAudioFilePath(book.filePath);
  if (!vaultBookId) return null;

  const existing = ttsSessionManager.getSessionByHash(book.hash);
  if (existing && existing.controller.kind === 'audiobook' && !existing.controller.terminated) {
    return { bookKey: existing.bookKey, controller: existing.controller as AudiobookController };
  }

  const vaultStore = useDriveVaultStore.getState();
  if (!vaultStore.loaded) {
    await vaultStore.loadCatalog();
  }
  const vaultBook = useDriveVaultStore.getState().getBook(vaultBookId);
  if (!vaultBook || vaultBook.audioType === 'none') {
    return null;
  }

  const settings = useSettingsStore.getState().settings;
  const restored = await driveVaultAuth.restore(
    settings.driveVault?.customClientId,
    settings.driveVault?.customClientSecret,
  );
  if (!restored) {
    throw new Error('Drive Vault is not signed in. Connect Drive Vault in Library or Settings.');
  }

  const api = createDriveVaultApiClient();
  const proxyBase = await registerDriveProxyGrant();
  if (proxyBase) startProxyBearerRefresh();

  const { tracks, chapters, durationSec } =
    vaultBook.audioType === 'single_m4b'
      ? await resolveSingleM4bSessionData(api, vaultBook, proxyBase)
      : await resolveMultiFileSessionData(api, vaultBook, proxyBase);

  const mimeByUrl = new Map(tracks.map((t) => [t.contentUrl, t.mimeType]));
  const saveProgress = persistDriveBookProgress(
    appService,
    book.hash,
    vaultBook.bookId,
    durationSec,
  );

  const source: AudiobookSource = {
    itemId: vaultBook.bookId,
    title: vaultBook.title || book.title,
    author: vaultBook.author || book.author || 'Unknown Author',
    tracks,
    chapters,
    resolveUrl: (upstreamUrl: string) =>
      proxyBase ? proxiedMediaUrl(proxyBase, upstreamUrl) : upstreamUrl,
    startAt: readLocalStartPosition(book, vaultBook, durationSec),
  };

  const clock = proxyBase
    ? new HtmlAudioClock()
    : new BlobAudioClock(async (upstreamUrl) => {
        const token = await driveVaultAuth.getAccessToken();
        const res = await fetch(upstreamUrl, { headers: { Authorization: `Bearer ${token}` } });
        if (!res.ok) throw new Error(`Drive audio fetch failed (${res.status})`);
        return new Blob([await res.arrayBuffer()], {
          type: mimeByUrl.get(upstreamUrl) ?? 'audio/mpeg',
        });
      });

  const controller = new AudiobookController(source, clock, {
    onTick: (pos) => saveProgress(pos, false),
    onSeek: (pos) => saveProgress(pos, false),
    onPause: (pos) => saveProgress(pos, true),
    onEnd: (pos) => {
      saveProgress(pos, true);
      stopProxyBearerRefreshIfIdle();
    },
  });

  if (vaultBook.playbackSpeed && vaultBook.playbackSpeed > 0 && vaultBook.playbackSpeed !== 1) {
    void controller.setRate(vaultBook.playbackSpeed);
  }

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
