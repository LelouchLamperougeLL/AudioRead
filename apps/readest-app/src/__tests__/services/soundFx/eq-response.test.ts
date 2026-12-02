// @vitest-environment node
import { describe, expect, it } from 'vitest';
import {
  biquadCoefficients,
  biquadResponse,
  eqResponseDb,
  magnitudeDb,
  responseCurveFrequencies,
} from '@/services/soundFx/eqResponse';
import { EQ_BANDS, VOICE_EQ_PRESETS } from '@/services/soundFx/settings';
import { BUTTERWORTH_Q_DB } from '@/services/soundFx/VoiceFxChain';

const FS = 48000;
const CENTRES = EQ_BANDS.map((b) => b.centreHz);

function gainsWith(index: number, db: number): number[] {
  const g = [0, 0, 0, 0, 0, 0];
  g[index] = db;
  return g;
}

describe('eqResponseDb', () => {
  it('is 0 dB everywhere for all-zero gains', () => {
    const out = eqResponseDb([0, 0, 0, 0, 0, 0], responseCurveFrequencies(200));
    for (const v of out) expect(Math.abs(v)).toBeLessThan(1e-9);
  });

  it('a single peaking band at +6 dB gives 6 dB at its centre', () => {
    for (const i of [1, 2, 3, 4]) {
      const [v] = eqResponseDb(gainsWith(i, 6), [EQ_BANDS[i]!.centreHz]);
      expect(v).toBeGreaterThan(5.99);
      expect(v).toBeLessThan(6.01);
    }
  });

  it('a lowshelf of G gives G at 20 Hz and G/2 at its corner', () => {
    for (const g of [-9, 6, 12]) {
      const [low, corner] = eqResponseDb(gainsWith(0, g), [20, 100]);
      expect(Math.abs(low! - g)).toBeLessThan(0.3);
      expect(Math.abs(corner! - g / 2)).toBeLessThan(0.05);
    }
  });

  it('a highshelf of G gives G at 18 kHz and G/2 at its corner', () => {
    for (const g of [-9, 6, 12]) {
      const [high, corner] = eqResponseDb(gainsWith(5, g), [18000, 5000]);
      expect(Math.abs(high! - g)).toBeLessThan(0.3);
      expect(Math.abs(corner! - g / 2)).toBeLessThan(0.05);
    }
  });

  it("reproduces AudioRead 1's band values within 1 dB at each band centre", () => {
    const ar1: Record<string, number[]> = {
      voice_clarity: [-6, -1.5, -2.5, 1, 3.5, -1],
      warm_narrator: [-4, 1.5, -1.5, 1, 1.5, -3.5],
      commute: [-8, -3, -2.5, 2, 4.5, 0.5],
      night_whisper: [-5, -1, -1.5, 1.5, 2.5, -4],
      de_muddy: [-7, -3.5, -4, 1.5, 4, 1],
    };
    for (const [id, want] of Object.entries(ar1)) {
      const gains = VOICE_EQ_PRESETS[id as keyof typeof VOICE_EQ_PRESETS].gainsDb;
      const got = eqResponseDb(gains, CENTRES);
      got.forEach((v, i) => {
        expect(
          Math.abs(v - want[i]!),
          `${id} band ${i}: got ${v}, AR1 ${want[i]}`,
        ).toBeLessThanOrEqual(1.0);
      });
    }
  });
});

describe('biquad Q semantics', () => {
  it('lowpass Q is in dB: a Butterworth section is -3.01 dB at its corner', () => {
    const lp = biquadCoefficients('lowpass', 1000, BUTTERWORTH_Q_DB, 0, FS);
    expect(magnitudeDb(lp, 1000, FS)).toBeCloseTo(-3.0103, 3);
    const hp = biquadCoefficients('highpass', 1000, BUTTERWORTH_Q_DB, 0, FS);
    expect(magnitudeDb(hp, 1000, FS)).toBeCloseTo(-3.0103, 3);
  });

  it('allpass has unity magnitude everywhere', () => {
    const ap = biquadCoefficients('allpass', 4000, Math.SQRT1_2, 0, FS);
    for (const f of responseCurveFrequencies(40))
      expect(Math.abs(magnitudeDb(ap, f, FS))).toBeLessThan(1e-9);
  });
});

describe('leveler crossover flatness', () => {
  it('the three LR4 bands sum flat from 20 Hz to 20 kHz', () => {
    const lp = (f: number) => biquadCoefficients('lowpass', f, BUTTERWORTH_Q_DB, 0, FS);
    const hp = (f: number) => biquadCoefficients('highpass', f, BUTTERWORTH_Q_DB, 0, FS);
    const ap = biquadCoefficients('allpass', 4000, Math.SQRT1_2, 0, FS);
    const sections = { lp250: lp(250), hp250: hp(250), lp4k: lp(4000), hp4k: hp(4000) };

    for (const f of responseCurveFrequencies(400)) {
      const r = (c: Parameters<typeof biquadResponse>[0]) => biquadResponse(c, f, FS);
      const mul = (...xs: { re: number; im: number }[]) =>
        xs.reduce((a, b) => ({ re: a.re * b.re - a.im * b.im, im: a.re * b.im + a.im * b.re }));
      const low = mul(r(sections.lp250), r(sections.lp250), r(ap));
      const mid = mul(r(sections.hp250), r(sections.hp250), r(sections.lp4k), r(sections.lp4k));
      const high = mul(r(sections.hp250), r(sections.hp250), r(sections.hp4k), r(sections.hp4k));
      const re = low.re + mid.re + high.re;
      const im = low.im + mid.im + high.im;
      const db = 10 * Math.log10(re * re + im * im);
      expect(Math.abs(db), `at ${f} Hz`).toBeLessThan(0.05);
    }
  });
});

describe('responseCurveFrequencies', () => {
  it('has 96 log-spaced points from 20 Hz to 20 kHz', () => {
    const f = responseCurveFrequencies(96);
    expect(f).toHaveLength(96);
    expect(f[0]).toBe(20);
    expect(f[95]).toBe(20000);
    for (let i = 1; i < f.length; i++) expect(f[i]!).toBeGreaterThan(f[i - 1]!);
  });

  it('defaults to 96 points', () => {
    expect(responseCurveFrequencies()).toHaveLength(96);
  });
});
