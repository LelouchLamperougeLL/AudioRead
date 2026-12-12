import { type CanonicalText, canonicalText } from './canonicalText';
import { bodyOf } from './markedEpub';
import type { MarkedSection, SentenceRanges } from './types';

/** Characters of a sentence used to find it when the full text is not found. */
const PREFIX_LENGTH = 28;
const MIN_WINDOW = 3000;

const SINGLE_QUOTES = /[\u2018\u2019\u201a\u201b\u2032\u00b4`]/g;
const DOUBLE_QUOTES = /[\u201c\u201d\u201e\u201f\u2033\u00ab\u00bb]/g;
const DASHES = /[\u2010\u2011\u2012\u2013\u2014\u2015\u2212]/g;

/**
 * Compare-only folding of typographic quotes and dashes to ASCII. Every
 * character maps to exactly one character, so indices stay valid and the
 * Ranges can still be built from the original text nodes.
 */
const fold = (text: string): string =>
  text.replace(SINGLE_QUOTES, "'").replace(DOUBLE_QUOTES, '"').replace(DASHES, '-');

const findInWindow = (haystack: string, needle: string, from: number, window: number): number => {
  const slice = haystack.slice(from, from + window + needle.length);
  const i = slice.indexOf(needle);
  return i < 0 ? -1 : from + i;
};

/**
 * Locates each sentence of a marked section in the original document the
 * user reads. Ranges are built on first use and cached; the document is never
 * modified (its DOM is what CFIs are computed against).
 */
export function alignSection(marked: MarkedSection, doc: Document): SentenceRanges {
  const body = bodyOf(doc);
  const canonical: CanonicalText = canonicalText(body);
  const stream = fold(canonical.text);
  const offsets = new Map<string, [start: number, end: number]>();

  if (stream === fold(marked.text)) {
    for (const s of marked.sentences) {
      if (s.end > s.start) offsets.set(s.id, [s.start, s.end]);
    }
  } else {
    const prefixMatched = new Set<string>();
    // End of the last match in the stream; later sentences are searched from here on.
    let cursor = 0;
    // How far the stream has drifted from the marked text at the last match.
    let delta = 0;
    for (const s of marked.sentences) {
      const text = fold(s.text);
      const length = text.length;
      if (length === 0) continue;
      const window = Math.max(MIN_WINDOW, 4 * length);
      const from = Math.max(cursor, s.start + delta - Math.floor(window / 2));
      const at = findInWindow(stream, text, from, window);
      if (at >= 0) {
        offsets.set(s.id, [at, at + length]);
        cursor = at + length;
        delta = at - s.start;
        continue;
      }
      if (length > PREFIX_LENGTH) {
        const pos = findInWindow(stream, text.slice(0, PREFIX_LENGTH), from, window);
        if (pos >= 0) {
          offsets.set(s.id, [pos, Math.min(pos + length, stream.length)]);
          prefixMatched.add(s.id);
          // The edited sentence's real length is unknown: resume searching
          // right after the prefix so a shortened sentence can't hide the next.
          cursor = pos + PREFIX_LENGTH;
          delta = pos - s.start;
        }
      }
    }

    // A prefix match assumed the marked length: keep it from running into the
    // next mapped sentence.
    if (prefixMatched.size > 0) {
      const inOrder = [...offsets].sort((a, b) => a[1][0] - b[1][0]);
      inOrder.forEach(([id, span], i) => {
        const next = inOrder[i + 1];
        if (!prefixMatched.has(id) || !next) return;
        let limit = next[1][0];
        while (limit > span[0] && stream[limit - 1] === ' ') limit--;
        if (limit > span[0] && limit < span[1]) span[1] = limit;
      });
    }
  }

  const total = marked.sentences.length;
  const mapped = marked.sentences.reduce((n, s) => n + (offsets.has(s.id) ? 1 : 0), 0);
  const cache = new Map<string, Range>();

  return {
    coverage: total === 0 ? 1 : mapped / total,
    get(id: string): Range | null {
      const span = offsets.get(id);
      if (!span) return null;
      const start = canonical.at(span[0]);
      const last = canonical.at(span[1] - 1);
      // The document may have changed since alignment: never throw from here.
      if (
        !start.node.isConnected ||
        !last.node.isConnected ||
        start.offset > start.node.length ||
        last.offset + 1 > last.node.length
      ) {
        cache.delete(id);
        return null;
      }
      const cached = cache.get(id);
      if (cached) return cached;
      try {
        const range = doc.createRange();
        range.setStart(start.node, start.offset);
        range.setEnd(last.node, last.offset + 1);
        cache.set(id, range);
        return range;
      } catch {
        return null;
      }
    },
  };
}
