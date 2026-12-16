/** Sorts Drive and Google failures into a few kinds, each with one short line. */
import type { TranslationFunc } from '@/hooks/useTranslation';
import { FileSyncError } from '@/services/sync/file/provider';
import { TokenEndpointError } from '@/services/sync/providers/oauth/tokenEndpoint';
import { DriveApiError } from './driveApi';

export type DriveErrorKind =
  | 'needs-reconnect'
  | 'offline'
  | 'rate-limited'
  | 'drive-error'
  | 'unknown';
/** What `library.lastScanError` holds: an error kind, or 'partial' when some folders failed. */
export type DriveScanError = DriveErrorKind | 'partial';

// fetch rejects with a TypeError, a string or a plain Error depending on the transport.
const OFFLINE =
  /failed to fetch|load failed|network|connection|timed? ?out|dns|error sending request|offline/i;

export const classifyDriveError = (error: unknown): DriveErrorKind => {
  if (error instanceof FileSyncError && error.code === 'AUTH_FAILED') return 'needs-reconnect';
  if (error instanceof DriveApiError) {
    if (error.status === 401) return 'needs-reconnect';
    if (error.rateLimited || error.status === 429) return 'rate-limited';
    return 'drive-error';
  }
  if (error instanceof TokenEndpointError) return 'drive-error';
  const message = error instanceof Error ? error.message : typeof error === 'string' ? error : '';
  return OFFLINE.test(message) ? 'offline' : 'unknown';
};

export const driveScanErrorMessage = (_: TranslationFunc, error: string | undefined): string => {
  switch (error) {
    case 'needs-reconnect':
      return _('Google sign-in expired. Reconnect Google Drive.');
    case 'offline':
      return _('Could not reach Google Drive. Check your connection and try again.');
    case 'rate-limited':
      return _('Google Drive is busy. Try again in a few minutes.');
    case 'partial':
      return _('Some Google Drive folders could not be read.');
    default:
      return _('Google Drive scan failed. Try again later.');
  }
};
