import type { ChainParams, CompressorParams } from './chainParams';
import { LEVELER_CROSSOVERS_HZ } from './chainParams';
import { EQ_BANDS, EQ_BAND_COUNT } from './settings';

export type FxContext = Pick<
  BaseAudioContext,
  'currentTime' | 'createGain' | 'createBiquadFilter' | 'createDynamicsCompressor'
>;

/** Time constant of every parameter change after construction. */
export const FX_SMOOTHING_SEC = 0.02;

/** Q for lowpass/highpass sections. Web Audio takes Q in dB for these two types: 20 * log10(1 / sqrt 2). */
export const BUTTERWORTH_Q_DB = 20 * Math.log10(Math.SQRT1_2);

const dbToGain = (db: number): number => 10 ** (db / 20);

/** A parameter plus the value it was last driven to. */
interface Bound {
  param: AudioParam;
  value: number;
}

/**
 * The voice-effects graph:
 *
 *   input -> (dry | mono-fold) -> 6-band EQ -> (dry | 3-band leveler) -> boost -> limiter -> (wet) -> output
 *
 * When the settings are neutral the chain is bypassed through masterDry. Every node is built once; update() only
 * ever moves AudioParams with setTargetAtTime, so changes are click-free.
 */
export class VoiceFxChain {
  readonly input: AudioNode;
  readonly output: AudioNode;

  private readonly ctx: FxContext;
  private current: ChainParams;
  private readonly nodes: AudioNode[] = [];
  private bound: Bound[] = [];
  private disposed = false;

  constructor(ctx: FxContext, params: ChainParams) {
    this.ctx = ctx;
    this.current = params;

    const gain = (): GainNode => this.track(ctx.createGain());
    const biquad = (type: BiquadFilterType, frequency: number, q?: number): BiquadFilterNode => {
      const f = this.track(ctx.createBiquadFilter());
      f.type = type;
      f.frequency.setValueAtTime(frequency, ctx.currentTime);
      if (q !== undefined) f.Q.setValueAtTime(q, ctx.currentTime);
      return f;
    };
    const comp = (): DynamicsCompressorNode => this.track(ctx.createDynamicsCompressor());

    const input = gain();
    const output = gain();
    this.input = input;
    this.output = output;

    // Bypass and the mono fold
    const masterDry = gain();
    const stereoPass = gain();
    const monoSum = gain();
    monoSum.channelCount = 1;
    monoSum.channelCountMode = 'explicit';
    monoSum.channelInterpretation = 'speakers';
    const monoPass = gain();
    const monoJoin = gain();
    input.connect(masterDry);
    masterDry.connect(output);
    input.connect(stereoPass);
    stereoPass.connect(monoJoin);
    input.connect(monoSum);
    monoSum.connect(monoPass);
    monoPass.connect(monoJoin);

    // EQ
    const eq: BiquadFilterNode[] = [];
    for (let i = 0; i < EQ_BAND_COUNT; i++) {
      const band = EQ_BANDS[i]!;
      const node = biquad(
        band.kind,
        band.frequencyHz,
        band.kind === 'peaking' && band.q !== null ? band.q : undefined,
      );
      eq.push(node);
      (i === 0 ? monoJoin : eq[i - 1]!).connect(node);
    }
    const eqOut = eq[EQ_BAND_COUNT - 1]!;

    // Leveler: three Linkwitz-Riley bands. Two Butterworth sections in series make each LR4 filter.
    const [lowSplit, highSplit] = LEVELER_CROSSOVERS_HZ;
    const levelerDry = gain();
    const levelerWet = gain();
    const levelerJoin = gain();
    eqOut.connect(levelerDry);
    levelerDry.connect(levelerJoin);
    levelerWet.connect(levelerJoin);

    const comps: DynamicsCompressorNode[] = [comp(), comp(), comp()];
    const trims: GainNode[] = [gain(), gain(), gain()];
    const chainNodes = (nodes: AudioNode[]) => {
      for (let i = 0; i < nodes.length - 1; i++) nodes[i]!.connect(nodes[i + 1]!);
    };

    // Low band, phase-matched to the high split by an allpass so the three bands sum flat.
    const lp250a = biquad('lowpass', lowSplit, BUTTERWORTH_Q_DB);
    const lp250b = biquad('lowpass', lowSplit, BUTTERWORTH_Q_DB);
    const ap4000 = biquad('allpass', highSplit, Math.SQRT1_2);
    eqOut.connect(lp250a);
    chainNodes([lp250a, lp250b, ap4000, comps[0]!, trims[0]!]);
    trims[0]!.connect(levelerWet);

    // Everything above the low split
    const hp250a = biquad('highpass', lowSplit, BUTTERWORTH_Q_DB);
    const hp250b = biquad('highpass', lowSplit, BUTTERWORTH_Q_DB);
    eqOut.connect(hp250a);
    hp250a.connect(hp250b);

    // Mid band
    const lp4000a = biquad('lowpass', highSplit, BUTTERWORTH_Q_DB);
    const lp4000b = biquad('lowpass', highSplit, BUTTERWORTH_Q_DB);
    hp250b.connect(lp4000a);
    chainNodes([lp4000a, lp4000b, comps[1]!, trims[1]!]);
    trims[1]!.connect(levelerWet);

    // High band
    const hp4000a = biquad('highpass', highSplit, BUTTERWORTH_Q_DB);
    const hp4000b = biquad('highpass', highSplit, BUTTERWORTH_Q_DB);
    hp250b.connect(hp4000a);
    chainNodes([hp4000a, hp4000b, comps[2]!, trims[2]!]);
    trims[2]!.connect(levelerWet);

    // Boost, limiter, master
    const boost = gain();
    const limiter = comp();
    const limiterTrim = gain();
    const masterWet = gain();
    chainNodes([levelerJoin, boost, limiter, limiterTrim, masterWet, output]);

    // Initial values: the only time setValueAtTime is used.
    const t = ctx.currentTime;
    const bind = (param: AudioParam, value: number) => {
      param.setValueAtTime(value, t);
      this.bound.push({ param, value });
    };
    const bindCompressor = (c: DynamicsCompressorNode, p: CompressorParams) => {
      bind(c.threshold, p.thresholdDb);
      bind(c.knee, p.kneeDb);
      bind(c.ratio, p.ratio);
      bind(c.attack, p.attackSec);
      bind(c.release, p.releaseSec);
    };
    // The order here must match targets().
    bind(masterDry.gain, params.active ? 0 : 1);
    bind(masterWet.gain, params.active ? 1 : 0);
    bind(stereoPass.gain, params.mono ? 0 : 1);
    bind(monoPass.gain, params.mono ? 1 : 0);
    bind(levelerDry.gain, params.leveler ? 0 : 1);
    bind(levelerWet.gain, params.leveler ? 1 : 0);
    eq.forEach((f, i) => {
      bind(f.gain, params.eqGainsDb[i] ?? 0);
    });
    for (let i = 0; i < 3; i++) {
      bindCompressor(comps[i]!, params.levelerBands[i]!);
      bind(trims[i]!.gain, dbToGain(params.levelerBands[i]!.trimDb));
    }
    bind(boost.gain, params.boostGain);
    bindCompressor(limiter, params.limiter);
    bind(limiterTrim.gain, dbToGain(params.limiter.trimDb));
  }

  get params(): ChainParams {
    return this.current;
  }

  /** Target values for every bound parameter, in the order the constructor bound them. */
  private static targets(p: ChainParams): number[] {
    const compressor = (c: CompressorParams) => [
      c.thresholdDb,
      c.kneeDb,
      c.ratio,
      c.attackSec,
      c.releaseSec,
    ];
    const out: number[] = [
      p.active ? 0 : 1,
      p.active ? 1 : 0,
      p.mono ? 0 : 1,
      p.mono ? 1 : 0,
      p.leveler ? 0 : 1,
      p.leveler ? 1 : 0,
    ];
    for (let i = 0; i < EQ_BAND_COUNT; i++) out.push(p.eqGainsDb[i] ?? 0);
    for (let i = 0; i < 3; i++) {
      out.push(...compressor(p.levelerBands[i]!), dbToGain(p.levelerBands[i]!.trimDb));
    }
    out.push(p.boostGain, ...compressor(p.limiter), dbToGain(p.limiter.trimDb));
    return out;
  }

  update(params: ChainParams): void {
    if (this.disposed) return;
    const targets = VoiceFxChain.targets(params);
    const now = this.ctx.currentTime;
    for (let i = 0; i < this.bound.length; i++) {
      const b = this.bound[i]!;
      const target = targets[i]!;
      if (b.value === target) continue;
      b.value = target;
      b.param.setTargetAtTime(target, now, FX_SMOOTHING_SEC);
    }
    this.current = params;
  }

  dispose(): void {
    if (this.disposed) return;
    this.disposed = true;
    for (const n of this.nodes) {
      try {
        n.disconnect();
      } catch {
        // already disconnected
      }
    }
    this.bound = [];
  }

  private track<T extends AudioNode>(node: T): T {
    this.nodes.push(node);
    return node;
  }
}
