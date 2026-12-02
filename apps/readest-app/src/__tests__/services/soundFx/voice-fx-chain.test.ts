// @vitest-environment node
import { describe, expect, it } from 'vitest';
import { type ChainParams, resolveChainParams } from '@/services/soundFx/chainParams';
import {
  applyPreset,
  DEFAULT_SOUND_SETTINGS,
  EQ_BANDS,
  type SoundSettings,
} from '@/services/soundFx/settings';
import {
  BUTTERWORTH_Q_DB,
  type FxContext,
  FX_SMOOTHING_SEC,
  VoiceFxChain,
} from '@/services/soundFx/VoiceFxChain';

type Call =
  | { kind: 'setValueAtTime'; value: number; time: number }
  | { kind: 'setTargetAtTime'; value: number; time: number; tau: number }
  | { kind: 'assign'; value: number };

class FakeParam {
  calls: Call[] = [];
  private v: number;
  constructor(
    readonly name: string,
    initial = 1,
  ) {
    this.v = initial;
  }
  get value(): number {
    return this.v;
  }
  set value(value: number) {
    this.calls.push({ kind: 'assign', value });
    this.v = value;
  }
  setValueAtTime(value: number, time: number) {
    this.calls.push({ kind: 'setValueAtTime', value, time });
    this.v = value;
    return this;
  }
  setTargetAtTime(value: number, time: number, tau: number) {
    this.calls.push({ kind: 'setTargetAtTime', value, time, tau });
    return this;
  }
  get initial(): number {
    const c = this.calls.find((x) => x.kind === 'setValueAtTime');
    if (!c) throw new Error(`no initial value for ${this.name}`);
    return c.value;
  }
}

let nextId = 0;
class FakeNode {
  readonly id = nextId++;
  type = '';
  channelCount = 2;
  channelCountMode = 'max';
  channelInterpretation = 'speakers';
  out: FakeNode[] = [];
  disconnects = 0;
  gain = new FakeParam('gain');
  frequency = new FakeParam('frequency', 350);
  Q = new FakeParam('Q', 1);
  threshold = new FakeParam('threshold', -24);
  knee = new FakeParam('knee', 30);
  ratio = new FakeParam('ratio', 12);
  attack = new FakeParam('attack', 0.003);
  release = new FakeParam('release', 0.25);
  constructor(readonly kind: 'gain' | 'biquad' | 'compressor') {}
  connect(dest: FakeNode) {
    this.out.push(dest);
    return dest;
  }
  disconnect() {
    this.disconnects++;
  }
  get params(): FakeParam[] {
    if (this.kind === 'gain') return [this.gain];
    if (this.kind === 'biquad') return [this.frequency, this.Q, this.gain];
    return [this.threshold, this.knee, this.ratio, this.attack, this.release];
  }
}

class FakeContext {
  currentTime = 1.5;
  nodes: FakeNode[] = [];
  private make(kind: FakeNode['kind']) {
    const n = new FakeNode(kind);
    this.nodes.push(n);
    return n;
  }
  createGain = () => this.make('gain');
  createBiquadFilter = () => this.make('biquad');
  createDynamicsCompressor = () => this.make('compressor');
  asContext(): FxContext {
    return this as unknown as FxContext;
  }
  allParams(): FakeParam[] {
    return this.nodes.flatMap((n) => n.params);
  }
  clearCalls() {
    for (const p of this.allParams()) p.calls = [];
  }
}

const settings = (over: Partial<SoundSettings> = {}): SoundSettings => ({
  ...DEFAULT_SOUND_SETTINGS,
  customGainsDb: [...DEFAULT_SOUND_SETTINGS.customGainsDb],
  ...over,
});

function build(params: ChainParams) {
  const ctx = new FakeContext();
  const chain = new VoiceFxChain(ctx.asContext(), params);
  return {
    ctx,
    chain,
    input: chain.input as unknown as FakeNode,
    output: chain.output as unknown as FakeNode,
  };
}

const only = (nodes: FakeNode[], what: string): FakeNode => {
  expect(nodes, what).toHaveLength(1);
  return nodes[0]!;
};

/** Walks the graph the way the spec draws it and returns every named node. */
function topology(input: FakeNode, output: FakeNode) {
  expect(input.out).toHaveLength(3);
  const masterDry = only(
    input.out.filter((n) => n.out.includes(output)),
    'masterDry',
  );
  const monoSum = only(
    input.out.filter((n) => n.channelCount === 1),
    'monoSum',
  );
  const stereoPass = only(
    input.out.filter((n) => n !== masterDry && n !== monoSum),
    'stereoPass',
  );
  const monoPass = only(monoSum.out, 'monoSum out');
  const monoJoin = only(stereoPass.out, 'stereoPass out');
  expect(monoPass.out).toEqual([monoJoin]);
  expect(masterDry.out).toEqual([output]);

  const eq: FakeNode[] = [];
  let node = only(monoJoin.out, 'monoJoin out');
  for (let i = 0; i < 6; i++) {
    eq.push(node);
    if (i < 5) node = only(node.out, `eq${i} out`);
  }
  const eq5 = eq[5]!;
  expect(eq5.out).toHaveLength(3);
  const levelerDry = only(
    eq5.out.filter((n) => n.kind === 'gain'),
    'levelerDry',
  );
  const lp250a = only(
    eq5.out.filter((n) => n.kind === 'biquad' && n.type === 'lowpass'),
    'lp250a',
  );
  const hp250a = only(
    eq5.out.filter((n) => n.kind === 'biquad' && n.type === 'highpass'),
    'hp250a',
  );
  const levelerJoin = only(levelerDry.out, 'levelerDry out');

  // low band
  const lp250b = only(lp250a.out, 'lp250a out');
  const ap4000 = only(lp250b.out, 'lp250b out');
  const comp0 = only(ap4000.out, 'ap4000 out');
  const trim0 = only(comp0.out, 'comp0 out');
  const levelerWet = only(trim0.out, 'trim0 out');
  expect(levelerWet.out).toEqual([levelerJoin]);

  // mid and high bands
  const hp250b = only(hp250a.out, 'hp250a out');
  expect(hp250b.out).toHaveLength(2);
  const lp4000a = only(
    hp250b.out.filter((n) => n.type === 'lowpass'),
    'lp4000a',
  );
  const hp4000a = only(
    hp250b.out.filter((n) => n.type === 'highpass'),
    'hp4000a',
  );
  const lp4000b = only(lp4000a.out, 'lp4000a out');
  const comp1 = only(lp4000b.out, 'lp4000b out');
  const trim1 = only(comp1.out, 'comp1 out');
  expect(trim1.out).toEqual([levelerWet]);
  const hp4000b = only(hp4000a.out, 'hp4000a out');
  const comp2 = only(hp4000b.out, 'hp4000b out');
  const trim2 = only(comp2.out, 'comp2 out');
  expect(trim2.out).toEqual([levelerWet]);

  // boost, limiter, master
  const boost = only(levelerJoin.out, 'levelerJoin out');
  const limiter = only(boost.out, 'boost out');
  const limiterTrim = only(limiter.out, 'limiter out');
  const masterWet = only(limiterTrim.out, 'limiterTrim out');
  expect(masterWet.out).toEqual([output]);

  return {
    masterDry,
    stereoPass,
    monoSum,
    monoPass,
    monoJoin,
    eq,
    levelerDry,
    levelerWet,
    levelerJoin,
    lp250a,
    lp250b,
    ap4000,
    hp250a,
    hp250b,
    lp4000a,
    lp4000b,
    hp4000a,
    hp4000b,
    comps: [comp0, comp1, comp2],
    trims: [trim0, trim1, trim2],
    boost,
    limiter,
    limiterTrim,
    masterWet,
  };
}

const dbToGain = (db: number) => 10 ** (db / 20);

describe('VoiceFxChain topology', () => {
  it('builds the graph in the spec', () => {
    const { ctx, input, output } = build(resolveChainParams(settings()));
    const t = topology(input, output);

    // mono fold
    expect(t.monoSum.channelCount).toBe(1);
    expect(t.monoSum.channelCountMode).toBe('explicit');
    expect(t.monoSum.channelInterpretation).toBe('speakers');

    // EQ
    t.eq.forEach((f, i) => {
      const band = EQ_BANDS[i]!;
      expect(f.type).toBe(band.kind);
      expect(f.frequency.initial).toBe(band.frequencyHz);
      if (band.kind === 'peaking') expect(f.Q.initial).toBeCloseTo(band.q!, 12);
      else expect(f.Q.calls).toEqual([]);
      expect(f.gain.initial).toBe(0);
    });

    // crossovers
    const butterworth = [
      t.lp250a,
      t.lp250b,
      t.hp250a,
      t.hp250b,
      t.lp4000a,
      t.lp4000b,
      t.hp4000a,
      t.hp4000b,
    ];
    const freqs = [250, 250, 250, 250, 4000, 4000, 4000, 4000];
    const types = [
      'lowpass',
      'lowpass',
      'highpass',
      'highpass',
      'lowpass',
      'lowpass',
      'highpass',
      'highpass',
    ];
    butterworth.forEach((f, i) => {
      expect(f.type).toBe(types[i]);
      expect(f.frequency.initial).toBe(freqs[i]);
      expect(f.Q.initial).toBe(BUTTERWORTH_Q_DB);
    });
    expect(BUTTERWORTH_Q_DB).toBeCloseTo(-3.0103, 4);
    expect(t.ap4000.type).toBe('allpass');
    expect(t.ap4000.frequency.initial).toBe(4000);
    expect(t.ap4000.Q.initial).toBe(Math.SQRT1_2);

    // 3 biquads/section counts: 6 EQ + 8 crossover + 1 allpass
    expect(ctx.nodes.filter((n) => n.kind === 'biquad')).toHaveLength(15);
    expect(ctx.nodes.filter((n) => n.kind === 'compressor')).toHaveLength(4);
  });

  it('sets compressor and trim values from the params', () => {
    const params = resolveChainParams(applyPreset(settings(), 'night_whisper'));
    const { input, output } = build(params);
    const t = topology(input, output);
    t.comps.forEach((c, i) => {
      const p = params.levelerBands[i]!;
      expect(c.threshold.initial).toBe(p.thresholdDb);
      expect(c.knee.initial).toBe(p.kneeDb);
      expect(c.ratio.initial).toBe(p.ratio);
      expect(c.attack.initial).toBe(p.attackSec);
      expect(c.release.initial).toBe(p.releaseSec);
      expect(t.trims[i]!.gain.initial).toBeCloseTo(dbToGain(p.trimDb), 12);
    });
    expect(t.limiter.threshold.initial).toBe(-1);
    expect(t.limiter.knee.initial).toBe(0);
    expect(t.limiter.ratio.initial).toBe(20);
    expect(t.limiterTrim.gain.initial).toBeCloseTo(dbToGain(params.limiter.trimDb), 12);
    expect(t.boost.gain.initial).toBeCloseTo(dbToGain(1.5), 12);
  });

  it('uses setValueAtTime(currentTime) for initial values and never assigns .value', () => {
    const { ctx } = build(resolveChainParams(settings()));
    for (const p of ctx.allParams()) {
      for (const c of p.calls) {
        expect(c.kind).toBe('setValueAtTime');
        if (c.kind === 'setValueAtTime') expect(c.time).toBe(1.5);
      }
    }
  });

  it('is bypassed when inactive: masterDry 1, masterWet 0', () => {
    const { input, output } = build(resolveChainParams(settings()));
    const t = topology(input, output);
    expect(t.masterDry.gain.initial).toBe(1);
    expect(t.masterWet.gain.initial).toBe(0);
    expect(t.stereoPass.gain.initial).toBe(1);
    expect(t.monoPass.gain.initial).toBe(0);
    expect(t.levelerDry.gain.initial).toBe(1);
    expect(t.levelerWet.gain.initial).toBe(0);
  });

  it('is processed when active: masterDry 0, masterWet 1, and mono/leveler pairs follow', () => {
    const { input, output } = build(resolveChainParams(settings({ mono: true, leveler: true })));
    const t = topology(input, output);
    expect(t.masterDry.gain.initial).toBe(0);
    expect(t.masterWet.gain.initial).toBe(1);
    expect(t.stereoPass.gain.initial).toBe(0);
    expect(t.monoPass.gain.initial).toBe(1);
    expect(t.levelerDry.gain.initial).toBe(0);
    expect(t.levelerWet.gain.initial).toBe(1);
  });
});

describe('VoiceFxChain.update', () => {
  const changedCalls = (ctx: FakeContext) =>
    ctx
      .allParams()
      .filter((p) => p.calls.length > 0)
      .map((p) => p);

  it('does nothing for identical params', () => {
    const { ctx, chain } = build(resolveChainParams(settings({ mono: true })));
    ctx.clearCalls();
    chain.update(resolveChainParams(settings({ mono: true })));
    expect(changedCalls(ctx)).toHaveLength(0);
  });

  it('toggling mono moves both gains of the crossfade pair, with setTargetAtTime only', () => {
    const { ctx, chain, input, output } = build(resolveChainParams(settings({ boostDb: 3 })));
    const t = topology(input, output);
    ctx.clearCalls();
    ctx.currentTime = 4;
    chain.update(resolveChainParams(settings({ boostDb: 3, mono: true })));
    const touched = changedCalls(ctx);
    expect(touched).toEqual(expect.arrayContaining([t.stereoPass.gain, t.monoPass.gain]));
    expect(touched).toHaveLength(2);
    expect(t.stereoPass.gain.calls).toEqual([
      { kind: 'setTargetAtTime', value: 0, time: 4, tau: FX_SMOOTHING_SEC },
    ]);
    expect(t.monoPass.gain.calls).toEqual([
      { kind: 'setTargetAtTime', value: 1, time: 4, tau: FX_SMOOTHING_SEC },
    ]);
    expect(FX_SMOOTHING_SEC).toBe(0.02);
  });

  it('toggling the leveler moves both gains of its crossfade pair', () => {
    const { ctx, chain, input, output } = build(resolveChainParams(settings({ boostDb: 3 })));
    const t = topology(input, output);
    ctx.clearCalls();
    chain.update(resolveChainParams(settings({ boostDb: 3, leveler: true })));
    const touched = changedCalls(ctx);
    expect(touched).toHaveLength(2);
    expect(t.levelerDry.gain.calls).toMatchObject([
      { kind: 'setTargetAtTime', value: 0, tau: 0.02 },
    ]);
    expect(t.levelerWet.gain.calls).toMatchObject([
      { kind: 'setTargetAtTime', value: 1, tau: 0.02 },
    ]);
  });

  it('going from neutral to active moves masterDry and masterWet together', () => {
    const { ctx, chain, input, output } = build(resolveChainParams(settings()));
    const t = topology(input, output);
    ctx.clearCalls();
    chain.update(resolveChainParams(settings({ skipSilence: true })));
    expect(changedCalls(ctx)).toHaveLength(2);
    expect(t.masterDry.gain.calls).toMatchObject([{ kind: 'setTargetAtTime', value: 0 }]);
    expect(t.masterWet.gain.calls).toMatchObject([{ kind: 'setTargetAtTime', value: 1 }]);
  });

  it('a single EQ gain change touches only that gain (plus the master pair when it activates)', () => {
    const start = applyPreset(settings(), 'voice_clarity');
    const { ctx, chain, input, output } = build(resolveChainParams(start));
    const t = topology(input, output);
    ctx.clearCalls();
    chain.update(
      resolveChainParams({
        ...start,
        eqPreset: 'custom',
        customGainsDb: [-6.5, 0, -3, 2, 4, -1.5],
      }),
    );
    expect(changedCalls(ctx)).toEqual([t.eq[3]!.gain]);
    expect(t.eq[3]!.gain.calls).toEqual([
      { kind: 'setTargetAtTime', value: 2, time: 1.5, tau: 0.02 },
    ]);
  });

  it('a preset change moves compressor params, trims, boost and EQ without touching frequencies, Q or types', () => {
    const { ctx, chain, input, output } = build(
      resolveChainParams(applyPreset(settings(), 'commute')),
    );
    const t = topology(input, output);
    const typesBefore = ctx.nodes.map((n) => n.type);
    ctx.clearCalls();
    chain.update(resolveChainParams(applyPreset(settings(), 'night_whisper')));
    const touched = changedCalls(ctx);
    expect(touched).toContain(t.comps[1]!.threshold);
    expect(touched).toContain(t.comps[1]!.ratio);
    expect(touched).toContain(t.boost.gain);
    expect(touched).not.toContain(t.comps[1]!.attack);
    expect(touched).not.toContain(t.limiter.threshold);
    expect(touched).not.toContain(t.masterDry.gain);
    for (const n of ctx.nodes) {
      expect(n.frequency.calls).toEqual([]);
      expect(n.Q.calls).toEqual([]);
    }
    for (const p of touched)
      for (const c of p.calls) expect(c).toMatchObject({ kind: 'setTargetAtTime', tau: 0.02 });
    expect(ctx.nodes.map((n) => n.type)).toEqual(typesBefore);
  });

  it('exposes the current params', () => {
    const a = resolveChainParams(settings());
    const b = resolveChainParams(settings({ mono: true }));
    const { chain } = build(a);
    expect(chain.params).toBe(a);
    chain.update(b);
    expect(chain.params).toBe(b);
  });
});

describe('VoiceFxChain.dispose', () => {
  it('disconnects every node, and a second call is a no-op', () => {
    const { ctx, chain } = build(resolveChainParams(settings()));
    chain.dispose();
    for (const n of ctx.nodes) expect(n.disconnects).toBe(1);
    chain.dispose();
    for (const n of ctx.nodes) expect(n.disconnects).toBe(1);
  });

  it('ignores update after dispose', () => {
    const { ctx, chain } = build(resolveChainParams(settings()));
    chain.dispose();
    ctx.clearCalls();
    chain.update(resolveChainParams(settings({ mono: true })));
    expect(ctx.allParams().every((p) => p.calls.length === 0)).toBe(true);
  });
});
