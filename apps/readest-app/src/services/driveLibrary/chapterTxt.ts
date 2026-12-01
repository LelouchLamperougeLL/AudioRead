/** Chapter list `.txt` parsing (`HH:MM:SS.mmm Title` or `MM:SS Title`), ported from ChapterTxtParser. */
import type { DriveChapter } from './types';

const HMS = /^(\d{1,3}):(\d{2}):(\d{2})(?:\.(\d{1,3}))?\s+(.+)$/;
const MS = /^(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?\s+(.+)$/;

const fractionMs = (raw: string | undefined) => (raw ? Number(raw.padEnd(3, '0').slice(0, 3)) : 0);

/**
 * Sorts (startMs, title) entries; each chapter ends at the next start, else at
 * totalDurationMs when that is later, else 0. Shared with the MP4 chpl parser.
 */
export const toChapters = (
  entries: [number, string][],
  totalDurationMs: number,
): DriveChapter[] => {
  const sorted = [...entries].sort((a, b) => a[0] - b[0]);
  return sorted.map(([startMs, title], index) => {
    const next = sorted[index + 1]?.[0];
    let endMs = 0;
    if (next !== undefined && next >= startMs) endMs = next;
    else if (totalDurationMs > startMs) endMs = totalDurationMs;
    return { index, title, startMs, endMs };
  });
};

export const parseChapterTxt = (text: string, totalDurationMs = 0): DriveChapter[] => {
  const cleaned = text.startsWith('﻿') ? text.slice(1) : text;
  const entries: [number, string][] = [];
  for (const rawLine of cleaned.split(/\r\n|\r|\n/)) {
    const line = rawLine.trim();
    if (!line) continue;
    const hms = HMS.exec(line);
    if (hms) {
      const title = hms[5]!.trim();
      const seconds = Number(hms[1]) * 3600 + Number(hms[2]) * 60 + Number(hms[3]);
      if (title) entries.push([seconds * 1000 + fractionMs(hms[4]), title]);
      continue;
    }
    const ms = MS.exec(line);
    if (ms) {
      const title = ms[4]!.trim();
      const seconds = Number(ms[1]) * 60 + Number(ms[2]);
      if (title) entries.push([seconds * 1000 + fractionMs(ms[3]), title]);
    }
  }
  return toChapters(entries, totalDurationMs);
};
