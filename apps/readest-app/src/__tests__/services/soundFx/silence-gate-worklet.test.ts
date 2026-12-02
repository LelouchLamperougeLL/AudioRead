// @vitest-environment node
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const SAMPLE_RATE = 48000;
const FRAMES = 128;
const QUANTUM_SEC = FRAMES / SAMPLE_RATE; // 2.667 ms
const MIN_SILENCE_SEC = 0.35;
// First quantum whose accumulated quiet time reaches 0.35 s.
const QUANTA_TO_SILENCE = Math.ceil(MIN_SILENCE_SEC / QUANTUM_SEC - 1e-9);

interface Posted {
  type: string;
  time: number;
}

interface Processor {
  port: {
    postMessage: ReturnType<typeof vi.fn>;
    onmessage: ((e: { data: unknown }) => void) | null;
  };
  process(inputs: Float32Array[][]): boolean;
}

type ProcessorCtor = new (options?: { processorOptions?: Record<string, unknown> }) => Processor;

const g = globalThis as unknown as Record<string, unknown>;
const GLOBAL_KEYS = ['registerProcessor', 'AudioWorkletProcessor', 'sampleRate', 'currentTime'];

let Captured: ProcessorCtor | null = null;
let registeredName = '';
let clock = 0;

function load(): ProcessorCtor {
  const src = readFileSync(
    resolve(__dirname, '../../../../public/worklets/silence-gate.js'),
    'utf8',
  );
  new Function(src)();
  if (!Captured) throw new Error('processor was not registered');
  return Captured;
}

function sine(amplitude: number): Float32Array[] {
  const make = () => {
    const a = new Float32Array(FRAMES);
    for (let i = 0; i < FRAMES; i++)
      a[i] = amplitude * Math.sin((2 * Math.PI * 440 * i) / SAMPLE_RATE);
    return a;
  };
  return [make(), make()];
}

const zeros = (): Float32Array[] => [new Float32Array(FRAMES), new Float32Array(FRAMES)];

/** Feeds n quanta, advancing the clock, and returns the messages posted during them. */
function feed(p: Processor, n: number, block: () => Float32Array[]): Posted[] {
  const before = p.port.postMessage.mock.calls.length;
  for (let i = 0; i < n; i++) {
    clock += QUANTUM_SEC;
    g['currentTime'] = clock;
    expect(p.process([block()])).toBe(true);
  }
  return p.port.postMessage.mock.calls.slice(before).map((c) => c[0] as Posted);
}

beforeEach(() => {
  Captured = null;
  registeredName = '';
  clock = 0;
  g['sampleRate'] = SAMPLE_RATE;
  g['currentTime'] = 0;
  g['AudioWorkletProcessor'] = class {
    port = { postMessage: vi.fn(), onmessage: null as ((e: { data: unknown }) => void) | null };
  };
  g['registerProcessor'] = (name: string, ctor: ProcessorCtor) => {
    registeredName = name;
    Captured = ctor;
  };
});

afterEach(() => {
  for (const k of GLOBAL_KEYS) delete g[k];
});

describe('silence-gate worklet', () => {
  it("registers itself as 'silence-gate'", () => {
    load();
    expect(registeredName).toBe('silence-gate');
  });

  it('posts nothing for speech', () => {
    const p = new (load())();
    expect(feed(p, 1000, () => sine(0.1))).toEqual([]);
  });

  it('posts exactly one silence at the first quantum where quietSec >= 0.35, for zeros', () => {
    const p = new (load())();
    expect(feed(p, QUANTA_TO_SILENCE - 1, zeros)).toEqual([]);
    const posted = feed(p, 1, zeros);
    expect(posted).toHaveLength(1);
    expect(posted[0]).toEqual({ type: 'silence', time: clock });
    expect(feed(p, 500, zeros)).toEqual([]);
  });

  it('treats amplitude 0.001 (about -63 dBFS) as silence', () => {
    const p = new (load())();
    expect(feed(p, QUANTA_TO_SILENCE - 1, () => sine(0.001))).toEqual([]);
    expect(feed(p, 1, () => sine(0.001))).toEqual([{ type: 'silence', time: clock }]);
  });

  it('posts exactly one sound at the next loud quantum, then nothing', () => {
    const p = new (load())();
    feed(p, QUANTA_TO_SILENCE, zeros);
    const posted = feed(p, 1, () => sine(0.1));
    expect(posted).toEqual([{ type: 'sound', time: clock }]);
    expect(feed(p, 200, () => sine(0.1))).toEqual([]);
  });

  it('can silence again after sound', () => {
    const p = new (load())();
    feed(p, QUANTA_TO_SILENCE, zeros);
    feed(p, 1, () => sine(0.1));
    const posted = feed(p, QUANTA_TO_SILENCE, zeros);
    expect(posted).toEqual([{ type: 'silence', time: clock }]);
  });

  it('ignores quiet dips shorter than 0.35 s', () => {
    const p = new (load())();
    for (let i = 0; i < 5; i++) {
      expect(feed(p, QUANTA_TO_SILENCE - 1, zeros)).toEqual([]);
      expect(feed(p, 3, () => sine(0.1))).toEqual([]);
    }
  });

  it('a port message { thresholdDb: -70 } makes amplitude 0.001 count as sound', () => {
    const p = new (load())();
    p.port.onmessage?.({ data: { thresholdDb: -70 } });
    expect(feed(p, QUANTA_TO_SILENCE * 3, () => sine(0.001))).toEqual([]);
    // truly silent input still triggers
    expect(feed(p, QUANTA_TO_SILENCE, zeros)).toHaveLength(1);
  });

  it('honours processorOptions and minSilenceSec messages', () => {
    const p = new (load())({ processorOptions: { thresholdDb: -30, minSilenceSec: 0.1 } });
    const quanta = Math.ceil(0.1 / QUANTUM_SEC - 1e-9);
    expect(feed(p, quanta - 1, () => sine(0.01))).toEqual([]);
    expect(feed(p, 1, () => sine(0.01))).toHaveLength(1);

    const q = new (load())();
    q.port.onmessage?.({ data: { minSilenceSec: 0.1 } });
    expect(feed(q, quanta, zeros)).toHaveLength(1);
  });

  it('{ reset: true } clears a pending quiet streak without posting', () => {
    const p = new (load())();
    feed(p, QUANTA_TO_SILENCE - 1, zeros);
    p.port.onmessage?.({ data: { reset: true } });
    expect(p.port.postMessage).not.toHaveBeenCalled();
    expect(feed(p, QUANTA_TO_SILENCE - 1, zeros)).toEqual([]);
    expect(feed(p, 1, zeros)).toHaveLength(1);
  });

  it('{ reset: true } clears the skipping state, so the next loud quantum posts nothing', () => {
    const p = new (load())();
    feed(p, QUANTA_TO_SILENCE, zeros);
    p.port.postMessage.mockClear();
    p.port.onmessage?.({ data: { reset: true } });
    expect(p.port.postMessage).not.toHaveBeenCalled();
    expect(feed(p, 5, () => sine(0.1))).toEqual([]);
  });

  it('returns true for empty input', () => {
    const p = new (load())();
    expect(p.process([])).toBe(true);
    expect(p.process([[]])).toBe(true);
    expect(p.port.postMessage).not.toHaveBeenCalled();
  });

  it('never writes its outputs', () => {
    const p = new (load())();
    const out = zeros();
    (p.process as (i: Float32Array[][], o: Float32Array[][]) => boolean)([sine(0.1)], [out]);
    expect(out.every((c) => c.every((v) => v === 0))).toBe(true);
  });
});
