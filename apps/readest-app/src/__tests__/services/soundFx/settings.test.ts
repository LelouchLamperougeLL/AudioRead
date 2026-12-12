// @vitest-environment node
import { describe, expect, it } from 'vitest';
import {
  applyPreset,
  AUTO_REWIND_LONG_PAUSE_OPTIONS_MIN,
  clampBoostDb,
  clampGainDb,
  DEFAULT_SOUND_SETTINGS,
  effectiveGainsDb,
  EQ_BANDS,
  isSoundNeutral,
  normalizeSoundSettings,
  qFromEdges,
  resetCustomGains,
  setBandGain,
  type SoundSettings,
  VOICE_EQ_PRESET_IDS,
  VOICE_EQ_PRESETS,
} from '@/services/soundFx/settings';

const base = (): SoundSettings => ({
  ...DEFAULT_SOUND_SETTINGS,
  customGainsDb: [...DEFAULT_SOUND_SETTINGS.customGainsDb],
});

describe('EQ bands', () => {
  it('matches the band table', () => {
    expect(EQ_BANDS.map((b) => [b.id, b.centreHz, b.kind, b.frequencyHz])).toEqual([
      ['rumble', 60, 'lowshelf', 100],
      ['warmth', 160, 'peaking', 160],
      ['demud', 400, 'peaking', 400],
      ['body', 1200, 'peaking', 1200],
      ['clarity', 3200, 'peaking', 3200],
      ['air', 7500, 'highshelf', 5000],
    ]);
    expect(EQ_BANDS[0]!.q).toBeNull();
    expect(EQ_BANDS[5]!.q).toBeNull();
    expect(EQ_BANDS[1]!.q).toBeCloseTo(1.008, 3);
    expect(EQ_BANDS[2]!.q).toBeCloseTo(0.901, 3);
    expect(EQ_BANDS[3]!.q).toBeCloseTo(0.98, 3);
    expect(EQ_BANDS[4]!.q).toBeCloseTo(1.054, 3);
    expect(qFromEdges(100, 260)).toBeCloseTo(Math.sqrt(2.6) / 1.6, 12);
  });
});

describe('presets', () => {
  it('lists the preset ids in UI order', () => {
    expect(VOICE_EQ_PRESET_IDS).toEqual([
      'off',
      'voice_clarity',
      'warm_narrator',
      'commute',
      'night_whisper',
      'de_muddy',
      'custom',
    ]);
  });

  it('has exactly the specified values', () => {
    expect(VOICE_EQ_PRESETS).toEqual({
      off: { gainsDb: [0, 0, 0, 0, 0, 0], leveler: false, boostDb: 0 },
      voice_clarity: { gainsDb: [-6.5, 0, -3, 1, 4, -1.5], leveler: false, boostDb: 0 },
      warm_narrator: { gainsDb: [-5, 3, -2.5, 1, 2, -4], leveler: false, boostDb: 0 },
      commute: { gainsDb: [-8.5, -1, -3, 2, 5, 0], leveler: true, boostDb: 3.5 },
      night_whisper: { gainsDb: [-5.5, 0.5, -2, 1.5, 3.5, -4.5], leveler: true, boostDb: 1.5 },
      de_muddy: { gainsDb: [-7.5, -1.5, -4.5, 2, 4, 0.5], leveler: false, boostDb: 1 },
    });
  });

  it('applyPreset sets gains, leveler and boost for each preset', () => {
    for (const id of VOICE_EQ_PRESET_IDS) {
      if (id === 'custom') continue;
      const s = applyPreset(base(), id);
      expect(s.eqPreset).toBe(id);
      expect(effectiveGainsDb(s)).toEqual([...VOICE_EQ_PRESETS[id].gainsDb]);
      expect(s.leveler).toBe(VOICE_EQ_PRESETS[id].leveler);
      expect(s.boostDb).toBe(VOICE_EQ_PRESETS[id].boostDb);
    }
  });

  it("applyPreset('custom') keeps the custom gains, leveler and boost", () => {
    const start: SoundSettings = {
      ...base(),
      customGainsDb: [1, 2, 3, 4, 5, 6],
      leveler: true,
      boostDb: 7,
    };
    const s = applyPreset(start, 'custom');
    expect(s.eqPreset).toBe('custom');
    expect(s.customGainsDb).toEqual([1, 2, 3, 4, 5, 6]);
    expect(s.leveler).toBe(true);
    expect(s.boostDb).toBe(7);
    expect(effectiveGainsDb(s)).toEqual([1, 2, 3, 4, 5, 6]);
  });

  it('applyPreset leaves customGainsDb unchanged and does not mutate its input', () => {
    const start: SoundSettings = { ...base(), customGainsDb: [1, 1, 1, 1, 1, 1] };
    const copy = structuredClone(start);
    const s = applyPreset(start, 'commute');
    expect(s.customGainsDb).toEqual([1, 1, 1, 1, 1, 1]);
    expect(start).toEqual(copy);
    expect(s).not.toBe(start);
  });
});

describe('setBandGain / resetCustomGains', () => {
  it('switches to custom and keeps the other bands from the previous preset', () => {
    const start = applyPreset(base(), 'voice_clarity');
    const copy = structuredClone(start);
    const s = setBandGain(start, 2, 5.3);
    expect(s.eqPreset).toBe('custom');
    expect(s.customGainsDb).toEqual([-6.5, 0, 5.5, 1, 4, -1.5]);
    expect(start).toEqual(copy);
  });

  it('clamps the value and ignores a bad index', () => {
    expect(setBandGain(base(), 0, 50).customGainsDb[0]).toBe(12);
    const s = base();
    expect(setBandGain(s, 6, 1)).toBe(s);
    expect(setBandGain(s, -1, 1)).toBe(s);
    expect(setBandGain(s, 1.5, 1)).toBe(s);
  });

  it('resetCustomGains zeroes the custom gains and keeps the preset', () => {
    const s = resetCustomGains({
      ...applyPreset(base(), 'commute'),
      customGainsDb: [1, 2, 3, 4, 5, 6],
    });
    expect(s.customGainsDb).toEqual([0, 0, 0, 0, 0, 0]);
    expect(s.eqPreset).toBe('commute');
  });
});

describe('clamping', () => {
  it('clampGainDb snaps to 0.5 dB, clamps, and never returns -0 or NaN', () => {
    expect(clampGainDb(12.3)).toBe(12);
    expect(clampGainDb(-20)).toBe(-12);
    expect(clampGainDb(1.26)).toBe(1.5);
    expect(clampGainDb(Number.NaN)).toBe(0);
    expect(clampGainDb(Number.POSITIVE_INFINITY)).toBe(0);
    expect(Object.is(clampGainDb(-0.2), 0)).toBe(true);
    expect(Object.is(clampGainDb(-0), 0)).toBe(true);
  });

  it('clampBoostDb clamps to 0..15', () => {
    expect(clampBoostDb(-1)).toBe(0);
    expect(Object.is(clampBoostDb(-0.2), 0)).toBe(true);
    expect(clampBoostDb(20)).toBe(15);
    expect(clampBoostDb(3.3)).toBe(3.5);
  });
});

describe('normalizeSoundSettings', () => {
  it('falls back to the defaults for garbage', () => {
    for (const raw of [null, undefined, 'x', 42, [], true]) {
      expect(normalizeSoundSettings(raw)).toEqual(DEFAULT_SOUND_SETTINGS);
    }
  });

  it('gives wrong-typed fields their default', () => {
    const s = normalizeSoundSettings({
      eqPreset: 7,
      customGainsDb: 'nope',
      leveler: 'yes',
      boostDb: '3',
      mono: 1,
      skipSilence: null,
      autoRewind: 'false',
      autoRewindLongPauseMin: '10',
    });
    expect(s).toEqual(DEFAULT_SOUND_SETTINGS);
  });

  it('falls back for a bad preset id and a bad minute value', () => {
    const s = normalizeSoundSettings({ eqPreset: 'loud', autoRewindLongPauseMin: 7 });
    expect(s.eqPreset).toBe('off');
    expect(s.autoRewindLongPauseMin).toBe(5);
  });

  it('keeps valid values', () => {
    for (const min of AUTO_REWIND_LONG_PAUSE_OPTIONS_MIN) {
      expect(normalizeSoundSettings({ autoRewindLongPauseMin: min }).autoRewindLongPauseMin).toBe(
        min,
      );
    }
    const s = normalizeSoundSettings({
      eqPreset: 'commute',
      leveler: true,
      boostDb: 3.5,
      mono: true,
      skipSilence: true,
      autoRewind: false,
    });
    expect(s).toMatchObject({
      eqPreset: 'commute',
      leveler: true,
      boostDb: 3.5,
      mono: true,
      skipSilence: true,
      autoRewind: false,
    });
  });

  it('pads, truncates and clamps customGainsDb, and zeroes non-numbers', () => {
    expect(normalizeSoundSettings({ customGainsDb: [1, 2] }).customGainsDb).toEqual([
      1, 2, 0, 0, 0, 0,
    ]);
    expect(
      normalizeSoundSettings({ customGainsDb: [1, 2, 3, 4, 5, 6, 7, 8] }).customGainsDb,
    ).toEqual([1, 2, 3, 4, 5, 6]);
    expect(
      normalizeSoundSettings({ customGainsDb: [99, -99, 'a', null, Number.NaN, 1.26] })
        .customGainsDb,
    ).toEqual([12, -12, 0, 0, 0, 1.5]);
  });

  it('clamps the boost', () => {
    expect(normalizeSoundSettings({ boostDb: 99 }).boostDb).toBe(15);
    expect(normalizeSoundSettings({ boostDb: -4 }).boostDb).toBe(0);
  });

  it('does not share the defaults array', () => {
    const s = normalizeSoundSettings(null);
    expect(s.customGainsDb).not.toBe(DEFAULT_SOUND_SETTINGS.customGainsDb);
  });
});

describe('effectiveGainsDb', () => {
  it('normalizes custom gains to 6 clamped values', () => {
    const s: SoundSettings = { ...base(), eqPreset: 'custom', customGainsDb: [20, 1] };
    expect(effectiveGainsDb(s)).toEqual([12, 1, 0, 0, 0, 0]);
  });

  it('returns a fresh array for a preset', () => {
    const a = effectiveGainsDb(base());
    a[0] = 5;
    expect(effectiveGainsDb(base())[0]).toBe(0);
    expect(VOICE_EQ_PRESETS.off.gainsDb[0]).toBe(0);
  });
});

describe('isSoundNeutral', () => {
  it('is true for the defaults', () => {
    expect(isSoundNeutral(base())).toBe(true);
  });

  it('is false for each single effect', () => {
    expect(isSoundNeutral({ ...base(), eqPreset: 'voice_clarity' })).toBe(false);
    expect(
      isSoundNeutral({ ...base(), eqPreset: 'custom', customGainsDb: [0, 0, 0, 0, 0, 0.5] }),
    ).toBe(false);
    expect(isSoundNeutral({ ...base(), leveler: true })).toBe(false);
    expect(isSoundNeutral({ ...base(), boostDb: 0.5 })).toBe(false);
    expect(isSoundNeutral({ ...base(), mono: true })).toBe(false);
    expect(isSoundNeutral({ ...base(), skipSilence: true })).toBe(false);
  });

  it('ignores the auto-rewind fields and unused custom gains', () => {
    expect(isSoundNeutral({ ...base(), autoRewind: false, autoRewindLongPauseMin: 60 })).toBe(true);
    expect(isSoundNeutral({ ...base(), customGainsDb: [3, 3, 3, 3, 3, 3] })).toBe(true);
  });
});
