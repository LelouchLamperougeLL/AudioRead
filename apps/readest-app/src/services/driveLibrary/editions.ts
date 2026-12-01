/**
 * The edition picker's model for one Drive book: its EPUB editions (with the
 * Offline state of downloaded copies) and audio editions (with resume
 * positions), read from the scan cache and the per-book Drive state.
 *
 * CONTRACT STUB written by the lead: the integration engineer implements it.
 */
import type { Book } from '@/types/book';
import type { AppService } from '@/types/system';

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

export const loadDrivePickerModel = async (
  _appService: AppService,
  _stub: Book,
): Promise<DrivePickerModel> => {
  throw new Error('loadDrivePickerModel: not implemented');
};
