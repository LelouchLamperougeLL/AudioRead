// @vitest-environment node
import { describe, expect, it } from 'vitest';
import {
  estimatedMakeupDb,
  LEVELER_CROSSOVERS_HZ,
  resolveChainParams,
} from '@/services/soundFx/chainParams';
import {
  applyPreset,
  DEFAULT_SOUND_SETTINGS,
  type SoundSettings,
} from '@/services/soundFx/settings';

const base = (over: Partial<SoundSettings> = {}): SoundSettings => ({
  ...DEFAULT_SOUND_SETTINGS,
  customGainsDb: [...DEFAULT_SOUND_SETTINGS.customGainsDb],
  ...over,
});

describe('resolveChainParams', () => {
  it('active follows neutrality', () => {
    expect(resolveChainParams(base()).active).toBe(false);
    expect(resolveChainParams(base({ mono: true })).active).toBe(true);
    expect(resolveChainParams(base({ skipSilence: true })).active).toBe(true);
    expect(resolveChainParams(base({ leveler: true })).active).toBe(true);
    expect(resolveChainParams(base({ boostDb: 1 })).active).toBe(true);
    expect(resolveChainParams(applyPreset(base(), 'voice_clarity')).active).toBe(true);
    expect(resolveChainParams(base({ autoRewind: false })).active).toBe(false);
  });

  it('carries eq gains, leveler, mono and skip flags', () => {
    const p = resolveChainParams({
      ...applyPreset(base(), 'commute'),
      mono: true,
      skipSilence: true,
    });
    expect(p.eqGainsDb).toEqual([-8.5, -1, -3, 2, 5, 0]);
    expect(p.leveler).toBe(true);
    expect(p.mono).toBe(true);
    expect(p.skipSilence).toBe(true);
  });

  it('has the normal leveler bands', () => {
    const [low, mid, high] = resolveChainParams(base({ leveler: true })).levelerBands;
    expect(low).toMatchObject({
      thresholdDb: -24,
      kneeDb: 6,
      ratio: 2.5,
      attackSec: 0.012,
      releaseSec: 0.12,
    });
    expect(mid).toMatchObject({
      thresholdDb: -24,
      kneeDb: 8,
      ratio: 3,
      attackSec: 0.006,
      releaseSec: 0.14,
    });
    expect(high).toMatchObject({
      thresholdDb: -26,
      kneeDb: 6,
      ratio: 2.5,
      attackSec: 0.005,
      releaseSec: 0.1,
    });
  });

  it('has the night_whisper leveler bands', () => {
    const [low, mid, high] = resolveChainParams(applyPreset(base(), 'night_whisper')).levelerBands;
    expect(low).toMatchObject({
      thresholdDb: -24,
      kneeDb: 6,
      ratio: 3,
      attackSec: 0.012,
      releaseSec: 0.12,
    });
    expect(mid).toMatchObject({
      thresholdDb: -28,
      kneeDb: 8,
      ratio: 4,
      attackSec: 0.006,
      releaseSec: 0.14,
    });
    expect(high).toMatchObject({
      thresholdDb: -26,
      kneeDb: 6,
      ratio: 3,
      attackSec: 0.005,
      releaseSec: 0.1,
    });
  });

  it('only switches to the night_whisper bands for that preset', () => {
    const commute = resolveChainParams(applyPreset(base(), 'commute')).levelerBands;
    expect(commute[1].ratio).toBe(3);
  });

  it('trims equal post - 0.5 * estimatedMakeupDb', () => {
    expect(estimatedMakeupDb(-24, 2.5)).toBeCloseTo(8.64, 10);
    const normal = resolveChainParams(base({ leveler: true })).levelerBands;
    expect(normal[0].trimDb).toBeCloseTo(1 - 0.5 * estimatedMakeupDb(-24, 2.5), 10);
    expect(normal[0].trimDb).toBeCloseTo(-3.32, 10);
    expect(normal[1].trimDb).toBeCloseTo(3 - 0.5 * estimatedMakeupDb(-24, 3), 10);
    expect(normal[2].trimDb).toBeCloseTo(1 - 0.5 * estimatedMakeupDb(-26, 2.5), 10);
    const night = resolveChainParams(applyPreset(base(), 'night_whisper')).levelerBands;
    expect(night[0].trimDb).toBeCloseTo(1 - 0.5 * estimatedMakeupDb(-24, 3), 10);
    expect(night[1].trimDb).toBeCloseTo(3 - 0.5 * estimatedMakeupDb(-28, 4), 10);
    expect(night[2].trimDb).toBeCloseTo(1 - 0.5 * estimatedMakeupDb(-26, 3), 10);
  });

  it('boostGain is 1 at 0 dB and about 5.6234 at 15 dB', () => {
    expect(resolveChainParams(base()).boostGain).toBe(1);
    expect(resolveChainParams(base({ boostDb: 15 })).boostGain).toBeCloseTo(5.6234, 4);
  });

  it('has the limiter: threshold -1, ratio 20, knee 0, trim about -0.57', () => {
    const { limiter } = resolveChainParams(base());
    expect(limiter).toMatchObject({
      thresholdDb: -1,
      kneeDb: 0,
      ratio: 20,
      attackSec: 0.0015,
      releaseSec: 0.06,
    });
    expect(limiter.trimDb).toBeCloseTo(-0.57, 2);
    expect(limiter.trimDb).toBeCloseTo(-estimatedMakeupDb(-1, 20), 12);
  });

  it('exposes the crossover frequencies', () => {
    expect([...LEVELER_CROSSOVERS_HZ]).toEqual([250, 4000]);
  });
});
