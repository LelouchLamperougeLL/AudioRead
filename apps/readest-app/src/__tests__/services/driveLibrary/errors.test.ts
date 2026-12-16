import { describe, expect, test } from 'vitest';
import type { TranslationFunc } from '@/hooks/useTranslation';
import { DriveApiError } from '@/services/driveLibrary/driveApi';
import { classifyDriveError, driveScanErrorMessage } from '@/services/driveLibrary/errors';
import { FileSyncError } from '@/services/sync/file/provider';
import { TokenEndpointError } from '@/services/sync/providers/oauth/tokenEndpoint';

const _ = ((key: string) => key) as TranslationFunc;

describe('classifyDriveError', () => {
  test.each([
    [
      new FileSyncError('Google Drive sign-in expired; reconnect', 'AUTH_FAILED'),
      'needs-reconnect',
    ],
    [new DriveApiError(401, 'Drive list failed (401)'), 'needs-reconnect'],
    [new DriveApiError(403, 'Drive list failed (403)', { rateLimited: true }), 'rate-limited'],
    [new DriveApiError(429, 'Drive list failed (429)'), 'rate-limited'],
    [new DriveApiError(403, 'Drive list failed (403)'), 'drive-error'],
    [new DriveApiError(404, 'Drive metadata failed (404)'), 'drive-error'],
    [new TokenEndpointError('token refresh failed', 503, 'backend_error'), 'drive-error'],
    [new TypeError('Failed to fetch'), 'offline'],
    ['error sending request for url', 'offline'],
    [new Error('Connection timed out'), 'offline'],
    [new TypeError("Cannot read properties of undefined (reading 'id')"), 'unknown'],
    [new Error('boom'), 'unknown'],
  ])('%s is %s', (error, kind) => {
    expect(classifyDriveError(error)).toBe(kind);
  });
});

describe('driveScanErrorMessage', () => {
  test.each([
    ['needs-reconnect', 'Google sign-in expired. Reconnect Google Drive.'],
    ['offline', 'Could not reach Google Drive. Check your connection and try again.'],
    ['rate-limited', 'Google Drive is busy. Try again in a few minutes.'],
    ['partial', 'Some Google Drive folders could not be read.'],
    ['drive-error', 'Google Drive scan failed. Try again later.'],
    ['unknown', 'Google Drive scan failed. Try again later.'],
    [
      'OAuth token refresh failed with HTTP 400: {"error":"invalid_grant"}',
      'Google Drive scan failed. Try again later.',
    ],
  ])('%s', (error, message) => {
    expect(driveScanErrorMessage(_, error)).toBe(message);
  });
});
