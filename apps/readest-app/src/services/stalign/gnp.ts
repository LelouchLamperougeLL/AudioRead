import { configureZip } from '@/utils/zip';
import { basename, stripBom } from './manifest';
import { type GnpClip, StalignFormatError } from './types';

interface GuidedNode {
  role?: unknown;
  textref?: unknown;
  audioref?: unknown;
  children?: unknown;
}

const isObject = (v: unknown): v is Record<string, unknown> =>
  typeof v === 'object' && v !== null && !Array.isArray(v);

const decode = (s: string): string => {
  try {
    return decodeURIComponent(s);
  } catch {
    return s;
  }
};

const roundMs = (seconds: number) => Math.round(seconds * 1000) / 1000;

/** Parses a media-fragment time: seconds, `npt:` seconds, or `[hh:]mm:ss(.fff)`. */
export function parseClockTime(raw: string): number | null {
  const value = raw.trim().replace(/^npt:/, '');
  if (value === '') return null;
  let seconds: number;
  if (/^\d+(\.\d+)?$|^\.\d+$/.test(value)) {
    seconds = Number(value);
  } else {
    const m = /^(?:(\d+):)?(\d{1,2}):(\d{1,2}(?:\.\d+)?)$/.exec(value);
    if (!m) return null;
    const minutes = Number(m[2]);
    const secondsPart = Number(m[3]);
    // In the hh:mm:ss form the lower fields are digits of a clock, not totals.
    if (m[1] !== undefined && (minutes >= 60 || secondsPart >= 60)) return null;
    seconds = (m[1] ? Number(m[1]) : 0) * 3600 + minutes * 60 + secondsPart;
  }
  return Number.isFinite(seconds) ? seconds : null;
}

/** Reads `t=begin,end` from a fragment such as `t=0,9.92` or `t=npt:1:02,1:05&x=y`. */
const parseTimeFragment = (fragment: string): [number, number] | null => {
  for (const part of fragment.split('&')) {
    if (!part.startsWith('t=')) continue;
    const [b = '', e = ''] = part.slice(2).split(',');
    const begin = b.trim() === '' || b.trim() === 'npt:' ? 0 : parseClockTime(b);
    const end = parseClockTime(e);
    if (begin === null || end === null) return null;
    return [begin, end];
  }
  return null;
};

const clipOf = (node: GuidedNode): GnpClip | null => {
  if (typeof node.textref !== 'string' || typeof node.audioref !== 'string') return null;
  const textHash = node.textref.indexOf('#');
  const audioHash = node.audioref.indexOf('#');
  if (textHash < 0 || audioHash < 0) return null;
  const id = decode(node.textref.slice(textHash + 1));
  if (!id) return null;
  const time = parseTimeFragment(node.audioref.slice(audioHash + 1));
  if (!time) return null;
  const begin = roundMs(time[0]);
  const end = roundMs(time[1]);
  if (!(end > begin)) return null;
  const href = decode(node.textref.slice(0, textHash));
  const audio = decode(basename(node.audioref.slice(0, audioHash)));
  if (!href || !audio) return null;
  const roles = Array.isArray(node.role) ? node.role : [];
  return {
    href,
    id,
    audio,
    begin,
    end,
    matched: !roles.includes('storyteller:audio-only'),
  };
};

/** Levels of a guided tree that are read; deeper nodes are skipped. */
const MAX_DEPTH = 256;
/** Largest entry of a `.gnp` that is inflated, in bytes. */
const MAX_GND_BYTES = 32 * 1024 * 1024;

const walk = (root: unknown, out: GnpClip[]) => {
  if (!Array.isArray(root)) return;
  // Explicit stack, so a hostile tree cannot overflow the call stack.
  const stack: Array<{ node: unknown; depth: number }> = [];
  const pushAll = (nodes: unknown[], depth: number) => {
    for (let i = nodes.length - 1; i >= 0; i--) stack.push({ node: nodes[i], depth });
  };
  pushAll(root, 1);
  for (let item = stack.pop(); item; item = stack.pop()) {
    const { node, depth } = item;
    if (!isObject(node)) continue;
    const clip = clipOf(node);
    if (clip) out.push(clip);
    const children = node['children'];
    if (depth < MAX_DEPTH && Array.isArray(children)) pushAll(children, depth + 1);
  }
};

const asFormatError = (e: unknown): StalignFormatError =>
  e instanceof StalignFormatError
    ? e
    : new StalignFormatError(
        `gnp: not a readable archive (${e instanceof Error ? e.message : 'unknown error'})`,
      );

const parseJson = (text: string): unknown => {
  try {
    return JSON.parse(stripBom(text));
  } catch {
    return null;
  }
};

/**
 * Reads every timed clip of a Readium guided-navigation (`.gnp`) archive:
 * docs in `readingOrder` first, then unlisted `GND/` docs sorted by name.
 */
export async function parseGnp(bytes: Uint8Array): Promise<GnpClip[]> {
  await configureZip();
  const { ZipReader, Uint8ArrayReader, TextWriter } = await import('@zip.js/zip.js');
  const reader = new ZipReader(new Uint8ArrayReader(bytes));
  try {
    const entries = await reader.getEntries();
    const byName = new Map(entries.filter((e) => !e.directory).map((e) => [e.filename, e]));
    const readText = async (name: string): Promise<string | null> => {
      const entry = byName.get(name);
      if (!entry || entry.directory) return null;
      if (entry.uncompressedSize > MAX_GND_BYTES) {
        throw new StalignFormatError(
          `gnp: entry "${name}" is too large (${entry.uncompressedSize} bytes)`,
        );
      }
      return entry.getData(new TextWriter());
    };

    const manifestText = await readText('manifest.json');
    if (manifestText === null) throw new StalignFormatError('gnp: no manifest.json entry');
    const manifest = parseJson(manifestText);

    const order: string[] = [];
    const seen = new Set<string>();
    const readingOrder = isObject(manifest) ? manifest['readingOrder'] : null;
    if (Array.isArray(readingOrder)) {
      for (const item of readingOrder) {
        if (!isObject(item) || typeof item['href'] !== 'string') continue;
        const href = item['href'].split('#')[0]!.replace(/^\.?\//, '');
        const name = byName.has(href) ? href : decode(href);
        if (!seen.has(name)) {
          seen.add(name);
          order.push(name);
        }
      }
    }
    const unlisted = [...byName.keys()]
      .filter((n) => n.startsWith('GND/') && n.toLowerCase().endsWith('.json') && !seen.has(n))
      .sort();
    order.push(...unlisted);

    const clips: GnpClip[] = [];
    for (const name of order) {
      const text = await readText(name);
      if (text === null) continue;
      const doc = parseJson(text);
      if (isObject(doc)) walk(doc['guided'], clips);
    }
    return clips;
  } catch (e) {
    throw asFormatError(e);
  } finally {
    await reader.close().catch(() => undefined);
  }
}
