import {
  type StalignAlignment,
  type StalignAudiobook,
  type StalignEpub,
  StalignFormatError,
  type StalignManifest,
} from './types';

export { StalignFormatError };

type Json = Record<string, unknown>;

const isObject = (v: unknown): v is Json =>
  typeof v === 'object' && v !== null && !Array.isArray(v);

export const stripBom = (text: string): string =>
  text.charCodeAt(0) === 0xfeff ? text.slice(1) : text;

const str = (o: Json, key: string): string | null =>
  typeof o[key] === 'string' ? (o[key] as string) : null;

const requireArray = (root: Json, key: string): unknown[] => {
  const value = root[key];
  if (!Array.isArray(value)) throw new StalignFormatError(`stalign manifest: missing "${key}"`);
  return value;
};

/**
 * Reads entries whose required fields are all strings; malformed entries are
 * skipped rather than failing the whole manifest.
 */
const pick = <T>(items: unknown[], read: (o: Json) => T | null): T[] => {
  const out: T[] = [];
  for (const item of items) {
    if (!isObject(item)) continue;
    const value = read(item);
    if (value) out.push(value);
  }
  return out;
};

export function parseStalignManifest(json: string): StalignManifest {
  let root: unknown;
  try {
    root = JSON.parse(stripBom(json));
  } catch (e) {
    throw new StalignFormatError(`stalign manifest: invalid JSON (${(e as Error).message})`);
  }
  if (!isObject(root)) throw new StalignFormatError('stalign manifest: not an object');
  if (root['version'] !== 1) {
    throw new StalignFormatError(
      `stalign manifest: unsupported version ${String(root['version'])}`,
    );
  }

  const epubs = pick<StalignEpub>(requireArray(root, 'epubs'), (o) => {
    const original = str(o, 'original');
    const marked = str(o, 'marked');
    return original !== null && marked !== null ? { original, marked } : null;
  });
  const audiobooks = pick<StalignAudiobook>(requireArray(root, 'audiobooks'), (o) => {
    const narrator = str(o, 'narrator');
    const path = str(o, 'path');
    return narrator !== null && path !== null
      ? { narrator, path, kind: str(o, 'kind') ?? 'single-file' }
      : null;
  });
  const alignments = pick<StalignAlignment>(requireArray(root, 'alignments'), (o) => {
    const originalEpub = str(o, 'originalEpub');
    const markedEpub = str(o, 'markedEpub');
    const narrator = str(o, 'narrator');
    const audioPath = str(o, 'audioPath');
    const syncFile = str(o, 'syncFile');
    if (
      originalEpub === null ||
      markedEpub === null ||
      narrator === null ||
      audioPath === null ||
      syncFile === null
    ) {
      return null;
    }
    return {
      originalEpub,
      markedEpub,
      narrator,
      audioPath,
      audioKind: str(o, 'audioKind') ?? 'single-file',
      syncFile,
    };
  });

  const manifest: StalignManifest = { version: 1, epubs, audiobooks, alignments };
  const bookFolder = str(root, 'bookFolder');
  const generatedAt = str(root, 'generatedAt');
  if (bookFolder !== null) manifest.bookFolder = bookFolder;
  if (generatedAt !== null) manifest.generatedAt = generatedAt;
  return manifest;
}

export const basename = (path: string): string => {
  const i = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
  return i >= 0 ? path.slice(i + 1) : path;
};

/**
 * Alignments whose original EPUB has the same file name: exact match first,
 * then NFC-normalized and case-insensitive. Manifest order is kept.
 */
export function alignmentsForEpub(m: StalignManifest, epubFileName: string): StalignAlignment[] {
  const name = basename(epubFileName);
  const exact = m.alignments.filter((a) => basename(a.originalEpub) === name);
  if (exact.length) return exact;
  const fold = (s: string) => s.normalize('NFC').toLowerCase();
  const folded = fold(name);
  return m.alignments.filter((a) => fold(basename(a.originalEpub)) === folded);
}

/** Conventional sync paths for a book folder without a manifest. */
export function fallbackSyncPaths(
  epubFileName: string,
  narrator: string,
): { markedEpub: string; syncFile: string } {
  const stem = basename(epubFileName).replace(/\.epub$/i, '');
  return {
    markedEpub: `Sync/${stem}.marked.epub`,
    syncFile: `Sync/${stem}__[${narrator}].gnp`,
  };
}
