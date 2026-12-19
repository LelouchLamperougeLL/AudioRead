import { useEffect, useRef } from 'react';

import { useWindowActiveChanged } from '@/app/reader/hooks/useWindowActiveChanged';
import { loggableError } from '@/services/driveLibrary/driveApi';
import { mirrorDriveProgress, syncDriveLibrary } from '@/services/driveLibrary/library';
import { isTauriAppPlatform } from '@/services/environment';
import { getGoogleConnectionState } from '@/services/sync/providers/gdrive/googleConnection';
import type { AppService } from '@/types/system';

/**
 * The Drive library on the library page: scan at every app start, then again when
 * the app comes back to the front (syncDriveLibrary throttles those). Only with a
 * Google token that can read Drive; never fatal to the page.
 */
export const useDriveLibraryAutoScan = (
  appService: AppService | null,
  libraryLoaded: boolean,
): void => {
  const mountedRef = useRef(true);
  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
    };
  }, []);

  // Mirror each Drive book's last-used edition onto its stub, then scan.
  useEffect(() => {
    if (!appService || !libraryLoaded || !isTauriAppPlatform()) return;
    let cancelled = false;
    void (async () => {
      try {
        const state = await getGoogleConnectionState();
        if (cancelled || !state.connected || !state.driveReadonly) return;
        await mirrorDriveProgress(appService).catch((e) =>
          console.warn('[drive-library] progress mirror failed', loggableError(e)),
        );
        if (cancelled) return;
        await syncDriveLibrary(appService, { launch: true });
      } catch (e) {
        console.warn('[drive-library] automatic scan failed', loggableError(e));
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [appService, libraryLoaded]);

  useWindowActiveChanged(async (isActive) => {
    if (!isActive || !appService || !libraryLoaded || !isTauriAppPlatform()) return;
    try {
      const state = await getGoogleConnectionState();
      if (!mountedRef.current || !state.connected || !state.driveReadonly) return;
      await syncDriveLibrary(appService);
    } catch (e) {
      console.warn('[drive-library] automatic scan failed', loggableError(e));
    }
  });
};
