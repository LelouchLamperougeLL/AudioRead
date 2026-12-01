// @vitest-environment node
import { describe, expect, it } from 'vitest';
import {
  extractCoverArt,
  findChildBox,
  looksLikeValidImage,
  parseChplChapters,
  readMp4Duration,
  upgradeDriveThumbnailUrl,
} from '@/services/driveLibrary/mp4';
import type { ByteRangeReader } from '@/services/driveLibrary/types';

const concat = (...parts: Uint8Array[]): Uint8Array => {
  const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
  let pos = 0;
  for (const p of parts) {
    out.set(p, pos);
    pos += p.length;
  }
  return out;
};
const ascii = (s: string) => Uint8Array.from(s, (c) => c.charCodeAt(0));
const utf8 = (s: string) => new TextEncoder().encode(s);
const u32 = (v: number) => {
  const b = new Uint8Array(4);
  new DataView(b.buffer).setUint32(0, v);
  return b;
};
const u64 = (v: number | bigint) => {
  const b = new Uint8Array(8);
  new DataView(b.buffer).setBigUint64(0, BigInt(v));
  return b;
};
const zeros = (n: number) => new Uint8Array(n);
const box = (type: string, ...payload: Uint8Array[]) => {
  const body = concat(...payload);
  return concat(u32(8 + body.length), ascii(type), body);
};

const memoryReader = (bytes: Uint8Array, calls: number[] = []): ByteRangeReader => {
  return async (offset, length) => {
    calls.push(offset);
    if (offset < 0 || offset >= bytes.length || length <= 0) return new Uint8Array(0);
    return bytes.slice(offset, Math.min(bytes.length, offset + length));
  };
};

const chplV1 = (chapters: [number, string][]) =>
  box(
    'chpl',
    new Uint8Array([1, 0, 0, 0]),
    u32(0),
    new Uint8Array([chapters.length]),
    ...chapters.flatMap(([ms, title]) => {
      const t = utf8(title);
      return [u64(ms * 10_000), new Uint8Array([t.length]), t];
    }),
  );

describe('parseChplChapters', () => {
  it('parses Nero v1 chpl chapters inside moov > udta via byte ranges', async () => {
    const ftyp = box('ftyp', ascii('M4B \u0000\u0000\u0000\u0000M4B mp42'));
    const chpl = chplV1([
      [0, 'Opening Credits'],
      [7_002, 'Epigraph'],
      [15_234, 'Foreword'],
    ]);
    const moov = box('moov', box('mvhd', zeros(32)), box('udta', chpl));
    const file = concat(ftyp, moov, box('mdat', zeros(256)));

    const parsed = await parseChplChapters(memoryReader(file), 60_000);
    expect(parsed).toEqual([
      { index: 0, title: 'Opening Credits', startMs: 0, endMs: 7_002 },
      { index: 1, title: 'Epigraph', startMs: 7_002, endMs: 15_234 },
      { index: 2, title: 'Foreword', startMs: 15_234, endMs: 60_000 },
    ]);
  });

  it('parses Nero v0 chpl after a 64-bit largesize box', async () => {
    const largeFree = concat(u32(1), ascii('free'), u64(16 + 16), zeros(16));
    const title = utf8('Chapter One');
    const chplPayload = concat(
      new Uint8Array([0, 0, 0, 0, 1]),
      u64(12_345 * 10_000),
      new Uint8Array([title.length]),
      title,
    );
    const file = concat(largeFree, box('moov', box('udta', box('chpl', chplPayload))));

    const parsed = await parseChplChapters(memoryReader(file));
    expect(parsed).toHaveLength(1);
    expect(parsed[0]!.title).toBe('Chapter One');
    expect(parsed[0]!.startMs).toBe(12_345);
  });

  it('returns [] when the chpl payload is over 512 KiB', async () => {
    const file = box('moov', box('udta', box('chpl', zeros(512 * 1024 + 1))));
    expect(await parseChplChapters(memoryReader(file))).toEqual([]);
  });
});

describe('findChildBox', () => {
  it('stops a malformed box chain at the 128-step cap', async () => {
    const free = box('free');
    const file = concat(...Array.from({ length: 200 }, () => free), box('moov'));
    const calls: number[] = [];
    expect(await findChildBox(memoryReader(file, calls), 0, Infinity, 'moov')).toBeNull();
    expect(calls).toHaveLength(128);
  });

  it('returns null for a top-level box with size32 = 0', async () => {
    const file = concat(u32(0), ascii('moov'), zeros(16));
    expect(await findChildBox(memoryReader(file), 0, Infinity, 'moov')).toBeNull();
  });

  it('treats size32 = 0 inside a parent as running to the parent end', async () => {
    const file = concat(u32(0), ascii('udta'), zeros(8));
    expect(await findChildBox(memoryReader(file), 0, file.length, 'udta')).toEqual({
      payloadOffset: 8,
      endOffset: 16,
    });
  });
});

describe('readMp4Duration', () => {
  it('reads an mvhd version 0 duration', async () => {
    const mvhd = box('mvhd', zeros(12), u32(1000), u32(90_500), zeros(80));
    expect(await readMp4Duration(memoryReader(box('moov', mvhd)))).toBe(90_500);
  });

  it('reads an mvhd version 1 duration', async () => {
    const mvhd = box(
      'mvhd',
      new Uint8Array([1, 0, 0, 0]),
      zeros(16),
      u32(44_100),
      u64(44_100 * 3600),
      zeros(80),
    );
    const file = concat(box('ftyp', zeros(8)), box('moov', mvhd));
    expect(await readMp4Duration(memoryReader(file))).toBe(3_600_000);
  });

  it('returns null without an mvhd or with a zero timescale', async () => {
    expect(await readMp4Duration(memoryReader(box('moov', box('udta'))))).toBeNull();
    expect(await readMp4Duration(memoryReader(box('moov', box('mvhd', zeros(32)))))).toBeNull();
  });
});

describe('extractCoverArt', () => {
  const coverFile = (image: Uint8Array, withUdta: boolean) => {
    const meta = box('meta', zeros(4), box('ilst', box('covr', box('data', zeros(8), image))));
    return box('moov', box('mvhd', zeros(24)), withUdta ? box('udta', meta) : meta);
  };

  it('finds a PNG cover under moov > udta > meta > ilst > covr > data', async () => {
    const png = new Uint8Array([
      0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0x0d, 0x49, 0x48, 0x44, 0x52,
    ]);
    const file = concat(box('ftyp', zeros(16)), coverFile(png, true));
    expect(await extractCoverArt(memoryReader(file))).toEqual(png);
  });

  it('falls back to moov > meta without udta', async () => {
    const jpeg = new Uint8Array([
      0xff, 0xd8, 0xff, 0xe0, 0, 0x10, 0x4a, 0x46, 0x49, 0x46, 0, 1, 1, 0, 0xff, 0xd9,
    ]);
    expect(await extractCoverArt(memoryReader(coverFile(jpeg, false)))).toEqual(jpeg);
  });

  it('accepts a 12-byte WebP header', async () => {
    const webp = ascii('RIFF\u0004\u0000\u0000\u0000WEBP');
    expect(await extractCoverArt(memoryReader(coverFile(webp, false)))).toEqual(webp);
  });

  it('returns null for an invalid image signature', async () => {
    const garbage = new Uint8Array([1, 2, 3, 4, 5, 6]);
    expect(await extractCoverArt(memoryReader(coverFile(garbage, true)))).toBeNull();
  });

  it('returns null for a covr image over 8 MiB without reading it', async () => {
    const image = zeros(8 * 1024 * 1024 + 1);
    image.set([0xff, 0xd8, 0xff]);
    const calls: number[] = [];
    expect(await extractCoverArt(memoryReader(coverFile(image, true), calls))).toBeNull();
    expect(calls.length).toBeLessThan(10);
  });
});

describe('looksLikeValidImage', () => {
  it('validates JPEG, PNG and WebP headers', () => {
    expect(
      looksLikeValidImage(new Uint8Array([0xff, 0xd8, 0xff, 0xe1, 0, 0, 0, 0, 0, 0, 0, 0])),
    ).toBe(true);
    expect(
      looksLikeValidImage(
        new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0]),
      ),
    ).toBe(true);
    expect(looksLikeValidImage(ascii('RIFF1234WEBP'))).toBe(true);
    expect(looksLikeValidImage(new Uint8Array([1, 2, 3]))).toBe(false);
    expect(looksLikeValidImage(null)).toBe(false);
  });
});

describe('upgradeDriveThumbnailUrl', () => {
  it('upgrades googleusercontent and Drive sz URLs and keeps local paths', () => {
    expect(upgradeDriveThumbnailUrl('https://lh3.googleusercontent.com/abc123=s220', 1200)).toBe(
      'https://lh3.googleusercontent.com/abc123=s1200',
    );
    expect(upgradeDriveThumbnailUrl('https://drive.google.com/thumbnail?id=123&sz=w220', 800)).toBe(
      'https://drive.google.com/thumbnail?id=123&sz=w800',
    );
    const local = 'content://com.android.externalstorage.documents/tree/primary%3ABooks/cover.jpg';
    expect(upgradeDriveThumbnailUrl(local, 1200)).toBe(local);
    expect(upgradeDriveThumbnailUrl('  ')).toBeNull();
  });
});
