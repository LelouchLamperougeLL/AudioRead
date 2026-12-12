import { EQ_BANDS, type EqFilterKind } from './settings';

export type BiquadKind = EqFilterKind | 'lowpass' | 'highpass' | 'allpass';

export interface BiquadCoefficients {
  b: [number, number, number];
  a: [number, number, number];
}

/**
 * Web Audio spec formulas (Audio EQ Cookbook). Q is linear for peaking and allpass, but in dB for lowpass and
 * highpass. Shelves ignore Q (slope S = 1).
 */
export function biquadCoefficients(
  kind: BiquadKind,
  frequencyHz: number,
  q: number,
  gainDb: number,
  sampleRate: number,
): BiquadCoefficients {
  const A = 10 ** (gainDb / 40);
  const w0 = (2 * Math.PI * frequencyHz) / sampleRate;
  const c = Math.cos(w0);
  const s = Math.sin(w0);

  switch (kind) {
    case 'peaking': {
      const alpha = s / (2 * q);
      return {
        b: [1 + alpha * A, -2 * c, 1 - alpha * A],
        a: [1 + alpha / A, -2 * c, 1 - alpha / A],
      };
    }
    case 'lowshelf': {
      const alpha = (s / 2) * Math.SQRT2;
      const k = 2 * Math.sqrt(A) * alpha;
      return {
        b: [
          A * (A + 1 - (A - 1) * c + k),
          2 * A * (A - 1 - (A + 1) * c),
          A * (A + 1 - (A - 1) * c - k),
        ],
        a: [A + 1 + (A - 1) * c + k, -2 * (A - 1 + (A + 1) * c), A + 1 + (A - 1) * c - k],
      };
    }
    case 'highshelf': {
      const alpha = (s / 2) * Math.SQRT2;
      const k = 2 * Math.sqrt(A) * alpha;
      return {
        b: [
          A * (A + 1 + (A - 1) * c + k),
          -2 * A * (A - 1 + (A + 1) * c),
          A * (A + 1 + (A - 1) * c - k),
        ],
        a: [A + 1 - (A - 1) * c + k, 2 * (A - 1 - (A + 1) * c), A + 1 - (A - 1) * c - k],
      };
    }
    case 'lowpass': {
      const alpha = s / (2 * 10 ** (q / 20));
      return {
        b: [(1 - c) / 2, 1 - c, (1 - c) / 2],
        a: [1 + alpha, -2 * c, 1 - alpha],
      };
    }
    case 'highpass': {
      const alpha = s / (2 * 10 ** (q / 20));
      return {
        b: [(1 + c) / 2, -(1 + c), (1 + c) / 2],
        a: [1 + alpha, -2 * c, 1 - alpha],
      };
    }
    case 'allpass': {
      const alpha = s / (2 * q);
      return {
        b: [1 - alpha, -2 * c, 1 + alpha],
        a: [1 + alpha, -2 * c, 1 - alpha],
      };
    }
  }
}

/** H(e^jw) = (b0 + b1 e^-jw + b2 e^-2jw) / (a0 + a1 e^-jw + a2 e^-2jw). */
export function biquadResponse(
  c: BiquadCoefficients,
  freqHz: number,
  sampleRate: number,
): { re: number; im: number } {
  const w = (2 * Math.PI * freqHz) / sampleRate;
  const c1 = Math.cos(w);
  const s1 = -Math.sin(w);
  const c2 = Math.cos(2 * w);
  const s2 = -Math.sin(2 * w);
  const nRe = c.b[0] + c.b[1] * c1 + c.b[2] * c2;
  const nIm = c.b[1] * s1 + c.b[2] * s2;
  const dRe = c.a[0] + c.a[1] * c1 + c.a[2] * c2;
  const dIm = c.a[1] * s1 + c.a[2] * s2;
  const den = dRe * dRe + dIm * dIm;
  return { re: (nRe * dRe + nIm * dIm) / den, im: (nIm * dRe - nRe * dIm) / den };
}

export function magnitudeDb(c: BiquadCoefficients, freqHz: number, sampleRate: number): number {
  const { re, im } = biquadResponse(c, freqHz, sampleRate);
  return 10 * Math.log10(re * re + im * im);
}

/** Combined response of the six EQ bands, in dB, at each frequency. */
export function eqResponseDb(
  gainsDb: readonly number[],
  freqsHz: readonly number[],
  sampleRate = 48000,
): number[] {
  const coeffs = EQ_BANDS.map((band, i) =>
    biquadCoefficients(band.kind, band.frequencyHz, band.q ?? 1, gainsDb[i] ?? 0, sampleRate),
  );
  return freqsHz.map((f) => coeffs.reduce((sum, c) => sum + magnitudeDb(c, f, sampleRate), 0));
}

/** Log-spaced frequencies from 20 Hz to 20 kHz inclusive. */
export function responseCurveFrequencies(points = 96): number[] {
  const lo = Math.log(20);
  const hi = Math.log(20000);
  const out: number[] = [];
  for (let i = 0; i < points; i++) {
    out.push(points === 1 ? 20 : Math.exp(lo + ((hi - lo) * i) / (points - 1)));
  }
  if (points > 1) out[points - 1] = 20000;
  if (points > 0) out[0] = 20;
  return out;
}
