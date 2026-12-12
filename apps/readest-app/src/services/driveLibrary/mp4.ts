/**
 * MP4/M4B reading over HTTP byte ranges: Nero `chpl` chapters, `covr` cover art and
 * the `mvhd` duration. Ported from AudioRead 1.x Mp4ChapterParser,
 * Mp4CoverArtExtractor and CoverArtUtils (mvhd is new).
 */
import { toChapters } from './chapterTxt';
import type { ByteRangeReader, DriveChapter } from './types';

const MAX_BOX_STEPS = 128;
const MAX_CHPL_BYTES = 512 * 1024;
const MAX_COVR_BYTES = 8 * 1024 * 1024;

export interface Mp4Box {
  payloadOffset: number;
  endOffset: number;
}

const view = (bytes: Uint8Array) => new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);

/** Finds the first box of `type` among the siblings in [start, end); pass Infinity at top level. */
export const findChildBox = async (
  reader: ByteRangeReader,
  start: number,
  end: number,
  type: string,
): Promise<Mp4Box | null> => {
  let pos = start;
  for (let steps = 0; pos + 8 <= end && steps < MAX_BOX_STEPS; steps++) {
    const header = await reader(pos, 16);
    if (header.length < 8) return null;
    const size32 = view(header).getUint32(0);
    const boxType = String.fromCharCode(header[4]!, header[5]!, header[6]!, header[7]!);
    let headerLen = 8;
    let size = size32;
    if (size32 === 0) {
      if (end === Number.POSITIVE_INFINITY) return null;
      size = end - pos;
    } else if (size32 === 1) {
      if (header.length < 16) return null;
      headerLen = 16;
      size = Number(view(header).getBigUint64(8));
    }
    if (size < headerLen) return null;
    if (boxType === type) return { payloadOffset: pos + headerLen, endOffset: pos + size };
    pos += size;
  }
  return null;
};

const findPath = async (reader: ByteRangeReader, path: string[]): Promise<Mp4Box | null> => {
  let box: Mp4Box | null = { payloadOffset: 0, endOffset: Number.POSITIVE_INFINITY };
  for (const type of path) {
    if (!box) return null;
    box = await findChildBox(reader, box.payloadOffset, box.endOffset, type);
  }
  return box;
};

const parseChplPayload = (bytes: Uint8Array, totalDurationMs: number): DriveChapter[] => {
  if (bytes.length < 6) return [];
  const data = view(bytes);
  let pos = 4;
  if (bytes[0]! >= 1) {
    if (bytes.length < 9) return [];
    pos += 4;
  }
  const count = bytes[pos]!;
  pos += 1;
  const decoder = new TextDecoder();
  const entries: [number, string][] = [];
  for (let i = 0; i < count && pos + 9 <= bytes.length; i++) {
    const ticks = data.getBigInt64(pos);
    const titleLen = bytes[pos + 8]!;
    pos += 9;
    if (pos + titleLen > bytes.length) break;
    let title = decoder.decode(bytes.subarray(pos, pos + titleLen));
    while (title.endsWith('\0')) title = title.slice(0, -1);
    title = title.trim();
    pos += titleLen;
    if (title) entries.push([Math.max(0, Number(ticks / 10_000n)), title]);
  }
  return toChapters(entries, totalDurationMs);
};

/** Nero chapters from moov > udta > chpl; [] when absent or out of bounds. */
export const parseChplChapters = async (
  reader: ByteRangeReader,
  totalDurationMs = 0,
): Promise<DriveChapter[]> => {
  const chpl = await findPath(reader, ['moov', 'udta', 'chpl']);
  if (!chpl) return [];
  const payloadLen = chpl.endOffset - chpl.payloadOffset;
  if (payloadLen <= 5 || payloadLen > MAX_CHPL_BYTES) return [];
  return parseChplPayload(await reader(chpl.payloadOffset, payloadLen), totalDurationMs);
};

/** Duration in milliseconds from moov > mvhd; null when missing or the timescale is 0. */
export const readMp4Duration = async (reader: ByteRangeReader): Promise<number | null> => {
  const mvhd = await findPath(reader, ['moov', 'mvhd']);
  if (!mvhd) return null;
  const bytes = await reader(mvhd.payloadOffset, 32);
  const version1 = bytes[0] === 1;
  if (bytes.length < (version1 ? 32 : 20)) return null;
  const data = view(bytes);
  const timescale = data.getUint32(version1 ? 20 : 12);
  const duration = version1 ? Number(data.getBigUint64(24)) : data.getUint32(16);
  return timescale ? Math.round((duration * 1000) / timescale) : null;
};

export const looksLikeValidImage = (bytes: Uint8Array | null | undefined): boolean => {
  if (!bytes || bytes.length < 12) return false;
  const at = (offset: number, sig: number[]) => sig.every((b, i) => bytes[offset + i] === b);
  return (
    at(0, [0xff, 0xd8, 0xff]) ||
    at(0, [0x89, 0x50, 0x4e, 0x47]) ||
    (at(0, [0x52, 0x49, 0x46, 0x46]) && at(8, [0x57, 0x45, 0x42, 0x50]))
  );
};

/** Embedded cover from moov > (udta >) meta > ilst > covr > data; null when absent or invalid. */
export const extractCoverArt = async (reader: ByteRangeReader): Promise<Uint8Array | null> => {
  const moov = await findPath(reader, ['moov']);
  if (!moov) return null;
  const udta = await findChildBox(reader, moov.payloadOffset, moov.endOffset, 'udta');
  const meta =
    (udta && (await findChildBox(reader, udta.payloadOffset, udta.endOffset, 'meta'))) ||
    (await findChildBox(reader, moov.payloadOffset, moov.endOffset, 'meta'));
  if (!meta) return null;
  // `meta` is a FullBox: 4 bytes of version + flags precede its children.
  const childrenStart = meta.payloadOffset + 4;
  if (childrenStart >= meta.endOffset) return null;
  let box: Mp4Box | null = { payloadOffset: childrenStart, endOffset: meta.endOffset };
  for (const type of ['ilst', 'covr', 'data']) {
    if (!box) return null;
    box = await findChildBox(reader, box.payloadOffset, box.endOffset, type);
  }
  if (!box) return null;
  // `data` payload: 4-byte type indicator + 4-byte locale, then the image.
  const imageStart = box.payloadOffset + 8;
  const imageLen = box.endOffset - imageStart;
  if (imageLen < 12 || imageLen > MAX_COVR_BYTES) return null;
  const bytes = await reader(imageStart, imageLen);
  return looksLikeValidImage(bytes) ? bytes : null;
};

/** Asks Google's thumbnail servers for a `sizePx` image instead of the small default crop. */
export const upgradeDriveThumbnailUrl = (
  url: string | null | undefined,
  sizePx = 1200,
): string | null => {
  if (!url?.trim()) return null;
  const trimmed = url.trim();
  const lower = trimmed.toLowerCase();
  if (!lower.startsWith('http')) return trimmed;
  if (lower.includes('googleusercontent.com') || lower.includes('ggpht.com')) {
    const replaced = trimmed.replace(/=([swh]\d+[^/?#\s]*)$/, `=s${sizePx}`);
    if (replaced !== trimmed) return replaced;
  }
  if (lower.includes('sz=')) return trimmed.replace(/([?&]sz=)[wh]\d+[^&]*/g, `$1w${sizePx}`);
  return trimmed;
};
