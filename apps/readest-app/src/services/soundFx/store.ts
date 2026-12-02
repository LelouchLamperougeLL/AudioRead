import { DEFAULT_SOUND_SETTINGS, normalizeSoundSettings, type SoundSettings } from './settings';

type Listener = (s: SoundSettings) => void;

let current: SoundSettings = normalizeSoundSettings(DEFAULT_SOUND_SETTINGS);
const listeners = new Set<Listener>();

function sameSettings(a: SoundSettings, b: SoundSettings): boolean {
  return (
    a.eqPreset === b.eqPreset &&
    a.leveler === b.leveler &&
    a.boostDb === b.boostDb &&
    a.mono === b.mono &&
    a.skipSilence === b.skipSilence &&
    a.autoRewind === b.autoRewind &&
    a.autoRewindLongPauseMin === b.autoRewindLongPauseMin &&
    a.customGainsDb.length === b.customGainsDb.length &&
    a.customGainsDb.every((g, i) => g === b.customGainsDb[i])
  );
}

export function getSoundSettings(): SoundSettings {
  return current;
}

/** Normalizes, then notifies subscribers only if the result differs from the current settings. */
export function setSoundSettings(next: SoundSettings): void {
  const normalized = normalizeSoundSettings(next);
  if (sameSettings(normalized, current)) return;
  current = normalized;
  for (const cb of [...listeners]) cb(current);
}

export function subscribeSoundSettings(cb: Listener): () => void {
  listeners.add(cb);
  return () => {
    listeners.delete(cb);
  };
}
