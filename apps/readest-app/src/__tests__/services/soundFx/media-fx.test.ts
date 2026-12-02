// @vitest-environment node
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { resolveChainParams } from '@/services/soundFx/chainParams';
import {
  __resetMediaFxForTests,
  __setMediaFxFactoriesForTests,
  attachMediaElement,
  type FxAudioContextLike,
  type FxRateTarget,
  type FxSourceLike,
  type FxWorkletNodeLike,
  SKIP_SILENCE_RATE,
} from '@/services/soundFx/mediaFx';
import { DEFAULT_SOUND_SETTINGS, type SoundSettings } from '@/services/soundFx/settings';
import { getSoundSettings, setSoundSettings } from '@/services/soundFx/store';
import { VoiceFxChain } from '@/services/soundFx/VoiceFxChain';

class FakeParam {
  setValueAtTime = vi.fn();
  setTargetAtTime = vi.fn();
  value = 1;
}

class FakeNode {
  out: unknown[] = [];
  connect = vi.fn((dest: unknown) => {
    this.out.push(dest);
    return dest;
  });
  disconnect = vi.fn();
  channelCount = 2;
  channelCountMode = 'max';
  channelInterpretation = 'speakers';
  type = '';
  gain = new FakeParam();
  frequency = new FakeParam();
  Q = new FakeParam();
  threshold = new FakeParam();
  knee = new FakeParam();
  ratio = new FakeParam();
  attack = new FakeParam();
  release = new FakeParam();
}

class FakeContext {
  state: AudioContextState = 'suspended';
  resumeTo: AudioContextState = 'running';
  currentTime = 0;
  destination = new FakeNode();
  gains: FakeNode[] = [];
  sources: FakeSource[] = [];
  resume = vi.fn(async () => {
    this.state = this.resumeTo;
  });
  audioWorklet = { addModule: vi.fn(async (_url: string) => {}) };
  createGain = vi.fn(() => {
    const n = new FakeNode();
    this.gains.push(n);
    return n;
  });
  createBiquadFilter = vi.fn(() => new FakeNode());
  createDynamicsCompressor = vi.fn(() => new FakeNode());
  createMediaElementSource = vi.fn((_el: HTMLMediaElement) => {
    const s = new FakeSource();
    this.sources.push(s);
    return s;
  });
  asLike(): FxAudioContextLike {
    return this as unknown as FxAudioContextLike;
  }
}

class FakeSource {
  connect = vi.fn((dest: unknown) => dest);
  disconnect = vi.fn();
}

class FakeWorklet extends FakeNode {
  port = { onmessage: null as ((e: { data: unknown }) => void) | null, postMessage: vi.fn() };
  send(data: unknown) {
    this.port.onmessage?.({ data });
  }
}

interface Rig {
  ctx: FakeContext;
  worklets: FakeWorklet[];
  createContext: ReturnType<typeof vi.fn>;
  createWorkletNode: ReturnType<typeof vi.fn>;
}

function install(): Rig {
  const ctx = new FakeContext();
  const worklets: FakeWorklet[] = [];
  const createContext = vi.fn(() => ctx.asLike());
  const createWorkletNode = vi.fn((_c: FxAudioContextLike) => {
    const w = new FakeWorklet();
    worklets.push(w);
    return w as unknown as FxWorkletNodeLike;
  });
  __setMediaFxFactoriesForTests({ createContext, createWorkletNode });
  return { ctx, worklets, createContext, createWorkletNode };
}

const makeEl = (paused = true) => ({ paused }) as unknown as HTMLMediaElement;
const makeRate = () => {
  const setRateMultiplier = vi.fn<(multiplier: number) => void>();
  const target: FxRateTarget = { setRateMultiplier };
  return Object.assign(target, { setRateMultiplier });
};
const flush = () => new Promise<void>((r) => setTimeout(r, 0));
const settings = (over: Partial<SoundSettings> = {}): SoundSettings => ({
  ...getSoundSettings(),
  ...over,
});

let rig: Rig;

beforeEach(() => {
  setSoundSettings(DEFAULT_SOUND_SETTINGS);
  rig = install();
});

afterEach(() => {
  __resetMediaFxForTests();
  __setMediaFxFactoriesForTests(null);
  setSoundSettings(DEFAULT_SOUND_SETTINGS);
  vi.restoreAllMocks();
});

describe('attachMediaElement routing', () => {
  it('an element with corsSafe: false never creates a source, even with effects on', async () => {
    setSoundSettings(settings({ mono: true }));
    const h = attachMediaElement(makeEl(false), { corsSafe: false });
    await h.prepareToPlay();
    setSoundSettings(settings({ mono: true, boostDb: 3 }));
    await flush();
    expect(h.routed).toBe(false);
    expect(rig.ctx.createMediaElementSource).not.toHaveBeenCalled();
    expect(() => h.detach()).not.toThrow();
  });

  it('neutral settings create no source (and no context)', async () => {
    const h = attachMediaElement(makeEl(), { corsSafe: true });
    await h.prepareToPlay();
    expect(h.routed).toBe(false);
    expect(rig.ctx.createMediaElementSource).not.toHaveBeenCalled();
    expect(rig.createContext).not.toHaveBeenCalled();
  });

  it('routes exactly one source once the settings are active, even if prepareToPlay runs twice', async () => {
    const el = makeEl();
    const h = attachMediaElement(el, { corsSafe: true });
    setSoundSettings(settings({ mono: true }));
    await h.prepareToPlay();
    await h.prepareToPlay();
    expect(rig.ctx.createMediaElementSource).toHaveBeenCalledTimes(1);
    expect(rig.ctx.createMediaElementSource).toHaveBeenCalledWith(el);
    expect(rig.ctx.resume).toHaveBeenCalled();
    expect(h.routed).toBe(true);
    // the source feeds the chain, whose output reaches the destination
    const source = rig.ctx.sources[0]!;
    expect(source.connect).toHaveBeenCalledTimes(1);
    expect(rig.ctx.destination.out).toHaveLength(0);
    const chainInput = source.connect.mock.calls[0]![0];
    expect(rig.ctx.gains[0]).toBe(chainInput);
    expect(rig.ctx.gains[1]!.connect).toHaveBeenCalledWith(rig.ctx.destination);
  });

  it('creates one shared context for several elements', async () => {
    setSoundSettings(settings({ mono: true }));
    const a = attachMediaElement(makeEl(), { corsSafe: true });
    const b = attachMediaElement(makeEl(), { corsSafe: true });
    await a.prepareToPlay();
    await b.prepareToPlay();
    expect(rig.createContext).toHaveBeenCalledTimes(1);
    expect(rig.ctx.createMediaElementSource).toHaveBeenCalledTimes(2);
  });

  it("creates no source while the context reports 'suspended' after resume", async () => {
    rig.ctx.resumeTo = 'suspended';
    setSoundSettings(settings({ mono: true }));
    const h = attachMediaElement(makeEl(), { corsSafe: true });
    await h.prepareToPlay();
    expect(rig.ctx.resume).toHaveBeenCalled();
    expect(rig.ctx.createMediaElementSource).not.toHaveBeenCalled();
    expect(h.routed).toBe(false);

    rig.ctx.resumeTo = 'running';
    await h.prepareToPlay();
    expect(rig.ctx.createMediaElementSource).toHaveBeenCalledTimes(1);
    expect(h.routed).toBe(true);
  });

  it('settles within a second when resume never settles, and plays the element unrouted', async () => {
    // The spec keeps resume() pending while the context is not allowed to start; play() must not hang on it.
    vi.useFakeTimers();
    try {
      setSoundSettings(settings({ mono: true }));
      rig.ctx.resume.mockImplementation(() => new Promise<void>(() => {}));
      const h = attachMediaElement(makeEl(), { corsSafe: true });
      let settled = false;
      void h.prepareToPlay().then(() => {
        settled = true;
      });
      await vi.advanceTimersByTimeAsync(1000);
      expect(settled).toBe(true);
      expect(h.routed).toBe(false);
      expect(rig.ctx.createMediaElementSource).not.toHaveBeenCalled();
    } finally {
      vi.useRealTimers();
    }
  });

  it('swallows a failing resume and a failing createMediaElementSource, warning once', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    setSoundSettings(settings({ mono: true }));
    rig.ctx.resume.mockRejectedValueOnce(new Error('denied'));
    rig.ctx.state = 'running';
    rig.ctx.createMediaElementSource.mockImplementation(() => {
      throw new Error('already connected');
    });
    const a = attachMediaElement(makeEl(), { corsSafe: true });
    const b = attachMediaElement(makeEl(), { corsSafe: true });
    await expect(a.prepareToPlay()).resolves.toBeUndefined();
    await expect(b.prepareToPlay()).resolves.toBeUndefined();
    expect(a.routed).toBe(false);
    const messages = warn.mock.calls.map((c) => String(c[0]));
    expect(messages.every((m) => m.startsWith('[soundFx]'))).toBe(true);
    expect(messages.filter((m) => m.includes('routing failed'))).toHaveLength(1);
  });

  it('keeps a routed element routed, and reuses its source when it is attached again', async () => {
    setSoundSettings(settings({ mono: true }));
    const el = makeEl();
    const first = attachMediaElement(el, { corsSafe: true });
    await first.prepareToPlay();
    first.detach();
    // effects off again: the element was already hijacked, so it must still be routed to stay audible
    setSoundSettings(DEFAULT_SOUND_SETTINGS);
    const second = attachMediaElement(el, { corsSafe: true });
    await second.prepareToPlay();
    expect(rig.ctx.createMediaElementSource).toHaveBeenCalledTimes(1);
    expect(second.routed).toBe(true);
    expect(rig.ctx.sources[0]!.connect).toHaveBeenCalledTimes(2);
  });
});

describe('settings changes', () => {
  it('calls update on the chain', async () => {
    const update = vi.spyOn(VoiceFxChain.prototype, 'update');
    setSoundSettings(settings({ mono: true }));
    const h = attachMediaElement(makeEl(), { corsSafe: true });
    await h.prepareToPlay();
    update.mockClear();
    setSoundSettings(settings({ mono: true, boostDb: 6 }));
    expect(update).toHaveBeenCalledTimes(1);
    expect(update).toHaveBeenCalledWith(resolveChainParams(getSoundSettings()));
    expect(update.mock.calls[0]![0].boostGain).toBeCloseTo(10 ** (6 / 20), 10);
  });

  it('routes registered, playing elements when the settings become active', async () => {
    const playing = attachMediaElement(makeEl(false), { corsSafe: true });
    const paused = attachMediaElement(makeEl(true), { corsSafe: true });
    await flush();
    expect(rig.ctx.createMediaElementSource).not.toHaveBeenCalled();
    setSoundSettings(settings({ leveler: true }));
    await flush();
    expect(rig.ctx.createMediaElementSource).toHaveBeenCalledTimes(1);
    expect(playing.routed).toBe(true);
    expect(paused.routed).toBe(false);
  });

  it('does not route an element that is no longer registered', async () => {
    const h = attachMediaElement(makeEl(false), { corsSafe: true });
    h.detach();
    setSoundSettings(settings({ leveler: true }));
    await flush();
    expect(rig.ctx.createMediaElementSource).not.toHaveBeenCalled();
  });
});

describe('skip silence', () => {
  async function routedPair() {
    setSoundSettings(settings({ skipSilence: true }));
    const playingRate = makeRate();
    const pausedRate = makeRate();
    const unroutedRate = makeRate();
    const playing = attachMediaElement(makeEl(false), { corsSafe: true, rateTarget: playingRate });
    const paused = attachMediaElement(makeEl(true), { corsSafe: true, rateTarget: pausedRate });
    // never routed: corsSafe false makes it inert
    attachMediaElement(makeEl(false), { corsSafe: false, rateTarget: unroutedRate });
    await playing.prepareToPlay();
    await paused.prepareToPlay();
    await flush();
    return { playing, paused, playingRate, pausedRate, unroutedRate };
  }

  it('loads the worklet once and links a detector to the chain input', async () => {
    await routedPair();
    expect(rig.ctx.audioWorklet.addModule).toHaveBeenCalledTimes(1);
    expect(rig.ctx.audioWorklet.addModule).toHaveBeenCalledWith('/worklets/silence-gate.js');
    expect(rig.createWorkletNode).toHaveBeenCalledTimes(1);
    expect(rig.worklets).toHaveLength(1);
    const detector = rig.worklets[0]!;
    // chain.input -> detector, detector -> Gain(0) -> destination
    const chainInput = rig.ctx.gains[0]!;
    expect(chainInput.connect).toHaveBeenCalledWith(detector);
    const zero = detector.connect.mock.calls[0]![0] as FakeNode;
    expect(zero.gain.setValueAtTime).toHaveBeenCalledWith(0, 0);
    expect(zero.connect).toHaveBeenCalledWith(rig.ctx.destination);
  });

  it('does not load the worklet when no element is routed', async () => {
    setSoundSettings(settings({ skipSilence: true }));
    attachMediaElement(makeEl(false), { corsSafe: true });
    await flush();
    expect(rig.ctx.audioWorklet.addModule).not.toHaveBeenCalled();
  });

  it("a 'silence' message speeds up only playing, routed elements; 'sound' resets all routed ones", async () => {
    const { playingRate, pausedRate, unroutedRate } = await routedPair();
    const detector = rig.worklets[0]!;
    detector.send({ type: 'silence', time: 1 });
    expect(playingRate.setRateMultiplier).toHaveBeenCalledWith(SKIP_SILENCE_RATE);
    expect(SKIP_SILENCE_RATE).toBe(2);
    expect(pausedRate.setRateMultiplier).not.toHaveBeenCalled();
    expect(unroutedRate.setRateMultiplier).not.toHaveBeenCalled();

    detector.send({ type: 'sound', time: 2 });
    expect(playingRate.setRateMultiplier).toHaveBeenLastCalledWith(1);
    expect(pausedRate.setRateMultiplier).toHaveBeenLastCalledWith(1);
    expect(unroutedRate.setRateMultiplier).not.toHaveBeenCalled();
  });

  it('turning skip silence off resets the multiplier to 1', async () => {
    const { playingRate, pausedRate } = await routedPair();
    rig.worklets[0]!.send({ type: 'silence', time: 1 });
    expect(playingRate.setRateMultiplier).toHaveBeenLastCalledWith(2);
    setSoundSettings(settings({ skipSilence: false, mono: true }));
    await flush();
    expect(playingRate.setRateMultiplier).toHaveBeenLastCalledWith(1);
    expect(pausedRate.setRateMultiplier).toHaveBeenLastCalledWith(1);
    // the detector is unlinked and a late message is ignored
    expect(rig.ctx.gains[0]!.disconnect).toHaveBeenCalledWith(rig.worklets[0]);
    playingRate.setRateMultiplier.mockClear();
    rig.worklets[0]!.send({ type: 'silence', time: 5 });
    expect(playingRate.setRateMultiplier).not.toHaveBeenCalled();
  });

  it('logs once and leaves skip silence off when the worklet fails to load', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    rig.ctx.audioWorklet.addModule.mockRejectedValue(new Error('404'));
    const { playingRate } = await routedPair();
    setSoundSettings(settings({ skipSilence: true, boostDb: 1 }));
    await flush();
    expect(rig.createWorkletNode).not.toHaveBeenCalled();
    expect(rig.ctx.audioWorklet.addModule).toHaveBeenCalledTimes(1);
    expect(playingRate.setRateMultiplier).not.toHaveBeenCalledWith(2);
    expect(warn.mock.calls.filter((c) => String(c[0]).includes('silence detector'))).toHaveLength(
      1,
    );
  });
});

describe('detach', () => {
  it('disconnects the source and resets the multiplier', async () => {
    setSoundSettings(settings({ mono: true }));
    const rate = makeRate();
    const h = attachMediaElement(makeEl(false), { corsSafe: true, rateTarget: rate });
    await h.prepareToPlay();
    expect(h.routed).toBe(true);
    h.detach();
    expect(rig.ctx.sources[0]!.disconnect).toHaveBeenCalledTimes(1);
    expect(rate.setRateMultiplier).toHaveBeenLastCalledWith(1);
    expect(h.routed).toBe(false);
    h.detach();
    expect(rig.ctx.sources[0]!.disconnect).toHaveBeenCalledTimes(1);
  });

  it('does not touch the rate of an element that was never routed', () => {
    const rate = makeRate();
    const h = attachMediaElement(makeEl(), { corsSafe: true, rateTarget: rate });
    h.detach();
    expect(rate.setRateMultiplier).not.toHaveBeenCalled();
  });
});

describe('FxSourceLike', () => {
  it('is satisfied by a source with connect and disconnect', () => {
    const s: FxSourceLike = new FakeSource();
    expect(typeof s.disconnect).toBe('function');
  });
});
