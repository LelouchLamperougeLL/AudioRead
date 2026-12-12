import { effectiveGainsDb, isSoundNeutral, type SoundSettings } from './settings';

export interface CompressorParams {
  thresholdDb: number;
  kneeDb: number;
  ratio: number;
  attackSec: number;
  releaseSec: number;
  trimDb: number;
}

export interface ChainParams {
  /** !isSoundNeutral(settings) */
  active: boolean;
  eqGainsDb: number[];
  leveler: boolean;
  /** <250 Hz, 250-4000 Hz, >4000 Hz */
  levelerBands: [CompressorParams, CompressorParams, CompressorParams];
  /** 10 ** (boostDb / 20) */
  boostGain: number;
  limiter: CompressorParams;
  mono: boolean;
  skipSilence: boolean;
}

export const LEVELER_CROSSOVERS_HZ = [250, 4000] as const;

/**
 * Web Audio's DynamicsCompressorNode adds automatic makeup gain (the spec's fullRangeMakeupGain^0.6). This is
 * that gain, in dB, for a given threshold and ratio.
 */
export function estimatedMakeupDb(thresholdDb: number, ratio: number): number {
  return 0.6 * -thresholdDb * (1 - 1 / ratio);
}

interface BandSpec {
  thresholdDb: number;
  kneeDb: number;
  ratio: number;
  attackSec: number;
  releaseSec: number;
  postDb: number;
}

type BandSpecs = [BandSpec, BandSpec, BandSpec];

// AudioRead 1's multiband compressor values.
const NORMAL_BANDS: BandSpecs = [
  { thresholdDb: -24, kneeDb: 6, ratio: 2.5, attackSec: 0.012, releaseSec: 0.12, postDb: 1 },
  { thresholdDb: -24, kneeDb: 8, ratio: 3.0, attackSec: 0.006, releaseSec: 0.14, postDb: 3 },
  { thresholdDb: -26, kneeDb: 6, ratio: 2.5, attackSec: 0.005, releaseSec: 0.1, postDb: 1 },
];

const NIGHT_WHISPER_BANDS: BandSpecs = [
  { thresholdDb: -24, kneeDb: 6, ratio: 3.0, attackSec: 0.012, releaseSec: 0.12, postDb: 1 },
  { thresholdDb: -28, kneeDb: 8, ratio: 4.0, attackSec: 0.006, releaseSec: 0.14, postDb: 3 },
  { thresholdDb: -26, kneeDb: 6, ratio: 3.0, attackSec: 0.005, releaseSec: 0.1, postDb: 1 },
];

// Keeping about half of the automatic makeup lets quiet speech rise a few dB while peaks come down. AR1's
// DynamicsProcessing had no automatic makeup.
function bandToParams(b: BandSpec): CompressorParams {
  return {
    thresholdDb: b.thresholdDb,
    kneeDb: b.kneeDb,
    ratio: b.ratio,
    attackSec: b.attackSec,
    releaseSec: b.releaseSec,
    trimDb: b.postDb - 0.5 * estimatedMakeupDb(b.thresholdDb, b.ratio),
  };
}

function limiterParams(): CompressorParams {
  return {
    thresholdDb: -1,
    kneeDb: 0,
    ratio: 20,
    attackSec: 0.0015,
    releaseSec: 0.06,
    // Unity below the threshold: cancels the compressor node's automatic makeup.
    trimDb: -estimatedMakeupDb(-1, 20),
  };
}

export function resolveChainParams(s: SoundSettings): ChainParams {
  const specs = s.eqPreset === 'night_whisper' ? NIGHT_WHISPER_BANDS : NORMAL_BANDS;
  return {
    active: !isSoundNeutral(s),
    eqGainsDb: effectiveGainsDb(s),
    leveler: s.leveler,
    levelerBands: [bandToParams(specs[0]), bandToParams(specs[1]), bandToParams(specs[2])],
    boostGain: 10 ** (s.boostDb / 20),
    limiter: limiterParams(),
    mono: s.mono,
    skipSilence: s.skipSilence,
  };
}
