// @vitest-environment node
import { describe, expect, it } from 'vitest';
import { parseClockTime, parseGnp } from '@/services/stalign/gnp';
import { StalignFormatError } from '@/services/stalign/types';
import { zipOf } from './helpers';

const AUDIO = 'OEBPS/Audio/My%20Book%20%5BA%20Reader%5D.m4b';

const readingOrderEntry = (gnd: string, text: string) => ({
  href: gnd,
  type: 'application/guided-navigation+json',
  properties: { references: [{ href: text }] },
});

const manifest = JSON.stringify({
  readingOrder: [
    readingOrderEntry('GND/Front.xhtml.json', 'OEBPS/Text/Front.xhtml'),
    readingOrderEntry('GND/Chapter02.xhtml.json', 'OEBPS/Text/Chapter02.xhtml'),
    readingOrderEntry('GND/Chapter01.xhtml.json', 'OEBPS/Text/Chapter01.xhtml'),
  ],
});

const front = JSON.stringify({
  guided: [{ role: ['chapter'], textref: 'OEBPS/Text/Front.xhtml' }],
});

// Listed after Chapter02 in readingOrder, so its clips come second.
const chapter01 = JSON.stringify({
  guided: [
    {
      role: ['chapter'],
      textref: 'OEBPS/Text/Chapter01.xhtml',
      children: [
        {
          audioref: `${AUDIO}#t=0,9.92`,
          role: ['storyteller:audio-only'],
          textref: 'OEBPS/Text/Chapter01.xhtml#Chapter01.xhtml-s0',
        },
        {
          audioref: `${AUDIO}#t=9.92,12.18`,
          role: ['storyteller:matched'],
          textref: 'OEBPS/Text/Chapter01.xhtml#Chapter01.xhtml-s0',
        },
        {
          role: ['section'],
          children: [
            {
              audioref: `${AUDIO}#t=npt:12.18,00:00:21.6`,
              textref: 'OEBPS/Text/Chapter01.xhtml#Chapter01.xhtml-s1',
            },
            // No audio: skipped.
            { textref: 'OEBPS/Text/Chapter01.xhtml#Chapter01.xhtml-s2' },
            // No fragment: skipped.
            { audioref: `${AUDIO}#t=21.6,25`, textref: 'OEBPS/Text/Chapter01.xhtml' },
            // Empty span of time: skipped.
            {
              audioref: `${AUDIO}#t=25,25`,
              textref: 'OEBPS/Text/Chapter01.xhtml#Chapter01.xhtml-s3',
            },
            // Clock time mm:ss.fff
            {
              audioref: `${AUDIO}#t=01:05.5,1:07.25`,
              textref: 'OEBPS/Text/Chapter01.xhtml#Chapter01.xhtml-s4',
            },
          ],
        },
      ],
    },
  ],
});

const chapter02 = JSON.stringify({
  guided: [
    {
      role: ['chapter'],
      textref: 'OEBPS/Text/Chapter02.xhtml',
      children: [
        {
          audioref: `${AUDIO}#t=100,101.0004`,
          textref: 'OEBPS/Text/Chapter02.xhtml#Chapter02.xhtml-s0',
        },
      ],
    },
  ],
});

// Not in readingOrder: comes after the listed docs, sorted by name.
const appendixB = JSON.stringify({
  guided: [
    {
      audioref: `${AUDIO}#t=300,301`,
      textref: 'OEBPS/Text/Appendix%20B.xhtml#b-s0',
    },
  ],
});
const appendixA = JSON.stringify({
  guided: [{ audioref: `${AUDIO}#t=200,201`, textref: 'OEBPS/Text/AppendixA.xhtml#a-s0' }],
});

describe('parseGnp', () => {
  it('reads clips in readingOrder, then unlisted GND docs by name', async () => {
    const bytes = await zipOf([
      ['manifest.json', `\ufeff${manifest}`],
      ['GND/Zappendix.json', appendixB],
      ['GND/Chapter01.xhtml.json', chapter01],
      ['GND/Appendix.json', appendixA],
      ['GND/Front.xhtml.json', front],
      ['GND/Chapter02.xhtml.json', chapter02],
    ]);
    const clips = await parseGnp(bytes);
    expect(clips.map((c) => `${c.href}#${c.id}`)).toEqual([
      'OEBPS/Text/Chapter02.xhtml#Chapter02.xhtml-s0',
      'OEBPS/Text/Chapter01.xhtml#Chapter01.xhtml-s0',
      'OEBPS/Text/Chapter01.xhtml#Chapter01.xhtml-s0',
      'OEBPS/Text/Chapter01.xhtml#Chapter01.xhtml-s1',
      'OEBPS/Text/Chapter01.xhtml#Chapter01.xhtml-s4',
      'OEBPS/Text/AppendixA.xhtml#a-s0',
      'OEBPS/Text/Appendix B.xhtml#b-s0',
    ]);
  });

  it('decodes audio names, parses times and flags audio-only clips', async () => {
    const bytes = await zipOf([
      ['manifest.json', manifest],
      ['GND/Chapter01.xhtml.json', chapter01],
      ['GND/Chapter02.xhtml.json', chapter02],
    ]);
    const clips = await parseGnp(bytes);
    expect(clips[0]).toEqual({
      href: 'OEBPS/Text/Chapter02.xhtml',
      id: 'Chapter02.xhtml-s0',
      audio: 'My Book [A Reader].m4b',
      begin: 100,
      end: 101,
      matched: true,
    });
    expect(clips[1]).toMatchObject({ begin: 0, end: 9.92, matched: false });
    expect(clips[2]).toMatchObject({ begin: 9.92, end: 12.18, matched: true });
    expect(clips[3]).toMatchObject({ begin: 12.18, end: 21.6, matched: true });
    expect(clips[4]).toMatchObject({ id: 'Chapter01.xhtml-s4', begin: 65.5, end: 67.25 });
  });

  it('throws StalignFormatError when manifest.json is missing', async () => {
    const bytes = await zipOf([['GND/Chapter01.xhtml.json', chapter01]]);
    await expect(parseGnp(bytes)).rejects.toBeInstanceOf(StalignFormatError);
  });
});

const A_M4B = 'Book.m4b';
const gnd = (clips: [id: string, range: string][], href = 'c.xhtml') =>
  JSON.stringify({
    guided: clips.map(([id, range]) => ({
      audioref: `${A_M4B}#t=${range}`,
      textref: `${href}#${id}`,
    })),
  });

describe('parseGnp: robustness', () => {
  it('skips a malformed GND document and non-object nodes, and reads t=,5 as 0 to 5', async () => {
    const good = JSON.stringify({
      guided: [
        1,
        null,
        'text',
        [],
        { audioref: `${A_M4B}#t=,5`, textref: 'c.xhtml#s0' },
        { audioref: `${A_M4B}#t=5,x`, textref: 'c.xhtml#bad' },
      ],
    });
    const bytes = await zipOf([
      ['manifest.json', JSON.stringify({ readingOrder: [{ href: 'GND/Bad.json' }] })],
      ['GND/Bad.json', '{not json'],
      ['GND/Good.json', good],
    ]);
    const clips = await parseGnp(bytes);
    expect(clips).toEqual([
      { href: 'c.xhtml', id: 's0', audio: A_M4B, begin: 0, end: 5, matched: true },
    ]);
  });

  it('normalises readingOrder hrefs: ./, #fragment and percent-encoding', async () => {
    const bytes = await zipOf([
      [
        'manifest.json',
        JSON.stringify({
          readingOrder: [
            { href: './GND/Two.json#frag' },
            { href: '/GND/One.json' },
            { href: 'GND/My%20Chapter.json' },
            { href: 'GND/One.json' },
            { href: 7 },
            'GND/Nope.json',
          ],
        }),
      ],
      ['GND/Aaa.json', gnd([['aaa', '90,91']])],
      ['GND/One.json', gnd([['one', '1,2']])],
      ['GND/Two.json', gnd([['two', '3,4']])],
      ['GND/My Chapter.json', gnd([['mine', '5,6']])],
    ]);
    const clips = await parseGnp(bytes);
    // Each listed doc once, in readingOrder; the unlisted one last.
    expect(clips.map((c) => c.id)).toEqual(['two', 'one', 'mine', 'aaa']);
  });

  it('ignores a manifest that is not valid JSON and still reads GND docs', async () => {
    const bytes = await zipOf([
      ['manifest.json', '{broken'],
      ['GND/A.json', gnd([['a', '0,1']])],
    ]);
    expect((await parseGnp(bytes)).map((c) => c.id)).toEqual(['a']);
  });

  it('skips a clip with an empty href or an empty audio name', async () => {
    const bytes = await zipOf([
      ['manifest.json', '{}'],
      [
        'GND/A.json',
        JSON.stringify({
          guided: [
            { textref: '#s0', audioref: `${A_M4B}#t=0,1` },
            { textref: 'c.xhtml#s1', audioref: '#t=0,1' },
            { textref: 'c.xhtml#s2', audioref: `dir/${A_M4B}#t=0,1` },
            { textref: 'c.xhtml#s3', audioref: 'dir/#t=0,1' },
          ],
        }),
      ],
    ]);
    expect((await parseGnp(bytes)).map((c) => c.id)).toEqual(['s2']);
  });

  it('walks a very deep guided tree without throwing, keeping the first 256 levels', async () => {
    const depth = 20000;
    let text = '{"guided":[';
    for (let i = 0; i < depth; i++) {
      text += `{"audioref":"${A_M4B}#t=${i},${i + 1}","textref":"c.xhtml#n${i}","children":[`;
    }
    text += ']}'.repeat(depth) + ']}';
    const bytes = await zipOf([
      ['manifest.json', '{}'],
      ['GND/Deep.json', text],
    ]);
    const clips = await parseGnp(bytes);
    expect(clips).toHaveLength(256);
    expect(clips[0]!.id).toBe('n0');
    expect(clips[255]!.id).toBe('n255');
  });

  it('keeps document order when walking siblings and children', async () => {
    const bytes = await zipOf([
      ['manifest.json', '{}'],
      [
        'GND/A.json',
        JSON.stringify({
          guided: [
            {
              audioref: `${A_M4B}#t=0,1`,
              textref: 'c.xhtml#a',
              children: [
                { audioref: `${A_M4B}#t=1,2`, textref: 'c.xhtml#a1' },
                { audioref: `${A_M4B}#t=2,3`, textref: 'c.xhtml#a2' },
              ],
            },
            { audioref: `${A_M4B}#t=3,4`, textref: 'c.xhtml#b' },
          ],
        }),
      ],
    ]);
    expect((await parseGnp(bytes)).map((c) => c.id)).toEqual(['a', 'a1', 'a2', 'b']);
  });
});

describe('parseGnp: corrupt and oversized archives', () => {
  it('throws StalignFormatError for bytes that are not a zip', async () => {
    await expect(parseGnp(new Uint8Array([1, 2, 3]))).rejects.toBeInstanceOf(StalignFormatError);
    await expect(parseGnp(new Uint8Array())).rejects.toBeInstanceOf(StalignFormatError);
  });

  it('throws StalignFormatError for a truncated zip', async () => {
    const bytes = await zipOf([
      ['manifest.json', '{}'],
      ['GND/A.json', gnd([['a', '0,1']])],
    ]);
    await expect(parseGnp(bytes.slice(0, bytes.length - 30))).rejects.toBeInstanceOf(
      StalignFormatError,
    );
  });

  it('rejects a GND entry over 32 MB before inflating it', async () => {
    const bytes = await zipOf([
      ['manifest.json', '{}'],
      ['GND/Big.json', ' '.repeat(32 * 1024 * 1024 + 1)],
    ]);
    await expect(parseGnp(bytes)).rejects.toThrow(/too large/);
    await expect(parseGnp(bytes)).rejects.toBeInstanceOf(StalignFormatError);
  });

  it('accepts a GND entry of exactly 32 MB', async () => {
    const json = gnd([['a', '0,1']]);
    const bytes = await zipOf([
      ['manifest.json', '{}'],
      ['GND/Big.json', json + ' '.repeat(32 * 1024 * 1024 - json.length)],
    ]);
    expect((await parseGnp(bytes)).map((c) => c.id)).toEqual(['a']);
  });
});

describe('parseClockTime', () => {
  it('parses seconds, npt and clock forms', () => {
    expect(parseClockTime('9.92')).toBe(9.92);
    expect(parseClockTime(' npt:12 ')).toBe(12);
    expect(parseClockTime('.5')).toBe(0.5);
    expect(parseClockTime('01:05.5')).toBe(65.5);
    expect(parseClockTime('1:02:03.5')).toBe(3723.5);
    expect(parseClockTime('')).toBeNull();
    expect(parseClockTime('abc')).toBeNull();
  });

  it('requires minutes and seconds under 60 when hours are present', () => {
    expect(parseClockTime('1:59:59')).toBe(7199);
    expect(parseClockTime('1:75:00')).toBeNull();
    expect(parseClockTime('1:00:75')).toBeNull();
    expect(parseClockTime('1:60:00')).toBeNull();
    expect(parseClockTime('1:00:60')).toBeNull();
    // Without hours the minutes are not capped.
    expect(parseClockTime('75:30')).toBe(4530);
  });

  it('returns null for a non-finite result', () => {
    expect(parseClockTime('9'.repeat(400))).toBeNull();
  });
});
