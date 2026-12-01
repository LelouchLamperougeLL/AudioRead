import { create } from 'zustand';
import type { Book } from '@/types/book';

/**
 * The Drive edition picker's open book. Kept in a store so any entry point
 * (a shelf tap, a widget or Android Auto link) can open the picker the library
 * page mounts.
 */
interface DrivePickerState {
  book: Book | null;
  open: (book: Book) => void;
  close: () => void;
}

export const useDrivePickerStore = create<DrivePickerState>((set) => ({
  book: null,
  open: (book) => set({ book }),
  close: () => set({ book: null }),
}));
