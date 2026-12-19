import { create } from 'zustand';
import type { DriveSyncOutcome } from '@/services/driveLibrary/library';

/** Equal for the same failure recorded again, which every automatic scan does. */
export const outcomeKey = (outcome: DriveSyncOutcome | null): string | null => {
  if (!outcome) return null;
  return 'kind' in outcome ? `${outcome.status}:${outcome.kind}` : outcome.status;
};

/** Live status of the Drive library scan, written by syncDriveLibrary, read by the UI. */
interface DriveLibraryState {
  scanning: boolean;
  foldersVisited: number;
  lastOutcome: DriveSyncOutcome | null;
  /** The key of the failure the user dismissed in the library banner. */
  dismissedOutcomeKey: string | null;
  setScanning: (scanning: boolean) => void;
  setFoldersVisited: (count: number) => void;
  setLastOutcome: (outcome: DriveSyncOutcome | null) => void;
  setDismissedOutcomeKey: (key: string | null) => void;
}

export const useDriveLibraryStore = create<DriveLibraryState>((set) => ({
  scanning: false,
  foldersVisited: 0,
  lastOutcome: null,
  dismissedOutcomeKey: null,
  setScanning: (scanning) => set({ scanning, ...(scanning ? { foldersVisited: 0 } : {}) }),
  setFoldersVisited: (foldersVisited) => set({ foldersVisited }),
  setLastOutcome: (lastOutcome) =>
    set((s) => ({
      lastOutcome,
      // A dismissal lasts only as long as the same failure.
      ...(outcomeKey(lastOutcome) === s.dismissedOutcomeKey ? {} : { dismissedOutcomeKey: null }),
    })),
  setDismissedOutcomeKey: (dismissedOutcomeKey) => set({ dismissedOutcomeKey }),
}));
