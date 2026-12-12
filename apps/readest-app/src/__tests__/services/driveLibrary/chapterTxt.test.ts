// @vitest-environment node
import { describe, expect, it } from 'vitest';
import { parseChapterTxt } from '@/services/driveLibrary/chapterTxt';

describe('parseChapterTxt', () => {
  it('parses the real library chapter format with milliseconds and a BOM', () => {
    const raw = [
      '﻿00:00:00.000 Opening Credits',
      '00:00:12.886 Dedication',
      '00:00:20.264 Chapter 1: The Earliest History',
      '00:43:11.415 Chapter 2: Newboy',
      '01:41:33.193 Chapter 3: Covenant',
    ].join('\n');

    const chapters = parseChapterTxt(raw, 7_200_000);
    expect(chapters).toHaveLength(5);
    expect(chapters[0]).toEqual({ index: 0, title: 'Opening Credits', startMs: 0, endMs: 12_886 });
    expect(chapters[1]).toEqual({ index: 1, title: 'Dedication', startMs: 12_886, endMs: 20_264 });
    expect(chapters[2]!.title).toBe('Chapter 1: The Earliest History');
    expect(chapters[2]!.startMs).toBe(20_264);
    expect(chapters[4]!.title).toBe('Chapter 3: Covenant');
    expect(chapters[4]!.startMs).toBe((1 * 3600 + 41 * 60 + 33) * 1000 + 193);
    expect(chapters[4]!.endMs).toBe(7_200_000);
  });

  it('handles partial millisecond digits and ignores blank or malformed lines', () => {
    const raw =
      '\nnot a timestamp line\n00:01:01.9 Chapter 1\n00:00:34.5 Short Track\n01:00:00 Exact Hour';
    const chapters = parseChapterTxt(raw);
    expect(chapters).toHaveLength(3);
    expect(chapters[0]!.title).toBe('Short Track');
    expect(chapters[0]!.startMs).toBe(34_500);
    expect(chapters[1]!.title).toBe('Chapter 1');
    expect(chapters[1]!.startMs).toBe(61_900);
  });

  it('sorts timestamps chronologically and parses the short MM:SS format', () => {
    const chapters = parseChapterTxt(
      '00:01:01.9 Chapter 1\r\n00:45.5 Intro\r\n01:00:00 Exact Hour',
    );
    expect(chapters.map((c) => [c.title, c.startMs])).toEqual([
      ['Intro', 45_500],
      ['Chapter 1', 61_900],
      ['Exact Hour', 3_600_000],
    ]);
    expect(chapters.map((c) => c.index)).toEqual([0, 1, 2]);
    expect(chapters[2]!.endMs).toBe(0);
  });

  it('returns an empty list when no line is valid', () => {
    expect(parseChapterTxt('hello\nworld')).toEqual([]);
  });
});
