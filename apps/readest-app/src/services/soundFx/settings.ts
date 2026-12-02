export const EQ_BAND_COUNT = 6;
export const EQ_MIN_DB = -12;
export const EQ_MAX_DB = 12;
export const BOOST_MAX_DB = 15;

export type EqBandId = 'rumble' | 'warmth' | 'demud' | 'body' | 'clarity' | 'air';
export type EqFilterKind = 'lowshelf' | 'peaking' | 'highshelf';

export interface EqBandSpec {
  id: EqBandId;
  centreHz: number;
  kind: EqFilterKind;
  frequencyHz: number;
  /** Linear Q for peaking bands. Shelves have no Q: the Web Audio spec fixes the shelf slope S = 1. */
  q: number | null;
}

/** Q of a peaking band whose edges sit at loHz and hiHz (octave-style band edges). */
export function qFromEdges(loHz: number, hiHz: number): number {
  const r = hiHz / loHz;
  return Math.sqrt(r) / (r - 1);
}

export const EQ_BANDS: readonly EqBandSpec[] = [
  { id: 'rumble', centreHz: 60, kind: 'lowshelf', frequencyHz: 100, q: null },
  { id: 'warmth', centreHz: 160, kind: 'peaking', frequencyHz: 160, q: qFromEdges(100, 260) },
  { id: 'demud', centreHz: 400, kind: 'peaking', frequencyHz: 400, q: qFromEdges(260, 750) },
  { id: 'body', centreHz: 1200, kind: 'peaking', frequencyHz: 1200, q: qFromEdges(750, 2000) },
  { id: 'clarity', centreHz: 3200, kind: 'peaking', frequencyHz: 3200, q: qFromEdges(2000, 5000) },
  { id: 'air', centreHz: 7500, kind: 'highshelf', frequencyHz: 5000, q: null },
];

export type VoiceEqPresetId =
  | 'off'
  | 'voice_clarity'
  | 'warm_narrator'
  | 'commute'
  | 'night_whisper'
  | 'de_muddy'
  | 'custom';

/** In UI order. */
export const VOICE_EQ_PRESET_IDS: readonly VoiceEqPresetId[] = [
  'off',
  'voice_clarity',
  'warm_narrator',
  'commute',
  'night_whisper',
  'de_muddy',
  'custom',
];

export interface VoiceEqPreset {
  gainsDb: readonly number[];
  leveler: boolean;
  boostDb: number;
}

// These are AudioRead 1's presets (android-legacy VoiceEqConfig.kt) re-fitted by least squares so that these six
// biquads reproduce AR1's band-split curves within 1 dB at each band centre. The AR1 values were:
// - voice_clarity: -6, -1.5, -2.5, 1, 3.5, -1
// - warm_narrator: -4, 1.5, -1.5, 1, 1.5, -3.5
// - commute: -8, -3, -2.5, 2, 4.5, 0.5
// - night_whisper: -5, -1, -1.5, 1.5, 2.5, -4
// - de_muddy: -7, -3.5, -4, 1.5, 4, 1
//
// Applying AR1's numbers directly over-cuts the 160 Hz band, which holds male voice fundamentals, because adjacent
// biquads overlap.
export const VOICE_EQ_PRESETS: Readonly<Record<Exclude<VoiceEqPresetId, 'custom'>, VoiceEqPreset>> =
  {
    off: { gainsDb: [0, 0, 0, 0, 0, 0], leveler: false, boostDb: 0 },
    voice_clarity: { gainsDb: [-6.5, 0, -3, 1, 4, -1.5], leveler: false, boostDb: 0 },
    warm_narrator: { gainsDb: [-5, 3, -2.5, 1, 2, -4], leveler: false, boostDb: 0 },
    commute: { gainsDb: [-8.5, -1, -3, 2, 5, 0], leveler: true, boostDb: 3.5 },
    night_whisper: { gainsDb: [-5.5, 0.5, -2, 1.5, 3.5, -4.5], leveler: true, boostDb: 1.5 },
    de_muddy: { gainsDb: [-7.5, -1.5, -4.5, 2, 4, 0.5], leveler: false, boostDb: 1 },
  };

export const AUTO_REWIND_LONG_PAUSE_OPTIONS_MIN = [1, 2, 5, 10, 15, 30, 60] as const;

export interface SoundSettings {
  eqPreset: VoiceEqPresetId;
  /** 6 values, used when eqPreset === 'custom'. */
  customGainsDb: number[];
  leveler: boolean;
  /** 0..15 in 0.5 dB steps. */
  boostDb: number;
  mono: boolean;
  skipSilence: boolean;
  autoRewind: boolean;
  /** One of AUTO_REWIND_LONG_PAUSE_OPTIONS_MIN. */
  autoRewindLongPauseMin: number;
}

export const DEFAULT_SOUND_SETTINGS: SoundSettings = {
  eqPreset: 'off',
  customGainsDb: [0, 0, 0, 0, 0, 0],
  leveler: false,
  boostDb: 0,
  mono: false,
  skipSilence: false,
  autoRewind: true,
  autoRewindLongPauseMin: 5,
};

const DEFAULT_LONG_PAUSE_MIN = 5;

function snapAndClamp(db: number, min: number, max: number): number {
  if (!Number.isFinite(db)) return 0;
  const v = Math.min(max, Math.max(min, Math.round(db * 2) / 2));
  return v === 0 ? 0 : v; // never -0
}

export function clampGainDb(db: number): number {
  return snapAndClamp(db, EQ_MIN_DB, EQ_MAX_DB);
}

export function clampBoostDb(db: number): number {
  return snapAndClamp(db, 0, BOOST_MAX_DB);
}

function normalizeGains(gains: readonly unknown[]): number[] {
  const out: number[] = [];
  for (let i = 0; i < EQ_BAND_COUNT; i++) {
    const g = gains[i];
    out.push(typeof g === 'number' ? clampGainDb(g) : 0);
  }
  return out;
}

function isPresetId(v: unknown): v is VoiceEqPresetId {
  return typeof v === 'string' && (VOICE_EQ_PRESET_IDS as readonly string[]).includes(v);
}

export function effectiveGainsDb(s: SoundSettings): number[] {
  if (s.eqPreset === 'custom') return normalizeGains(s.customGainsDb);
  return [...VOICE_EQ_PRESETS[s.eqPreset].gainsDb];
}

export function applyPreset(s: SoundSettings, id: VoiceEqPresetId): SoundSettings {
  if (id === 'custom') return { ...s, customGainsDb: [...s.customGainsDb], eqPreset: 'custom' };
  const preset = VOICE_EQ_PRESETS[id];
  return {
    ...s,
    customGainsDb: [...s.customGainsDb],
    eqPreset: id,
    leveler: preset.leveler,
    boostDb: preset.boostDb,
  };
}

export function setBandGain(s: SoundSettings, index: number, db: number): SoundSettings {
  if (!Number.isInteger(index) || index < 0 || index >= EQ_BAND_COUNT) return s;
  const gains = effectiveGainsDb(s);
  gains[index] = clampGainDb(db);
  return { ...s, eqPreset: 'custom', customGainsDb: gains };
}

export function resetCustomGains(s: SoundSettings): SoundSettings {
  return { ...s, customGainsDb: new Array<number>(EQ_BAND_COUNT).fill(0) };
}

export function normalizeSoundSettings(raw: unknown): SoundSettings {
  const d = DEFAULT_SOUND_SETTINGS;
  const r: Record<string, unknown> =
    typeof raw === 'object' && raw !== null ? (raw as Record<string, unknown>) : {};
  const bool = (v: unknown, fallback: boolean) => (typeof v === 'boolean' ? v : fallback);
  const pause = r['autoRewindLongPauseMin'];
  const preset = r['eqPreset'];
  return {
    eqPreset: isPresetId(preset) ? preset : d.eqPreset,
    customGainsDb: normalizeGains(
      Array.isArray(r['customGainsDb']) ? (r['customGainsDb'] as unknown[]) : [],
    ),
    leveler: bool(r['leveler'], d.leveler),
    boostDb: typeof r['boostDb'] === 'number' ? clampBoostDb(r['boostDb']) : d.boostDb,
    mono: bool(r['mono'], d.mono),
    skipSilence: bool(r['skipSilence'], d.skipSilence),
    autoRewind: bool(r['autoRewind'], d.autoRewind),
    autoRewindLongPauseMin:
      typeof pause === 'number' &&
      (AUTO_REWIND_LONG_PAUSE_OPTIONS_MIN as readonly number[]).includes(pause)
        ? pause
        : DEFAULT_LONG_PAUSE_MIN,
  };
}

export function isSoundNeutral(s: SoundSettings): boolean {
  return (
    effectiveGainsDb(s).every((g) => g === 0) &&
    !s.leveler &&
    s.boostDb === 0 &&
    !s.mono &&
    !s.skipSilence
  );
}
