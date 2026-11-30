import type { DriveAudioChapter } from './types';

/**
 * Byte-range HTTP reader returning bytes `[offset, offset + length)`.
 * Implementations may return fewer bytes at EOF.
 */
export type ByteRangeReader = (offset: number, length: number) => Promise<Uint8Array>;

interface BoxLocation {
  type: string;
  payloadOffset: number;
  endOffset: number;
}

export interface ParsedMp4Metadata {
  durationSec: number;
  chapters: DriveAudioChapter[];
}

const MAX_BOX_STEPS = 256;
const MAX_CHPL_BYTES = 512 * 1024;
const MAX_SUBBOX_BYTES = 2 * 1024 * 1024;
const HEADER_PROBE_SIZE = 16;

const readUint32BE = (buf: Uint8Array, off: number): number =>
  ((buf[off]! << 24) | (buf[off + 1]! << 16) | (buf[off + 2]! << 8) | buf[off + 3]!) >>> 0;

const readUint64BE = (buf: Uint8Array, off: number): number => {
  const hi = readUint32BE(buf, off);
  const lo = readUint32BE(buf, off + 4);
  return hi * 0x1_0000_0000 + lo;
};

const readBoxType = (buf: Uint8Array, off: number): string =>
  String.fromCharCode(buf[off]!, buf[off + 1]!, buf[off + 2]!, buf[off + 3]!);

const utf8Decode = (bytes: Uint8Array): string =>
  new TextDecoder('utf-8', { fatal: false }).decode(bytes);

const findChildBox = async (
  reader: ByteRangeReader,
  startOffset: number,
  endOffset: number,
  targetType: string,
): Promise<BoxLocation | null> => {
  let cursor = startOffset;
  let steps = 0;

  while (cursor + 8 <= endOffset && steps < MAX_BOX_STEPS) {
    steps += 1;
    const hdr = await reader(cursor, HEADER_PROBE_SIZE);
    if (hdr.length < 8) break;

    const size32 = readUint32BE(hdr, 0);
    const type = readBoxType(hdr, 4);

    let boxEnd: number;
    let payloadStart: number;

    if (size32 === 1) {
      if (hdr.length < 16) break;
      const size64 = readUint64BE(hdr, 8);
      if (size64 < 16) break;
      boxEnd = cursor + size64;
      payloadStart = cursor + 16;
    } else if (size32 === 0) {
      boxEnd = endOffset;
      payloadStart = cursor + 8;
    } else {
      if (size32 < 8) break;
      boxEnd = cursor + size32;
      payloadStart = cursor + 8;
    }

    if (boxEnd > endOffset && endOffset !== Number.MAX_SAFE_INTEGER) {
      boxEnd = endOffset;
    }
    if (boxEnd <= cursor) break;

    if (type === targetType) {
      return { type, payloadOffset: payloadStart, endOffset: boxEnd };
    }

    cursor = boxEnd;
  }

  return null;
};

const parseMvhdDurationSec = (bytes: Uint8Array): number => {
  if (bytes.length < 20) return 0;
  const version = bytes[0]!;
  if (version === 1) {
    if (bytes.length < 32) return 0;
    const timescale = readUint32BE(bytes, 20);
    const duration = readUint64BE(bytes, 24);
    return timescale > 0 ? duration / timescale : 0;
  }
  const timescale = readUint32BE(bytes, 12);
  const duration = readUint32BE(bytes, 16);
  return timescale > 0 ? duration / timescale : 0;
};

/** Parse a raw Nero `chpl` box payload into sorted chapters. */
export const parseChplPayload = (bytes: Uint8Array, totalDurationSec = 0): DriveAudioChapter[] => {
  if (bytes.length < 6) return [];
  const version = bytes[0]!;
  let pos = 4; // version(1) + flags(3)
  if (version >= 1) {
    if (bytes.length < 9) return [];
    pos += 4; // 4-byte reserved in Nero v1
  }
  const count = bytes[pos]!;
  pos += 1;

  const entries: Array<{ startSec: number; title: string }> = [];
  for (let i = 0; i < count; i += 1) {
    if (pos + 9 > bytes.length) break;
    const ticks100Ns = readUint64BE(bytes, pos);
    pos += 8;
    const titleLen = bytes[pos]!;
    pos += 1;
    if (pos + titleLen > bytes.length) break;
    const title = utf8Decode(bytes.subarray(pos, pos + titleLen))
      .replace(/\0+$/g, '')
      .trim();
    pos += titleLen;
    const startSec = Math.max(0, ticks100Ns / 10_000_000);
    if (title) {
      entries.push({ startSec, title });
    }
  }

  if (entries.length === 0) return [];
  entries.sort((a, b) => a.startSec - b.startSec);

  return entries.map((entry, idx) => {
    const nextStart = entries[idx + 1]?.startSec;
    const endSec =
      nextStart !== undefined && nextStart >= entry.startSec
        ? nextStart
        : totalDurationSec > entry.startSec
          ? totalDurationSec
          : entry.startSec;
    return {
      index: idx,
      title: entry.title,
      startSec: entry.startSec,
      endSec,
    };
  });
};

const listChildBoxesInBuffer = (
  buf: Uint8Array,
  start = 0,
  end = buf.length,
): Array<{ type: string; payloadOffset: number; endOffset: number }> => {
  const boxes: Array<{ type: string; payloadOffset: number; endOffset: number }> = [];
  let cursor = start;
  while (cursor + 8 <= end && boxes.length < MAX_BOX_STEPS) {
    const size32 = readUint32BE(buf, cursor);
    const type = readBoxType(buf, cursor + 4);
    let payloadOffset = cursor + 8;
    let boxEnd = size32 === 0 ? end : cursor + size32;
    if (size32 === 1) {
      if (cursor + 16 > end) break;
      boxEnd = cursor + readUint64BE(buf, cursor + 8);
      payloadOffset = cursor + 16;
    }
    if (boxEnd <= cursor || boxEnd > end) break;
    boxes.push({ type, payloadOffset, endOffset: boxEnd });
    cursor = boxEnd;
  }
  return boxes;
};

/** Find a QuickTime chapter track referenced via `tref -> chap` inside `moov/trak`s. */
const parseQuickTimeChaptersFromMoov = async (
  reader: ByteRangeReader,
  moov: BoxLocation,
  totalDurationSec: number,
): Promise<DriveAudioChapter[]> => {
  const moovLen = moov.endOffset - moov.payloadOffset;
  if (moovLen <= 8 || moovLen > MAX_SUBBOX_BYTES) return [];
  const moovBuf = await reader(moov.payloadOffset, moovLen);
  const traks = listChildBoxesInBuffer(moovBuf).filter((b) => b.type === 'trak');

  const chapTrackIds = new Set<number>();
  const parsedTraks = traks.map((trak) => {
    const kids = listChildBoxesInBuffer(moovBuf, trak.payloadOffset, trak.endOffset);
    let trackId = 0;
    const tkhd = kids.find((k) => k.type === 'tkhd');
    if (tkhd) {
      const p = tkhd.payloadOffset;
      const version = moovBuf[p]!;
      const idOffset = version === 1 ? p + 20 : p + 12;
      if (idOffset + 4 <= tkhd.endOffset) {
        trackId = readUint32BE(moovBuf, idOffset);
      }
    }
    const tref = kids.find((k) => k.type === 'tref');
    if (tref) {
      const refs = listChildBoxesInBuffer(moovBuf, tref.payloadOffset, tref.endOffset);
      const chap = refs.find((r) => r.type === 'chap');
      if (chap) {
        for (let off = chap.payloadOffset; off + 4 <= chap.endOffset; off += 4) {
          chapTrackIds.add(readUint32BE(moovBuf, off));
        }
      }
    }
    return { kids, trackId };
  });

  if (chapTrackIds.size === 0) return [];
  const chapterTrak = parsedTraks.find((t) => chapTrackIds.has(t.trackId));
  if (!chapterTrak) return [];

  const mdia = chapterTrak.kids.find((k) => k.type === 'mdia');
  if (!mdia) return [];
  const mdiaKids = listChildBoxesInBuffer(moovBuf, mdia.payloadOffset, mdia.endOffset);

  let timescale = 1000;
  const mdhd = mdiaKids.find((k) => k.type === 'mdhd');
  if (mdhd) {
    const p = mdhd.payloadOffset;
    const version = moovBuf[p]!;
    const tsOff = version === 1 ? p + 20 : p + 12;
    if (tsOff + 4 <= mdhd.endOffset) {
      timescale = readUint32BE(moovBuf, tsOff) || 1000;
    }
  }

  const minf = mdiaKids.find((k) => k.type === 'minf');
  if (!minf) return [];
  const minfKids = listChildBoxesInBuffer(moovBuf, minf.payloadOffset, minf.endOffset);
  const stbl = minfKids.find((k) => k.type === 'stbl');
  if (!stbl) return [];
  const stblKids = listChildBoxesInBuffer(moovBuf, stbl.payloadOffset, stbl.endOffset);

  const stts = stblKids.find((k) => k.type === 'stts');
  const stsz = stblKids.find((k) => k.type === 'stsz');
  const stco = stblKids.find((k) => k.type === 'stco');
  const co64 = stblKids.find((k) => k.type === 'co64');
  if (!stts || !stsz || (!stco && !co64)) return [];

  // Parse sample durations (`stts`)
  const sampleDurations: number[] = [];
  const sttsEntryCount = readUint32BE(moovBuf, stts.payloadOffset + 4);
  for (let i = 0; i < sttsEntryCount; i += 1) {
    const base = stts.payloadOffset + 8 + i * 8;
    if (base + 8 > stts.endOffset) break;
    const count = readUint32BE(moovBuf, base);
    const delta = readUint32BE(moovBuf, base + 4);
    for (let j = 0; j < count && sampleDurations.length < 2000; j += 1) {
      sampleDurations.push(delta);
    }
  }

  // Parse sample sizes (`stsz`)
  const sampleSizes: number[] = [];
  const uniformSize = readUint32BE(moovBuf, stsz.payloadOffset + 4);
  const sampleCount = readUint32BE(moovBuf, stsz.payloadOffset + 8);
  for (let i = 0; i < sampleCount && i < 2000; i += 1) {
    if (uniformSize > 0) {
      sampleSizes.push(uniformSize);
    } else {
      const off = stsz.payloadOffset + 12 + i * 4;
      if (off + 4 > stsz.endOffset) break;
      sampleSizes.push(readUint32BE(moovBuf, off));
    }
  }

  // Parse chunk offsets (`stco` or `co64`)
  const chunkOffsets: number[] = [];
  if (stco) {
    const count = readUint32BE(moovBuf, stco.payloadOffset + 4);
    for (let i = 0; i < count && i < 2000; i += 1) {
      const off = stco.payloadOffset + 8 + i * 4;
      if (off + 4 > stco.endOffset) break;
      chunkOffsets.push(readUint32BE(moovBuf, off));
    }
  } else if (co64) {
    const count = readUint32BE(moovBuf, co64.payloadOffset + 4);
    for (let i = 0; i < count && i < 2000; i += 1) {
      const off = co64.payloadOffset + 8 + i * 8;
      if (off + 8 > co64.endOffset) break;
      chunkOffsets.push(readUint64BE(moovBuf, off));
    }
  }

  const count = Math.min(sampleDurations.length, sampleSizes.length, chunkOffsets.length);
  if (count === 0) return [];

  const chapters: DriveAudioChapter[] = [];
  let elapsedTicks = 0;
  for (let i = 0; i < count; i += 1) {
    const sampleSize = sampleSizes[i]!;
    const offset = chunkOffsets[i]!;
    const startSec = elapsedTicks / timescale;
    const durSec = sampleDurations[i]! / timescale;
    elapsedTicks += sampleDurations[i]!;

    let title = `Chapter ${i + 1}`;
    if (sampleSize >= 2 && sampleSize <= 1024) {
      const bytes = await reader(offset, sampleSize);
      if (bytes.length >= 2) {
        const textLen = (bytes[0]! << 8) | bytes[1]!;
        if (textLen > 0 && 2 + textLen <= bytes.length) {
          const decoded = utf8Decode(bytes.subarray(2, 2 + textLen)).trim();
          if (decoded) title = decoded;
        }
      }
    }
    chapters.push({
      index: i,
      title,
      startSec,
      endSec:
        durSec > 0 ? startSec + durSec : totalDurationSec > startSec ? totalDurationSec : startSec,
    });
  }

  return chapters;
};

/** Read duration & chapters (Nero `chpl` or QuickTime `tref/chap`) from an M4B via byte ranges. */
export const parseMp4Metadata = async (
  reader: ByteRangeReader,
  fallbackDurationSec = 0,
): Promise<ParsedMp4Metadata> => {
  const moov = await findChildBox(reader, 0, Number.MAX_SAFE_INTEGER, 'moov');
  if (!moov) return { durationSec: fallbackDurationSec, chapters: [] };

  let durationSec = fallbackDurationSec;
  const mvhd = await findChildBox(reader, moov.payloadOffset, moov.endOffset, 'mvhd');
  if (mvhd) {
    const len = Math.min(64, mvhd.endOffset - mvhd.payloadOffset);
    const mvhdBytes = await reader(mvhd.payloadOffset, len);
    const parsedDur = parseMvhdDurationSec(mvhdBytes);
    if (parsedDur > 0) durationSec = parsedDur;
  }

  const udta = await findChildBox(reader, moov.payloadOffset, moov.endOffset, 'udta');
  if (udta) {
    const chpl = await findChildBox(reader, udta.payloadOffset, udta.endOffset, 'chpl');
    if (chpl) {
      const payloadLen = chpl.endOffset - chpl.payloadOffset;
      if (payloadLen > 5 && payloadLen <= MAX_CHPL_BYTES) {
        const chplBytes = await reader(chpl.payloadOffset, payloadLen);
        const neroChapters = parseChplPayload(chplBytes, durationSec);
        if (neroChapters.length > 0) {
          return { durationSec, chapters: neroChapters };
        }
      }
    }
  }

  const qtChapters = await parseQuickTimeChaptersFromMoov(reader, moov, durationSec);
  return { durationSec, chapters: qtChapters };
};

const TIME_LINE_RE = /^(?:\[)?((?:\d{1,2}:)?\d{1,2}:\d{2}(?:\.\d+)?)(?:\])?\s*(?:[-–—:]\s*)?(.*)$/;

const parseTimestampSec = (raw: string): number | null => {
  const parts = raw.trim().split(':').map(Number);
  if (parts.some((n) => !Number.isFinite(n) || n < 0)) return null;
  if (parts.length === 3) return parts[0]! * 3600 + parts[1]! * 60 + parts[2]!;
  if (parts.length === 2) return parts[0]! * 60 + parts[1]!;
  return null;
};

/** Parse companion chapter `.txt` manifests (`HH:MM:SS Title`, `MM:SS - Title`). */
export const parseChapterTxt = (text: string, totalDurationSec = 0): DriveAudioChapter[] => {
  const entries: Array<{ startSec: number; title: string }> = [];
  for (const rawLine of text.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line) continue;
    const match = TIME_LINE_RE.exec(line);
    if (!match) continue;
    const startSec = parseTimestampSec(match[1]!);
    if (startSec === null) continue;
    const title = match[2]?.trim() || `Chapter ${entries.length + 1}`;
    entries.push({ startSec, title });
  }
  entries.sort((a, b) => a.startSec - b.startSec);
  return entries.map((entry, idx) => {
    const nextStart = entries[idx + 1]?.startSec;
    const endSec =
      nextStart !== undefined && nextStart >= entry.startSec
        ? nextStart
        : totalDurationSec > entry.startSec
          ? totalDurationSec
          : entry.startSec;
    return {
      index: idx,
      title: entry.title,
      startSec: entry.startSec,
      endSec,
    };
  });
};
