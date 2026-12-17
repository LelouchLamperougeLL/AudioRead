// The reader's Drive narration: which audio editions of a Drive book folder can
// narrate the EPUB copy open in the reader, the stalign sync data each one
// loads on its first narration request, and the proxied stream URL its audio
// plays from. The TTS layer reaches this module through dynamic imports only.
import { proxiedMediaUrl } from '@/services/audiobook/mediaProxy';
import {
  alignmentsForEpub,
  buildTimeline,
  fallbackSyncPaths,
  parseGnp,
  parseStalignManifest,
  readMarkedEpub,
  readMarkedSection,
} from '@/services/stalign';
import type { MarkedSection, StalignManifest } from '@/services/stalign/types';
import {
  driveEditionOfVoiceId,
  drivePairedAudiobook,
  driveSyncHref,
  driveSyncKey,
  getDriveSync,
  isDriveSyncFailed,
  markDriveSyncFailed,
  setDriveSync,
} from '@/services/tts/driveNarration';
import type { Book, PairedAudiobook, PairedAudiobookDriveSource } from '@/types/book';
import type { AppService } from '@/types/system';
import { driveCopyHash } from '@/utils/drive';
import { createDriveApi } from './client';
import { loggableError } from './driveApi';
import { appTextStore, loadScanCache } from './scanCache';
import type { DriveBook, DriveMediaFile } from './types';

export interface DriveNarrationEdition {
  editionKey: string;
  /** The edition label: narrator or edition tag (raw Drive text). */
  narrator: string;
  track: DriveMediaFile;
  /** Both set when the edition is synced. */
  gnp?: DriveMediaFile;
  marked?: DriveMediaFile;
}

export interface DriveNarrationPlan {
  folderId: string;
  epubKey: string;
  /** Display order (the scan's audio order). */
  editions: DriveNarrationEdition[];
}

const baseName = (path: string): string => path.slice(path.lastIndexOf('/') + 1);
const fold = (name: string): string => name.normalize('NFC').toLowerCase();

const findByName = <T>(
  items: T[],
  name: string,
  fileOf: (item: T) => DriveMediaFile,
): T | undefined =>
  items.find((item) => fileOf(item).name === name) ??
  items.find((item) => fold(fileOf(item).name) === fold(name));

/**
 * The single-file audio editions that can narrate one EPUB edition, each with
 * its sync files when it has them. A manifest's alignments decide which are
 * synced; without one, the conventional Sync names do. Multi-file editions are
 * left out.
 */
export const planDriveNarration = (
  book: DriveBook,
  epubKey: string,
  manifest: StalignManifest | null,
): DriveNarrationPlan | null => {
  const epub = book.epubs.find((e) => e.key === epubKey);
  if (!epub) return null;
  const singles = book.audio.filter((e) => e.type === 'single' && e.tracks.length === 1);
  if (!singles.length) return null;
  const gnps = book.syncFiles.filter((f) => f.role === 'gnp');
  const markeds = book.syncFiles.filter((f) => f.role === 'marked-epub');
  const syncFile = (list: typeof gnps, path: string) =>
    findByName(list, baseName(path), (f) => f.file)?.file;

  const synced = new Map<string, { gnp: DriveMediaFile; marked: DriveMediaFile }>();
  if (manifest) {
    for (const alignment of alignmentsForEpub(manifest, epub.file.name)) {
      const edition = findByName(singles, baseName(alignment.audioPath), (e) => e.tracks[0]!);
      const gnp = syncFile(gnps, alignment.syncFile);
      const marked = syncFile(markeds, alignment.markedEpub);
      if (edition && gnp && marked && !synced.has(edition.key)) {
        synced.set(edition.key, { gnp, marked });
      }
    }
  } else {
    for (const edition of singles) {
      const paths = fallbackSyncPaths(epub.file.name, edition.label);
      const gnp = syncFile(gnps, paths.syncFile);
      const marked = syncFile(markeds, paths.markedEpub);
      if (gnp && marked) synced.set(edition.key, { gnp, marked });
    }
  }

  return {
    folderId: book.folderId,
    epubKey,
    editions: singles.map((edition) => ({
      editionKey: edition.key,
      narrator: edition.label,
      track: edition.tracks[0]!,
      ...synced.get(edition.key),
    })),
  };
};

/** The saved narrator, else the first synced edition, else the first. */
export const driveNarrationSource = (
  plan: DriveNarrationPlan,
  preferredEditionKey?: string | null,
): PairedAudiobookDriveSource => {
  const narrators = plan.editions.map((e) => ({
    editionKey: e.editionKey,
    narrator: e.narrator,
    synced: !!(e.gnp && e.marked),
  }));
  const chosen =
    narrators.find((n) => n.editionKey === preferredEditionKey) ??
    narrators.find((n) => n.synced) ??
    narrators[0]!;
  return {
    kind: 'gdrive',
    folderId: plan.folderId,
    epubKey: plan.epubKey,
    editionKey: chosen.editionKey,
    narrators,
  };
};

const plans = new Map<string, DriveNarrationPlan>();
const manifests = new Map<string, Promise<StalignManifest | null>>();
const inflight = new Map<string, Promise<boolean>>();

export const registerDriveNarrationPlan = (plan: DriveNarrationPlan): void => {
  plans.set(plan.folderId, plan);
};

/** Tests only. */
export const resetDriveNarrationState = (): void => {
  plans.clear();
  manifests.clear();
  inflight.clear();
};

// Sync/manifest.json is small; read once per folder for the app session.
const manifestFor = (book: DriveBook): Promise<StalignManifest | null> => {
  const file = book.syncFiles.find((f) => f.role === 'manifest')?.file;
  if (!file) return Promise.resolve(null);
  let pending = manifests.get(book.folderId);
  if (!pending) {
    pending = createDriveApi()
      .downloadText(file.fileId)
      .then(parseStalignManifest)
      .catch((error: unknown) => {
        console.warn(
          '[DriveNarration] manifest unreadable; using Sync file names',
          loggableError(error),
        );
        return null;
      });
    manifests.set(book.folderId, pending);
  }
  return pending;
};

/**
 * The narration pairing for the reader: an explicitly saved one wins; else,
 * for a Drive copy, the Drive audiobook of its folder. No audio is downloaded.
 */
export const pairedAudiobookForReader = async (
  appService: AppService,
  book: Pick<Book, 'hash' | 'driveBook'>,
  saved: PairedAudiobook | undefined,
  preferredVoiceId: string | null | undefined,
): Promise<PairedAudiobook | undefined> => {
  if (saved) return saved;
  if (!book.driveBook) return undefined;
  const cache = await loadScanCache(appTextStore(appService));
  for (const folder of cache?.scan.books ?? []) {
    const epub = folder.epubs.find((e) => driveCopyHash(e.key) === book.hash);
    if (!epub) continue;
    const plan = planDriveNarration(folder, epub.key, await manifestFor(folder));
    if (!plan) return undefined;
    registerDriveNarrationPlan(plan);
    const preferred = preferredVoiceId ? driveEditionOfVoiceId(preferredVoiceId) : null;
    return drivePairedAudiobook(driveNarrationSource(plan, preferred));
  }
  return undefined;
};

const editionOf = (folderId: string, editionKey: string) =>
  plans.get(folderId)?.editions.find((e) => e.editionKey === editionKey);

type Download = (fileId: string) => Promise<Uint8Array>;

/**
 * Downloads and parses one edition's gnp and marked EPUB, once per app session.
 * Concurrent callers share the load; a failure caches nothing and leaves the
 * edition unsynced for the session. Resolves whether sync data is available.
 */
export const loadDriveSync = (
  folderId: string,
  editionKey: string,
  download: Download = (fileId) => createDriveApi().download(fileId),
): Promise<boolean> => {
  if (getDriveSync(folderId, editionKey)) return Promise.resolve(true);
  if (isDriveSyncFailed(folderId, editionKey)) return Promise.resolve(false);
  const key = driveSyncKey(folderId, editionKey);
  const pending = inflight.get(key);
  if (pending) return pending;
  const edition = editionOf(folderId, editionKey);
  const gnp = edition?.gnp;
  const marked = edition?.marked;
  if (!gnp || !marked) return Promise.resolve(false);

  const load = (async () => {
    try {
      const clips = await parseGnp(await download(gnp.fileId));
      const entries = await readMarkedEpub(await download(marked.fileId));
      const names = [...entries.keys()];
      const hrefs = [...new Set(clips.map((clip) => clip.href))];
      const sections = new Map<string, MarkedSection>();
      for (const href of hrefs) {
        const name = driveSyncHref(names, href);
        const xhtml = name ? entries.get(name) : undefined;
        if (xhtml !== undefined) sections.set(href, readMarkedSection(href, xhtml));
      }
      setDriveSync(folderId, editionKey, {
        timeline: buildTimeline(clips, sections),
        sections,
        hrefs,
      });
      return true;
    } catch (error) {
      markDriveSyncFailed(folderId, editionKey);
      console.warn(
        '[DriveNarration] sync data failed to load; this edition is unsynced',
        loggableError(error),
      );
      return false;
    } finally {
      inflight.delete(key);
    }
  })();
  inflight.set(key, load);
  return load;
};

/** The proxied stream URL of an edition's audio, granting the proxy the current token. */
export const driveNarrationUrl = async (
  folderId: string,
  editionKey: string,
  href: string,
): Promise<string | null> => {
  const edition = editionOf(folderId, editionKey);
  if (!edition) return null;
  // A Drive narration plays its edition's one file; the gnp names it by basename.
  if (edition.track.name !== href) {
    console.warn('[DriveNarration] audio name differs from the edition file', href);
  }
  const { grantDriveMediaProxy } = await import('./openDriveAudiobook');
  const base = await grantDriveMediaProxy();
  if (!base) return null;
  return proxiedMediaUrl(base, createDriveApi().mediaUrl(edition.track.fileId));
};

/** Matches openDriveAudiobook's interval: a granted token outlives two checks. */
const REGRANT_INTERVAL_MS = 5 * 60_000;

let regrantTimer: ReturnType<typeof setInterval> | null = null;
let regrantUsers = 0;

/**
 * Keeps the proxy's Bearer fresh while a Drive narration source is attached.
 * One timer per process, separate from the /player session's, so neither stops
 * the other; returns this user's stop.
 */
export const startNarrationRegrantTimer = (): (() => void) => {
  regrantUsers += 1;
  if (!regrantTimer) {
    regrantTimer = setInterval(() => {
      void import('./openDriveAudiobook').then((m) => m.regrantDriveMediaProxy());
    }, REGRANT_INTERVAL_MS);
  }
  let stopped = false;
  return () => {
    if (stopped) return;
    stopped = true;
    regrantUsers -= 1;
    if (regrantUsers <= 0 && regrantTimer) {
      clearInterval(regrantTimer);
      regrantTimer = null;
      regrantUsers = 0;
    }
  };
};
