import { create } from 'zustand';
import type { DriveSyncOutcome } from '@/services/driveLibrary/library';

/** Live status of the Drive library scan, written by syncDriveLibrary, read by the UI. */
interface DriveLibraryState {
  scanning: boolean;
  foldersVisited: number;
  lastOutcome: DriveSyncOutcome | null;
  setScanning: (scanning: boolean) => void;
  setFoldersVisited: (count: number) => void;
  setLastOutcome: (outcome: DriveSyncOutcome | null) => void;
}

export const useDriveLibraryStore = create<DriveLibraryState>((set) => ({
  scanning: false,
  foldersVisited: 0,
  lastOutcome: null,
  setScanning: (scanning) => set({ scanning, ...(scanning ? { foldersVisited: 0 } : {}) }),
  setFoldersVisited: (foldersVisited) => set({ foldersVisited }),
  setLastOutcome: (lastOutcome) => set({ lastOutcome }),
}));
