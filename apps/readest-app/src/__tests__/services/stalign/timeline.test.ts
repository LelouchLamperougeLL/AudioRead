// @vitest-environment node
import { describe, expect, it } from 'vitest';
import { buildTimeline } from '@/services/stalign/timeline';
import type { GnpClip, MarkedSection } from '@/services/stalign/types';

const H1 = 'OEBPS/Text/c1.xhtml';
const H2 = 'OEBPS/Text/c2.xhtml';
const A = 'Book [Reader].m4b';

const clip = (href: string, id: string, begin: number, end: number, matched = true): GnpClip => ({
  href,
  id,
  audio: A,
  begin,
  end,
  matched,
});

const section = (href: string, blocks: [id: string, block: number][]): MarkedSection => ({
  href,
  text: '',
  sentences: blocks.map(([id, block]) => ({ id, text: id, start: 0, end: 0, block })),
});

const sections = new Map<string, MarkedSection>([
  [
    H1,
    section(H1, [
      ['s0', 1],
      ['s1', 2],
      ['s2', 2],
      ['s3', 2],
      ['s4', 3],
    ]),
  ],
]);

// Out of order on purpose: the timeline sorts by begin.
const clips: GnpClip[] = [
  clip(H1, 's1', 12.18, 21.6),
  clip(H1, 's0', 0, 9.92, false),
  clip(H1, 's0', 9.92, 12.18),
  clip(H1, 's2', 21.6, 25),
  clip(H1, 's3', 25, 30),
  // A 2 s gap, then s4.
  clip(H1, 's4', 32, 40),
  // A 10 s gap, then a section that has no marked data.
  clip(H2, 'x0', 50, 55),
  clip(H2, 'x1', 55, 60),
];

describe('buildTimeline', () => {
  const tl = buildTimeline(clips, sections);

  it('merges consecutive clips of the same sentence into one run', () => {
    const runs = tl.runs(H1);
    expect(runs.map((r) => r.id)).toEqual(['s0', 's1', 's2', 's3', 's4']);
    expect(runs[0]).toEqual({
      id: 's0',
      href: H1,
      audio: A,
      begin: 0,
      end: 12.18,
      textBegin: 9.92,
      textEnd: 12.18,
      matched: true,
      block: 1,
      paragraphBegin: 9.92,
    });
  });

  it('finds the sentence at a time, with the gap rule', () => {
    expect(tl.sentenceAt(A, 0)?.id).toBe('s0');
    expect(tl.sentenceAt(A, 11)?.id).toBe('s0');
    expect(tl.sentenceAt(A, 12.18)?.id).toBe('s1');
    expect(tl.sentenceAt(A, 29.999)?.id).toBe('s3');
    // In a 2 s gap: belongs to the previous run.
    expect(tl.sentenceAt(A, 31)?.id).toBe('s3');
    expect(tl.sentenceAt(A, 32)?.id).toBe('s4');
    // 2.5 s after s4's end is still s4; beyond that, nothing.
    expect(tl.sentenceAt(A, 42.5)?.id).toBe('s4');
    expect(tl.sentenceAt(A, 42.6)).toBeNull();
    expect(tl.sentenceAt(A, -1)).toBeNull();
    expect(tl.sentenceAt('other.m4b', 5)).toBeNull();
  });

  it('gives sentence and paragraph starts', () => {
    expect(tl.sentenceStart(A, 27)).toBe(25);
    expect(tl.paragraphStart(A, 27)).toBe(12.18);
    expect(tl.paragraphStart(A, 13)).toBe(12.18);
    expect(tl.paragraphStart(A, 35)).toBe(32);
    expect(tl.sentenceStart(A, 45)).toBeNull();
    expect(tl.paragraphStart(A, 45)).toBeNull();
  });

  it('uses block -1 and the run begin when the section is unknown', () => {
    const runs = tl.runs(H2);
    expect(runs.map((r) => [r.id, r.block, r.paragraphBegin])).toEqual([
      ['x0', -1, 50],
      ['x1', -1, 55],
    ]);
    expect(tl.paragraphStart(A, 57)).toBe(55);
    expect(tl.runs('nope.xhtml')).toEqual([]);
  });

  it('keeps audio files apart', () => {
    const two = buildTimeline(
      [
        { ...clip(H1, 's0', 0, 5), audio: 'one.mp3' },
        { ...clip(H1, 's0', 0, 5), audio: 'two.mp3' },
        { ...clip(H1, 's1', 5, 9), audio: 'two.mp3' },
      ],
      sections,
    );
    expect(two.sentenceAt('one.mp3', 6)?.id).toBe('s0');
    expect(two.sentenceAt('two.mp3', 6)?.id).toBe('s1');
    expect(two.runs(H1)).toHaveLength(3);
  });
});

describe('buildTimeline: audio-only clips', () => {
  const blocks = new Map<string, MarkedSection>([
    [
      H1,
      section(H1, [
        ['s0', 1],
        ['s1', 1],
        ['s2', 2],
        ['s3', 2],
      ]),
    ],
  ]);

  it('keeps the audio of an opening audio-only clip but marks where the text starts', () => {
    const tl = buildTimeline(
      [clip(H1, 's0', 0, 9.92, false), clip(H1, 's0', 9.92, 12.18), clip(H1, 's1', 12.18, 20)],
      blocks,
    );
    const [s0] = tl.runs(H1);
    expect(s0).toMatchObject({
      id: 's0',
      begin: 0,
      textBegin: 9.92,
      end: 12.18,
      textEnd: 12.18,
      matched: true,
    });
    expect(tl.sentenceAt(A, 5)?.id).toBe('s0');
    expect(tl.sentenceStart(A, 11)).toBe(9.92);
    // The paragraph starts where its first sentence's text starts.
    expect(tl.paragraphStart(A, 15)).toBe(9.92);
    expect(tl.runs(H1)[0]!.paragraphBegin).toBe(9.92);
    expect(tl.runs(H1)[1]!.paragraphBegin).toBe(9.92);
  });

  it('keeps a trailing audio-only clip in the run but out of the text range', () => {
    const tl = buildTimeline([clip(H1, 's0', 100, 110), clip(H1, 's0', 110, 122, false)], blocks);
    expect(tl.runs(H1)[0]).toMatchObject({
      begin: 100,
      textBegin: 100,
      end: 122,
      textEnd: 110,
      matched: true,
    });
  });

  it('marks a run made only of audio-only clips as unmatched, with the full span as text', () => {
    const tl = buildTimeline([clip(H1, 's0', 0, 4, false), clip(H1, 's0', 4, 6, false)], blocks);
    expect(tl.runs(H1)[0]).toMatchObject({
      begin: 0,
      end: 6,
      textBegin: 0,
      textEnd: 6,
      matched: false,
    });
  });
});

describe('buildTimeline: paragraphs and runs', () => {
  it('keeps paragraphs contiguous when a block reappears after another', () => {
    const tl = buildTimeline(
      [clip(H1, 's0', 0, 5), clip(H1, 's1', 5, 600), clip(H1, 's2', 600, 605)],
      new Map([
        [
          H1,
          section(H1, [
            ['s0', 1],
            ['s1', 2],
            ['s2', 1],
          ]),
        ],
      ]),
    );
    expect(tl.paragraphStart(A, 602)).toBe(600);
    expect(tl.paragraphStart(A, 100)).toBe(5);
    expect(tl.paragraphStart(A, 2)).toBe(0);
  });

  it('does not inherit a paragraph start across hrefs or audio files', () => {
    const tl = buildTimeline(
      [
        clip(H1, 'a', 0, 5),
        clip(H2, 'b', 5, 9),
        { ...clip(H1, 'a', 100, 105), audio: 'two.mp3' },
        { ...clip(H1, 'a2', 105, 110), audio: 'two.mp3' },
      ],
      new Map([
        [
          H1,
          section(H1, [
            ['a', 1],
            ['a2', 1],
          ]),
        ],
        [H2, section(H2, [['b', 1]])],
      ]),
    );
    // Same block number, but another href.
    expect(tl.runs(H2)[0]!.paragraphBegin).toBe(5);
    // Same href and block as the run in the first file, but another file.
    expect(tl.paragraphStart('two.mp3', 101)).toBe(100);
    expect(tl.paragraphStart('two.mp3', 107)).toBe(100);
    expect(tl.paragraphStart(A, 2)).toBe(0);
  });

  it('keeps a repeated, non-consecutive id as separate runs', () => {
    const tl = buildTimeline(
      [clip(H1, 's0', 0, 5), clip(H1, 's1', 5, 10), clip(H1, 's0', 10, 15)],
      new Map(),
    );
    expect(tl.runs(H1).map((r) => [r.id, r.begin, r.end])).toEqual([
      ['s0', 0, 5],
      ['s1', 5, 10],
      ['s0', 10, 15],
    ]);
  });

  it('clamps a run that overlaps the next one in the same audio file', () => {
    const tl = buildTimeline([clip(H1, 's0', 0, 20), clip(H1, 's1', 5, 6)], new Map());
    const [s0, s1] = tl.runs(H1);
    expect(s0).toMatchObject({ begin: 0, end: 5, textEnd: 5 });
    expect(s1).toMatchObject({ begin: 5, end: 6 });
    expect(tl.sentenceAt(A, 3)?.id).toBe('s0');
    expect(tl.sentenceAt(A, 5.5)?.id).toBe('s1');
  });

  it('does not clamp across audio files', () => {
    const tl = buildTimeline(
      [clip(H1, 's0', 0, 20), { ...clip(H1, 's1', 5, 6), audio: 'two.mp3' }],
      new Map(),
    );
    expect(tl.runs(H1).map((r) => r.end)).toEqual([20, 6]);
  });
});
