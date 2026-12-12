/**
 * The edition picker's model for one Drive book: its EPUB editions (with the
 * Offline state of downloaded copies) and audio editions (with resume
 * positions), read from the scan cache and the per-book Drive state.
 */
import { useLibraryStore } from '@/store/libraryStore';
import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';
import { getLocalBookFilename } from '@/utils/book';
import { driveCopyHash, parseDriveBookFilePath } from '@/utils/drive';
import { displayName } from './metadata';
import { appTextStore, loadScanCache } from './scanCache';
import { type DriveCopyStamp, getDriveBookState } from './state';
import type { DriveMediaFile } from './types';

export type DriveEditionKind = 'epub' | 'audio';

export interface DriveEditionRef {
  kind: DriveEditionKind;
  /** DriveEpubEdition.key or DriveAudioEdition.key. */
  key: string;
}

export interface DriveEpubOption {
  key: string;
  /** Display-ready label (displayName applied). */
  label: string;
  size: number;
  /** A downloaded copy exists and matches the Drive file's version. */
  offline: boolean;
}

export interface DriveAudioOption {
  key: string;
  /** Display-ready narrator or edition label. */
  label: string;
  trackCount: number;
  size: number;
  /** Saved position in seconds, when listening has started. */
  positionSec?: number;
  durationSec?: number;
}

export interface DrivePickerModel {
  title: string;
  author?: string;
  lastEdition?: DriveEditionRef;
  epubs: DriveEpubOption[];
  audio: DriveAudioOption[];
  /** False when the scan cache has no entry for this book (a rescan is needed). */
  available: boolean;
}

/** The downloaded copy of this exact Drive version, when its record and file are on this device. */
export const findCurrentCopy = async (
  appService: AppService,
  epubKey: string,
  stamp: DriveCopyStamp | null | undefined,
  file: DriveMediaFile,
): Promise<Book | null> => {
  const copy = useLibraryStore.getState().library.find((b) => b.hash === driveCopyHash(epubKey));
  if (!copy || copy.deletedAt || !copy.downloadedAt || !stamp) return null;
  if (stamp.modifiedTime !== file.modifiedTime || stamp.md5Checksum !== file.md5Checksum) {
    return null;
  }
  return (await appService.exists(getLocalBookFilename(copy), 'Books')) ? copy : null;
};

export const loadDrivePickerModel = async (
  appService: AppService,
  stub: Book,
): Promise<DrivePickerModel> => {
  const [cache, state] = await Promise.all([
    loadScanCache(appTextStore(appService)),
    getDriveBookState(appService, stub.hash),
  ]);
  const folderId = parseDriveBookFilePath(stub.filePath);
  const driveBook = cache?.scan.books.find((b) => b.folderId === folderId);
  const base = {
    title: stub.title,
    author: stub.author || undefined,
    lastEdition: state.lastEdition,
  };
  if (!driveBook) return { ...base, epubs: [], audio: [], available: false };

  const epubs = await Promise.all(
    driveBook.epubs.map(async (edition) => ({
      key: edition.key,
      label: displayName(edition.label),
      size: edition.file.size,
      offline: !!(await findCurrentCopy(
        appService,
        edition.key,
        state.copies?.[edition.key],
        edition.file,
      )),
    })),
  );
  const audio = driveBook.audio.map((edition) => {
    const position = state.audio?.[edition.key];
    return {
      key: edition.key,
      label: displayName(edition.label),
      trackCount: edition.tracks.length,
      size: edition.totalSize,
      ...(position ? { positionSec: position.positionSec, durationSec: position.durationSec } : {}),
    };
  });
  return { ...base, epubs, audio, available: true };
};
