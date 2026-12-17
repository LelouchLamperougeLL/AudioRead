/** Keeps the library store's hidden-Drive-shelf flag equal to the device setting. */
import { useLibraryStore } from '@/store/libraryStore';
import { useSettingsStore } from '@/store/settingsStore';

let unsubscribe: (() => void) | null = null;

export const installDriveShelfSync = (): (() => void) => {
  const apply = () => {
    const hidden = !!useSettingsStore.getState().settings?.googleDrive?.libraryHidden;
    const library = useLibraryStore.getState();
    if (library.driveShelfHidden !== hidden) library.setDriveShelfHidden(hidden);
  };
  apply();
  unsubscribe ??= useSettingsStore.subscribe(apply);
  return () => {
    unsubscribe?.();
    unsubscribe = null;
  };
};
