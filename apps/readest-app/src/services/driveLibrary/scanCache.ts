/** Persists the last Drive scan and per-file MP4 facts (`drive-library/scan.json`). */
import type { AppService } from '@/types/system';
import type { DriveMediaFile, DriveScanCache, Mp4Facts } from './types';

export const SCAN_CACHE_PATH = 'drive-library/scan.json';
/** The app data dir every Drive library file lives in. */
export const DRIVE_LIBRARY_BASE_DIR = 'Settings';

export interface TextStore {
  read(path: string): Promise<string | null>;
  write(path: string, text: string): Promise<void>;
}

/** The cache, or null when it is missing, unreadable JSON or another version. */
export const loadScanCache = async (store: TextStore): Promise<DriveScanCache | null> => {
  const text = await store.read(SCAN_CACHE_PATH);
  if (!text) return null;
  try {
    const cache = JSON.parse(text) as DriveScanCache | null;
    return cache?.version === 1 ? cache : null;
  } catch {
    return null;
  }
};

/** A TextStore over the app's data dir. */
export const appTextStore = (appService: AppService): TextStore => ({
  read: async (path) =>
    (await appService.exists(path, DRIVE_LIBRARY_BASE_DIR))
      ? ((await appService.readFile(path, DRIVE_LIBRARY_BASE_DIR, 'text')) as string)
      : null,
  write: (path, text) => appService.writeFile(path, DRIVE_LIBRARY_BASE_DIR, text),
});

export const saveScanCache = (store: TextStore, cache: DriveScanCache): Promise<void> =>
  store.write(SCAN_CACHE_PATH, JSON.stringify(cache));

export const mp4StampFor = (file: DriveMediaFile): string =>
  `${file.modifiedTime}|${file.size}|${file.md5Checksum ?? ''}`;

/** The cached facts for this exact file version, else null. */
export const cachedMp4Facts = (cache: DriveScanCache, file: DriveMediaFile): Mp4Facts | null => {
  const entry = cache.mp4[file.fileId];
  if (entry?.stamp !== mp4StampFor(file)) return null;
  const { stamp: _stamp, ...facts } = entry;
  return facts;
};

export const withMp4Facts = (
  cache: DriveScanCache,
  file: DriveMediaFile,
  facts: Mp4Facts,
): DriveScanCache => ({
  ...cache,
  mp4: { ...cache.mp4, [file.fileId]: { ...facts, stamp: mp4StampFor(file) } },
});
