// Connects the persisted global settings (settingsStore) to the soundFx engine store, and back: the engine and the
// Sound panel read the soundFx store, and every change the panel makes is saved through the settings store.
import { useCallback, useSyncExternalStore } from 'react';
import env from '@/services/environment';
import { useSettingsStore } from '@/store/settingsStore';
import { normalizeSoundSettings, type SoundSettings } from './settings';
import { getSoundSettings, setSoundSettings, subscribeSoundSettings } from './store';

let uninstall: (() => void) | null = null;

/**
 * Keeps the soundFx store equal to `settings.soundSettings` (normalized): once now, then on every settings change.
 * Idempotent. Returns a function that removes the subscription.
 */
export function installSoundSettingsBridge(): () => void {
  if (uninstall) return uninstall;
  const push = () => {
    setSoundSettings(normalizeSoundSettings(useSettingsStore.getState().settings.soundSettings));
  };
  push();
  const unsubscribe = useSettingsStore.subscribe((state, prev) => {
    if (state.settings !== prev.settings) push();
  });
  const remove = () => {
    unsubscribe();
    if (uninstall === remove) uninstall = null;
  };
  uninstall = remove;
  return remove;
}

/** Writes the sound settings into the settings store and saves them, like the other global toggles do. */
export async function saveSoundSettings(next: SoundSettings): Promise<void> {
  installSoundSettingsBridge();
  const { settings, setSettings, saveSettings } = useSettingsStore.getState();
  const updated = { ...settings, soundSettings: next };
  setSettings(updated);
  await saveSettings(env, updated);
}

/** The live sound settings, and a setter that saves `update(current)`. */
export function useSoundSettings(): [
  SoundSettings,
  (update: (s: SoundSettings) => SoundSettings) => void,
] {
  // Before the first read, so a panel opened before anything else installed the bridge starts from the saved values.
  installSoundSettingsBridge();
  const settings = useSyncExternalStore(subscribeSoundSettings, getSoundSettings, getSoundSettings);
  const update = useCallback((fn: (s: SoundSettings) => SoundSettings) => {
    saveSoundSettings(fn(getSoundSettings())).catch((err) => {
      console.error('[soundFx] saving the sound settings failed', err);
    });
  }, []);
  return [settings, update];
}
