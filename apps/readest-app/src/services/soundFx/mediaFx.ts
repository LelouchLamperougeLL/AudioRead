import { type ChainParams, resolveChainParams } from './chainParams';
import { getSoundSettings, subscribeSoundSettings } from './store';
import { type FxContext, VoiceFxChain } from './VoiceFxChain';

export interface FxRateTarget {
  setRateMultiplier(multiplier: number): void;
}

export interface MediaFxHandle {
  readonly routed: boolean;
  prepareToPlay(): Promise<void>;
  detach(): void;
}

export const SKIP_SILENCE_RATE = 2;

const SILENCE_GATE_MODULE_URL = '/worklets/silence-gate.js';
const SILENCE_GATE_PROCESSOR = 'silence-gate';
const SILENCE_THRESHOLD_DB = -45;
const MIN_SILENCE_SEC = 0.35;

/** The source node made by createMediaElementSource: all this module needs from it. */
export interface FxSourceLike {
  connect(destination: AudioNode): unknown;
  disconnect(): void;
}

/** The slice of AudioContext this module uses. A real AudioContext satisfies it. */
export interface FxAudioContextLike extends FxContext {
  readonly state: AudioContextState;
  readonly destination: AudioNode;
  readonly audioWorklet: { addModule(url: string): Promise<unknown> };
  resume(): Promise<unknown>;
  createMediaElementSource(el: HTMLMediaElement): FxSourceLike;
}

/** The slice of AudioWorkletNode this module uses. */
export type FxWorkletNodeLike = AudioNode & {
  readonly port: Pick<MessagePort, 'onmessage' | 'postMessage'>;
};

interface Factories {
  createContext?: () => FxAudioContextLike;
  createWorkletNode?: (ctx: FxAudioContextLike) => FxWorkletNodeLike;
}

interface Entry {
  el: HTMLMediaElement;
  corsSafe: boolean;
  rateTarget?: FxRateTarget;
  routed: boolean;
  source: FxSourceLike | null;
}

let factories: Factories | null = null;
let ctx: FxAudioContextLike | null = null;
let chain: VoiceFxChain | null = null;
let unsubscribe: (() => void) | null = null;
let wasActive = false;
let sources = new WeakMap<HTMLMediaElement, FxSourceLike>();
const entries = new Set<Entry>();

let detector: FxWorkletNodeLike | null = null;
let detectorLoad: Promise<FxWorkletNodeLike> | null = null;
let detectorLinked = false;
let workletFailed = false;

const warned = new Set<string>();

function warnOnce(kind: string, err?: unknown): void {
  if (warned.has(kind)) return;
  warned.add(kind);
  console.warn(`[soundFx] ${kind}`, err);
}

export function __setMediaFxFactoriesForTests(f: Factories | null): void {
  factories = f;
}

export function __resetMediaFxForTests(): void {
  unsubscribe?.();
  unsubscribe = null;
  chain?.dispose();
  chain = null;
  ctx = null;
  detector = null;
  detectorLoad = null;
  detectorLinked = false;
  workletFailed = false;
  wasActive = false;
  sources = new WeakMap();
  entries.clear();
  warned.clear();
}

function createDefaultContext(): FxAudioContextLike {
  return new AudioContext({ latencyHint: 'playback' });
}

function createDefaultWorkletNode(c: FxAudioContextLike): FxWorkletNodeLike {
  return new AudioWorkletNode(c as unknown as BaseAudioContext, SILENCE_GATE_PROCESSOR, {
    numberOfOutputs: 1,
    processorOptions: { thresholdDb: SILENCE_THRESHOLD_DB, minSilenceSec: MIN_SILENCE_SEC },
  });
}

/** Creates the shared context and chain on first need. Returns false when the platform has no Web Audio. */
function ensureContext(): boolean {
  if (ctx && chain) return true;
  try {
    ctx = (factories?.createContext ?? createDefaultContext)();
    chain = new VoiceFxChain(ctx, resolveChainParams(getSoundSettings()));
    chain.output.connect(ctx.destination);
    return true;
  } catch (err) {
    warnOnce('audio context unavailable', err);
    chain?.dispose();
    chain = null;
    ctx = null;
    return false;
  }
}

function currentParams(): ChainParams {
  return chain ? chain.params : resolveChainParams(getSoundSettings());
}

function isActive(): boolean {
  return currentParams().active;
}

/**
 * How long prepareToPlay waits for the context to start. The spec keeps resume() pending while the context is not
 * allowed to start, and play() must not hang on it: past this, the element plays without effects.
 */
export const FX_RESUME_TIMEOUT_MS = 500;

async function resumeContext(): Promise<void> {
  const c = ctx;
  if (!c) return;
  let timer: ReturnType<typeof setTimeout> | undefined;
  try {
    await Promise.race([
      c.resume(),
      new Promise<void>((resolve) => {
        timer = setTimeout(resolve, FX_RESUME_TIMEOUT_MS);
      }),
    ]);
  } catch (err) {
    warnOnce('audio context resume failed', err);
  } finally {
    if (timer !== undefined) clearTimeout(timer);
  }
}

/**
 * Routes the element through the chain when it is allowed to: CORS-safe, not routed yet, the context running, and
 * either effects on or the element already hijacked by an earlier route (it would be silent otherwise).
 */
function tryRoute(entry: Entry): void {
  try {
    if (!entry.corsSafe || entry.routed || !ctx || !chain) return;
    const existing = sources.get(entry.el) ?? null;
    if (!existing && !isActive()) return;
    if (ctx.state !== 'running') return;
    // A second createMediaElementSource on one element throws, so a source is made once and reused.
    const source = existing ?? ctx.createMediaElementSource(entry.el);
    sources.set(entry.el, source);
    source.connect(chain.input);
    entry.source = source;
    entry.routed = true;
    void syncSkipSilence();
  } catch (err) {
    warnOnce('routing failed', err);
  }
}

function wantsRoute(entry: Entry): boolean {
  return entry.corsSafe && !entry.routed && (isActive() || sources.has(entry.el));
}

async function prepareEntry(entry: Entry): Promise<void> {
  try {
    if (!entry.corsSafe || !entries.has(entry)) return;
    if (isActive() || entry.routed || sources.has(entry.el)) {
      if (!ensureContext()) return;
      await resumeContext();
    }
    if (entries.has(entry) && wantsRoute(entry)) tryRoute(entry);
  } catch (err) {
    warnOnce('prepare failed', err);
  }
}

function routedEntries(): Entry[] {
  return [...entries].filter((e) => e.routed);
}

function setRates(targets: Entry[], multiplier: number): void {
  for (const e of targets) {
    try {
      e.rateTarget?.setRateMultiplier(multiplier);
    } catch (err) {
      warnOnce('rate change failed', err);
    }
  }
}

function onDetectorMessage(ev: MessageEvent): void {
  const data: unknown = ev.data;
  const type =
    typeof data === 'object' && data !== null ? (data as { type?: unknown }).type : undefined;
  if (type === 'silence') {
    if (!chain?.params.skipSilence) return;
    setRates(
      routedEntries().filter((e) => !e.el.paused),
      SKIP_SILENCE_RATE,
    );
  } else if (type === 'sound') {
    setRates(routedEntries(), 1);
  }
}

async function loadDetector(c: FxAudioContextLike): Promise<FxWorkletNodeLike> {
  await c.audioWorklet.addModule(SILENCE_GATE_MODULE_URL);
  const node = (factories?.createWorkletNode ?? createDefaultWorkletNode)(c);
  node.port.onmessage = onDetectorMessage;
  // The zero-gain branch keeps the node pulled by the graph.
  const zero = c.createGain();
  zero.gain.setValueAtTime(0, c.currentTime);
  node.connect(zero);
  zero.connect(c.destination);
  return node;
}

function unlinkDetector(): void {
  if (!detectorLinked || !detector || !chain) return;
  detectorLinked = false;
  try {
    chain.input.disconnect(detector);
  } catch {
    // already disconnected
  }
}

/** Starts or stops the silence detector to match the settings and the routed elements. */
async function syncSkipSilence(): Promise<void> {
  try {
    const want = () => !!chain?.params.skipSilence && routedEntries().length > 0;
    if (!want()) {
      unlinkDetector();
      setRates(routedEntries(), 1);
      return;
    }
    if (workletFailed || !ctx || !chain) return;
    if (!detector) {
      const c = ctx;
      detectorLoad ??= loadDetector(c);
      try {
        detector = await detectorLoad;
      } catch (err) {
        workletFailed = true;
        detectorLoad = null;
        warnOnce('silence detector failed to load', err);
        return;
      }
    }
    // The settings may have changed while the module loaded.
    if (!want()) {
      unlinkDetector();
      setRates(routedEntries(), 1);
      return;
    }
    if (!detectorLinked && chain) {
      chain.input.connect(detector);
      detectorLinked = true;
      detector.port.postMessage({ reset: true });
    }
  } catch (err) {
    warnOnce('skip silence failed', err);
  }
}

async function routePlayingEntries(): Promise<void> {
  for (const entry of [...entries]) {
    if (entry.corsSafe && !entry.routed && !entry.el.paused) await prepareEntry(entry);
  }
}

function onSettingsChanged(): void {
  try {
    const params = resolveChainParams(getSoundSettings());
    chain?.update(params);
    const becameActive = params.active && !wasActive;
    wasActive = params.active;
    if (becameActive) void routePlayingEntries();
    void syncSkipSilence();
  } catch (err) {
    warnOnce('settings update failed', err);
  }
}

function inertHandle(): MediaFxHandle {
  return {
    routed: false,
    prepareToPlay: () => Promise.resolve(),
    detach: () => {},
  };
}

export function attachMediaElement(
  el: HTMLMediaElement,
  opts: { corsSafe: boolean; rateTarget?: FxRateTarget },
): MediaFxHandle {
  try {
    if (!opts.corsSafe) return inertHandle();

    if (!unsubscribe) {
      wasActive = resolveChainParams(getSoundSettings()).active;
      unsubscribe = subscribeSoundSettings(onSettingsChanged);
    }

    const entry: Entry = {
      el,
      corsSafe: true,
      rateTarget: opts.rateTarget,
      routed: false,
      source: null,
    };
    entries.add(entry);

    return {
      get routed() {
        return entry.routed;
      },
      prepareToPlay: () => prepareEntry(entry),
      detach: () => {
        try {
          if (!entries.delete(entry)) return;
          if (!entry.routed) return;
          entry.routed = false;
          try {
            entry.source?.disconnect();
          } catch {
            // already disconnected
          }
          entry.rateTarget?.setRateMultiplier(1);
          void syncSkipSilence();
        } catch (err) {
          warnOnce('detach failed', err);
        }
      },
    };
  } catch (err) {
    warnOnce('attach failed', err);
    return inertHandle();
  }
}
