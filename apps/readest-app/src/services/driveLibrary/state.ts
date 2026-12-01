/**
 * Per-book Drive state kept in the app data dir: the last edition used, each
 * audio edition's position, and the version stamp of each downloaded copy.
 *
 * CONTRACT STUB written by the lead: the integration engineer implements it
 * (and may add functions); setLastEdition is what the picker calls before it
 * opens the reader or /player.
 */
import type { AppService } from '@/types/system';
import type { DriveEditionRef } from './editions';

export interface DriveAudioPosition {
  positionSec: number;
  durationSec: number;
  updatedAt: number;
}

export const setLastEdition = async (
  _appService: AppService,
  _stubHash: string,
  _edition: DriveEditionRef,
): Promise<void> => {
  throw new Error('setLastEdition: not implemented');
};

export const getLastEdition = async (
  _appService: AppService,
  _stubHash: string,
): Promise<DriveEditionRef | null> => {
  throw new Error('getLastEdition: not implemented');
};

/** An audio edition's saved position (the player reads it at open). */
export const getAudioPosition = async (
  _appService: AppService,
  _stubHash: string,
  _editionKey: string,
): Promise<DriveAudioPosition | null> => {
  throw new Error('getAudioPosition: not implemented');
};

/** Save an audio edition's position (the player calls it, throttled). */
export const saveAudioPosition = async (
  _appService: AppService,
  _stubHash: string,
  _editionKey: string,
  _position: Omit<DriveAudioPosition, 'updatedAt'>,
): Promise<void> => {
  throw new Error('saveAudioPosition: not implemented');
};
