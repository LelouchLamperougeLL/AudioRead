/**
 * Per-book Drive state kept in the app data dir (`drive-library/state.json`):
 * the last edition used, each audio edition's position, and the version stamp
 * of each downloaded copy. setLastEdition is what the picker calls before it
 * opens the reader or /player.
 */
import type { AppService } from '@/types/system';
import type { DriveEditionRef } from './editions';
import { readJsonFile, writeJsonFile } from './jsonFile';
import { appTextStore } from './scanCache';

export const DRIVE_STATE_PATH = 'drive-library/state.json';

export interface DriveAudioPosition {
  positionSec: number;
  durationSec: number;
  updatedAt: number;
}

/** The Drive version a downloaded copy was made from. */
export interface DriveCopyStamp {
  modifiedTime?: string;
  md5Checksum?: string;
}

export interface DriveBookState {
  lastEdition?: DriveEditionRef;
  /** Keyed by DriveAudioEdition.key. */
  audio?: Record<string, DriveAudioPosition>;
  /** Keyed by DriveEpubEdition.key. */
  copies?: Record<string, DriveCopyStamp>;
}

interface DriveStateFile {
  version: 1;
  books: Record<string, DriveBookState>;
}

const isStateFile = (v: unknown): v is DriveStateFile => {
  const file = v as DriveStateFile | null;
  return file?.version === 1 && typeof file.books === 'object' && file.books !== null;
};

const loadFile = async (appService: AppService): Promise<DriveStateFile> =>
  (await readJsonFile(appTextStore(appService), DRIVE_STATE_PATH, isStateFile)) ?? {
    version: 1,
    books: {},
  };

// Every access runs one at a time, so the player's position saves and the
// picker's edition choice never drop each other. Reads queue too: loadFile can
// write a recovery copy, which must not land after a newer save.
let pending: Promise<unknown> = Promise.resolve();

const enqueue = <T>(task: () => Promise<T>): Promise<T> => {
  const run = pending.then(task);
  pending = run.catch(() => {});
  return run;
};

const updateBookState = (
  appService: AppService,
  stubHash: string,
  change: (state: DriveBookState) => DriveBookState,
): Promise<void> =>
  enqueue(async () => {
    const file = await loadFile(appService);
    file.books[stubHash] = change(file.books[stubHash] ?? {});
    await writeJsonFile(appTextStore(appService), DRIVE_STATE_PATH, file);
  });

/** Every Drive book's state, keyed by stub hash. */
export const loadDriveBookStates = (
  appService: AppService,
): Promise<Record<string, DriveBookState>> =>
  enqueue(async () => (await loadFile(appService)).books);

export const getDriveBookState = async (
  appService: AppService,
  stubHash: string,
): Promise<DriveBookState> => (await loadDriveBookStates(appService))[stubHash] ?? {};

export const setLastEdition = (
  appService: AppService,
  stubHash: string,
  edition: DriveEditionRef,
): Promise<void> => updateBookState(appService, stubHash, (s) => ({ ...s, lastEdition: edition }));

export const getLastEdition = async (
  appService: AppService,
  stubHash: string,
): Promise<DriveEditionRef | null> =>
  (await getDriveBookState(appService, stubHash)).lastEdition ?? null;

/** An audio edition's saved position (the player reads it at open). */
export const getAudioPosition = async (
  appService: AppService,
  stubHash: string,
  editionKey: string,
): Promise<DriveAudioPosition | null> =>
  (await getDriveBookState(appService, stubHash)).audio?.[editionKey] ?? null;

/** Save an audio edition's position (the player calls it, throttled). */
export const saveAudioPosition = (
  appService: AppService,
  stubHash: string,
  editionKey: string,
  position: Omit<DriveAudioPosition, 'updatedAt'>,
): Promise<void> =>
  updateBookState(appService, stubHash, (s) => ({
    ...s,
    audio: { ...s.audio, [editionKey]: { ...position, updatedAt: Date.now() } },
  }));

export const getCopyStamp = async (
  appService: AppService,
  stubHash: string,
  epubKey: string,
): Promise<DriveCopyStamp | null> =>
  (await getDriveBookState(appService, stubHash)).copies?.[epubKey] ?? null;

export const setCopyStamp = (
  appService: AppService,
  stubHash: string,
  epubKey: string,
  stamp: DriveCopyStamp,
): Promise<void> =>
  updateBookState(appService, stubHash, (s) => ({
    ...s,
    copies: { ...s.copies, [epubKey]: stamp },
  }));

/** Forget a book's copy stamps once its downloads are gone. */
export const clearCopyStamps = (appService: AppService, stubHash: string): Promise<void> =>
  updateBookState(appService, stubHash, (s) => ({ ...s, copies: undefined }));
