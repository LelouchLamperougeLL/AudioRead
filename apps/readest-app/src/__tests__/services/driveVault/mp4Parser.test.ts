// @vitest-environment node
import { describe, expect, it } from 'vitest';
import {
  type ByteRangeReader,
  parseChapterTxt,
  parseChplPayload,
  parseMp4Metadata,
} from '@/services/driveVault/mp4Parser';

const ascii = (s: string): Uint8Array => new TextEncoder().encode(s);

const u16be = (v: number): Uint8Array => new Uint8Array([(v >>> 8) & 0xff, v & 0xff]);
const u32be = (v: number): Uint8Array =>
  new Uint8Array([(v >>> 24) & 0xff, (v >>> 16) & 0xff, (v >>> 8) & 0xff, v & 0xff]);
const u64be = (v: number): Uint8Array => {
  const hi = Math.floor(v / 0x1_0000_0000);
  const lo = v >>> 0;
  return concatBytes(u32be(hi), u32be(lo));
};

const concatBytes = (...parts: Uint8Array[]): Uint8Array => {
  const len = parts.reduce((acc, p) => acc + p.length, 0);
  const out = new Uint8Array(len);
  let off = 0;
  for (const p of parts) {
    out.set(p, off);
    off += p.length;
  }
  return out;
};

const makeBox = (type: string, ...payload: Uint8Array[]): Uint8Array => {
  const body = concatBytes(...payload);
  return concatBytes(u32be(8 + body.length), ascii(type), body);
};

const readerFromBuffer = (buf: Uint8Array): ByteRangeReader => {
  return async (offset, length) => buf.subarray(offset, offset + length);
};

describe('mp4Parser', () => {
  it('parses Nero chpl v0 and v1 payloads and derives end timestamps', () => {
    const ch1 = ascii('Prologue');
    const ch2 = ascii('Chapter One');
    const v1Payload = concatBytes(
      new Uint8Array([1, 0, 0, 0]), // version=1, flags=0
      u32be(0), // reserved 4 bytes
      new Uint8Array([2]), // count=2
      u64be(0),
      new Uint8Array([ch1.length]),
      ch1,
      u64be(120 * 10_000_000),
      new Uint8Array([ch2.length]),
      ch2,
    );

    const parsed = parseChplPayload(v1Payload, 300);
    expect(parsed).toEqual([
      { index: 0, title: 'Prologue', startSec: 0, endSec: 120 },
      { index: 1, title: 'Chapter One', startSec: 120, endSec: 300 },
    ]);
  });

  it('extracts duration from mvhd and Nero chpl chapters via ByteRangeReader', async () => {
    // mvhd v0 payload: 12 zero bytes (ver+flags+create+mod) + timescale(1000) + duration(250000) + padding
    const mvhdPayload = concatBytes(
      new Uint8Array(12),
      u32be(1000),
      u32be(250_000),
      new Uint8Array(76),
    );
    const ch1Title = ascii('Opening');
    const chplPayload = concatBytes(
      new Uint8Array([0, 0, 0, 0, 1]),
      u64be(10 * 10_000_000),
      new Uint8Array([ch1Title.length]),
      ch1Title,
    );

    const ftyp = makeBox('ftyp', ascii('M4B '), u32be(0));
    const moov = makeBox(
      'moov',
      makeBox('mvhd', mvhdPayload),
      makeBox('udta', makeBox('chpl', chplPayload)),
    );
    const full = concatBytes(ftyp, moov);

    const meta = await parseMp4Metadata(readerFromBuffer(full));
    expect(meta.durationSec).toBe(250);
    expect(meta.chapters).toEqual([{ index: 0, title: 'Opening', startSec: 10, endSec: 250 }]);
  });

  it('extracts QuickTime tref/chap track chapters when Nero chpl is absent', async () => {
    const sample1Bytes = concatBytes(u16be(5), ascii('Intro'));
    const sample2Bytes = concatBytes(u16be(7), ascii('Arrival'));

    // Build header + mdat BEFORE moov so offsets into mdat stay fixed
    const ftyp = makeBox('ftyp', ascii('M4B '), u32be(0));
    const mdatHeaderSize = 8;
    const sample1Offset = ftyp.length + mdatHeaderSize;
    const sample2Offset = sample1Offset + sample1Bytes.length;
    const mdat = makeBox('mdat', sample1Bytes, sample2Bytes);

    const mvhdPayload = concatBytes(
      new Uint8Array(12),
      u32be(1000),
      u32be(180_000),
      new Uint8Array(76),
    );
    const audioTrak = makeBox(
      'trak',
      makeBox('tkhd', concatBytes(new Uint8Array(12), u32be(1), new Uint8Array(68))),
      makeBox('tref', makeBox('chap', u32be(2))),
    );

    const stts = makeBox(
      'stts',
      new Uint8Array([0, 0, 0, 0]),
      u32be(2),
      u32be(1),
      u32be(60_000),
      u32be(1),
      u32be(120_000),
    );
    const stsz = makeBox(
      'stsz',
      new Uint8Array([0, 0, 0, 0]),
      u32be(0),
      u32be(2),
      u32be(sample1Bytes.length),
      u32be(sample2Bytes.length),
    );
    const stco = makeBox(
      'stco',
      new Uint8Array([0, 0, 0, 0]),
      u32be(2),
      u32be(sample1Offset),
      u32be(sample2Offset),
    );

    const chapterTrak = makeBox(
      'trak',
      makeBox('tkhd', concatBytes(new Uint8Array(12), u32be(2), new Uint8Array(68))),
      makeBox(
        'mdia',
        makeBox(
          'mdhd',
          concatBytes(new Uint8Array(12), u32be(1000), u32be(180_000), new Uint8Array(8)),
        ),
        makeBox('minf', makeBox('stbl', stts, stsz, stco)),
      ),
    );

    const moov = makeBox('moov', makeBox('mvhd', mvhdPayload), audioTrak, chapterTrak);
    const fileBytes = concatBytes(ftyp, mdat, moov);

    const meta = await parseMp4Metadata(readerFromBuffer(fileBytes));
    expect(meta.durationSec).toBe(180);
    expect(meta.chapters).toEqual([
      { index: 0, title: 'Intro', startSec: 0, endSec: 60 },
      { index: 1, title: 'Arrival', startSec: 60, endSec: 180 },
    ]);
  });

  it('parses companion chapter .txt files across timestamp styles', () => {
    const chapters = parseChapterTxt(
      ['00:00:00 Prologue', '00:05:30 - Part 1', '[12:45] Epilogue', 'invalid line ignored'].join(
        '\n',
      ),
      1000,
    );

    expect(chapters).toEqual([
      { index: 0, title: 'Prologue', startSec: 0, endSec: 330 },
      { index: 1, title: 'Part 1', startSec: 330, endSec: 765 },
      { index: 2, title: 'Epilogue', startSec: 765, endSec: 1000 },
    ]);
  });
});
