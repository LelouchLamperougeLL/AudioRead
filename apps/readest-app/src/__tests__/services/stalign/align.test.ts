import { describe, expect, it } from 'vitest';
import { alignSection } from '@/services/stalign/align';
import { readMarkedSection } from '@/services/stalign/markedEpub';
import { parseXhtml, sentence, xhtml } from './helpers';

const LONG =
  'The quick brown fox jumped over the lazy dog and kept running until the sun went down.';

const MARKED = xhtml(
  `<h1>${sentence('c-s0', 'Chapter I')}</h1>\n` +
    `<p>${sentence('c-s1', '<span class="capital">M</span>r. Jones locked the door. ')}` +
    `${sentence('c-s2', 'The\u00a0cat slept.')} ${sentence('c-s3', 'A bird sang.')}</p>\n` +
    `<p>${sentence('c-s4', LONG)}</p>\n` +
    `<ul><li>${sentence('c-s5', 'Last one.')}</li></ul>`,
);

const marked = readMarkedSection('OEBPS/Text/c.xhtml', MARKED);

describe('alignSection', () => {
  it('maps directly when the original has the same canonical text', () => {
    const original = parseXhtml(
      xhtml(
        '<h1>Chapter I</h1>\n<p><span class="capital">M</span>r. Jones locked the door. ' +
          `The\u00a0cat slept. A bird sang.</p>\n<p>${LONG}</p>\n<ul><li>Last one.</li></ul>`,
      ),
    );
    const before = original.documentElement.outerHTML;
    const ranges = alignSection(marked, original);
    expect(ranges.coverage).toBe(1);
    expect(ranges.get('c-s0')?.toString()).toBe('Chapter I');
    // Spans the capital's own text node and the rest of the sentence.
    expect(ranges.get('c-s1')?.toString()).toBe('Mr. Jones locked the door.');
    expect(ranges.get('c-s2')?.toString()).toBe('The\u00a0cat slept.');
    expect(ranges.get('c-s3')?.toString()).toBe('A bird sang.');
    expect(ranges.get('c-s4')?.toString()).toBe(LONG);
    expect(ranges.get('c-s5')?.toString()).toBe('Last one.');
    expect(ranges.get('missing')).toBeNull();
    // Cached, and the document is untouched.
    expect(ranges.get('c-s1')).toBe(ranges.get('c-s1'));
    expect(original.documentElement.outerHTML).toBe(before);
  });

  it('maps through whitespace and nbsp differences', () => {
    const original = parseXhtml(
      xhtml(
        '<div class="front">Copyright page</div>\n' +
          '<h1>\n  Chapter\u00a0I\n</h1><p><span class="capital">M</span>r.  Jones\n locked the door.' +
          `The cat   slept.\u2009A bird sang.</p><p>  ${LONG}\n</p><ul><li>Last\u00a0one.</li></ul>`,
      ),
    );
    const ranges = alignSection(marked, original);
    expect(ranges.coverage).toBe(1);
    expect(ranges.get('c-s0')?.toString()).toBe('Chapter\u00a0I');
    expect(ranges.get('c-s1')?.toString()).toBe('Mr.  Jones\n locked the door.');
    expect(ranges.get('c-s2')?.toString()).toBe('The cat   slept.');
    expect(ranges.get('c-s3')?.toString()).toBe('A bird sang.');
    expect(ranges.get('c-s5')?.toString()).toBe('Last\u00a0one.');
  });

  it('maps an edited sentence to null and keeps mapping later ones', () => {
    const original = parseXhtml(
      xhtml(
        '<h1>Chapter I</h1><p><span class="capital">M</span>r. Jones locked the door. ' +
          'The dog slept. A bird sang.</p>' +
          // Same first 28 chars, edited tail: found by its prefix.
          `<p>${LONG.slice(0, 40)} and stopped.</p><ul><li>Last one.</li></ul>`,
      ),
    );
    const ranges = alignSection(marked, original);
    expect(ranges.get('c-s2')).toBeNull();
    expect(ranges.get('c-s3')?.toString()).toBe('A bird sang.');
    // Prefix match assumes the marked length, clamped to the stream.
    expect(ranges.get('c-s4')?.toString().startsWith(LONG.slice(0, 28))).toBe(true);
    expect(ranges.get('c-s5')?.toString()).toBe('Last one.');
    expect(ranges.coverage).toBeCloseTo(5 / 6);
  });

  it('reports zero coverage when nothing matches', () => {
    const original = parseXhtml(xhtml('<p>Entirely different words.</p>'));
    const ranges = alignSection(marked, original);
    expect(ranges.coverage).toBe(0);
    expect(ranges.get('c-s0')).toBeNull();
  });
});

/** A one-sentence-per-paragraph section: ids `c-s0`..; the marked and original texts per index. */
const paragraphs = (texts: string[]): string =>
  texts.map((t, i) => `<p>${sentence(`c-s${i}`, t)}</p>`).join('\n');
const plain = (texts: string[]): string => texts.map((t) => `<p>${t}</p>`).join('\n');

describe('alignSection: no cascade after an edited stretch (D1)', () => {
  const TAIL = ' paragraph text that is long enough to take about eighty characters here.';
  const count = 40;
  const marked40 = readMarkedSection(
    'c.xhtml',
    xhtml(paragraphs(Array.from({ length: count }, (_, i) => `Alpha${i}${TAIL}`))),
  );

  it('maps an unchanged sentence after more than 3000 chars of edited ones', () => {
    // Sentences 1..38 change their first word (and length); 0 and 39 are untouched.
    const original = parseXhtml(
      xhtml(
        plain(
          Array.from({ length: count }, (_, i) =>
            i === 0 || i === count - 1 ? `Alpha${i}${TAIL}` : `Replaced${i}${TAIL}`,
          ),
        ),
      ),
    );
    const ranges = alignSection(marked40, original);
    expect(ranges.coverage).toBe(2 / count);
    expect(ranges.get('c-s0')?.toString()).toBe(`Alpha0${TAIL}`);
    expect(ranges.get('c-s1')).toBeNull();
    expect(ranges.get('c-s38')).toBeNull();
    expect(ranges.get('c-s39')?.toString()).toBe(`Alpha39${TAIL}`);
  });

  it('does not look for a sentence further than its window from where it should be', () => {
    // 4000 chars inserted before the second sentence: out of reach for every later sentence.
    const original = parseXhtml(
      xhtml(
        plain([
          `Alpha0${TAIL}`,
          'Inserted words. '.repeat(250),
          ...Array.from({ length: count - 1 }, (_, i) => `Alpha${i + 1}${TAIL}`),
        ]),
      ),
    );
    const ranges = alignSection(marked40, original);
    expect(ranges.get('c-s0')?.toString()).toBe(`Alpha0${TAIL}`);
    expect(ranges.get('c-s1')).toBeNull();
    expect(ranges.coverage).toBe(1 / count);
  });

  it('folds curly quotes and dashes so a punctuation transform still maps everything', () => {
    const straight = (i: number) => `He said "w${i}" - then left the room, don't ask.`;
    const curly = (i: number) =>
      `He said \u201cw${i}\u201d \u2013 then left the room, don\u2019t ask.`;
    const idx = Array.from({ length: 60 }, (_, i) => i);
    const m = readMarkedSection(
      'c.xhtml',
      xhtml(paragraphs([...idx.map(straight), 'Final line here.'])),
    );
    const original = parseXhtml(xhtml(plain([...idx.map(curly), 'Final line here.'])));
    const ranges = alignSection(m, original);
    expect(ranges.coverage).toBe(1);
    expect(ranges.get('c-s5')?.toString()).toBe(curly(5));
    expect(ranges.get('c-s60')?.toString()).toBe('Final line here.');
  });

  it('folds on the sequential path too, and keeps mapping after a changed sentence', () => {
    const straight = (i: number) => `He said "w${i}" - then left the room, don't ask.`;
    const curly = (i: number) =>
      `He said \u201cw${i}\u201d \u2013 then left the room, don\u2019t ask.`;
    const idx = Array.from({ length: 60 }, (_, i) => i);
    const m = readMarkedSection(
      'c.xhtml',
      xhtml(paragraphs([...idx.map(straight), 'Final line here.'])),
    );
    const original = parseXhtml(
      xhtml(plain([...idx.map((i) => (i === 3 ? 'Altered.' : curly(i))), 'Final line here.'])),
    );
    const ranges = alignSection(m, original);
    expect(ranges.get('c-s3')).toBeNull();
    expect(ranges.get('c-s4')?.toString()).toBe(curly(4));
    expect(ranges.get('c-s60')?.toString()).toBe('Final line here.');
    expect(ranges.coverage).toBe(60 / 61);
  });

  it('maps a section with a section-wide single quote and dash fold exactly', () => {
    const m = readMarkedSection(
      'c.xhtml',
      xhtml(`<p>${sentence('c-s0', `It's a "test" - ok.`)}</p>`),
    );
    const original = parseXhtml(xhtml('<p>It\u2018s a \u00abtest\u00bb \u2014 ok.</p>'));
    const ranges = alignSection(m, original);
    expect(ranges.coverage).toBe(1);
    expect(ranges.get('c-s0')?.toString()).toBe('It\u2018s a \u00abtest\u00bb \u2014 ok.');
  });
});

describe('alignSection: prefix matches do not overlap the next sentence (D5)', () => {
  const pair = (first: string) =>
    readMarkedSection(
      'c.xhtml',
      xhtml(`<p>${sentence('c-s0', first)} ${sentence('c-s1', 'Next sentence.')}</p>`),
    );

  it('clamps a rendered sentence shorter than the marked one before the next sentence', () => {
    const m = pair('Twenty-eight chars of prefix and then the marked tail is long.');
    const ranges = alignSection(
      m,
      parseXhtml(xhtml('<p>Twenty-eight chars of prefix cut. Next sentence.</p>')),
    );
    expect(ranges.get('c-s0')?.toString()).toBe('Twenty-eight chars of prefix cut.');
    expect(ranges.get('c-s1')?.toString()).toBe('Next sentence.');
    expect(ranges.coverage).toBe(1);
  });

  it('cuts a rendered sentence longer than the marked one at the marked length', () => {
    const m = pair('Twenty-eight chars of prefix ok.');
    const ranges = alignSection(
      m,
      parseXhtml(
        xhtml(
          '<p>Twenty-eight chars of prefix and then a much longer tail goes on. Next sentence.</p>',
        ),
      ),
    );
    expect(ranges.get('c-s0')?.toString()).toBe('Twenty-eight chars of prefix and');
    expect(ranges.get('c-s1')?.toString()).toBe('Next sentence.');
  });

  it('clamps the edited sentence of the shared fixture before the list item that follows', () => {
    const original = parseXhtml(
      xhtml(
        '<h1>Chapter I</h1><p><span class="capital">M</span>r. Jones locked the door. ' +
          'The dog slept. A bird sang.</p>' +
          `<p>${LONG.slice(0, 40)} and stopped.</p><ul><li>Last one.</li></ul>`,
      ),
    );
    const ranges = alignSection(marked, original);
    expect(ranges.get('c-s4')?.toString()).toBe(`${LONG.slice(0, 40)} and stopped.`);
    expect(ranges.get('c-s5')?.toString()).toBe('Last one.');
  });

  it('keeps mapping the next sentence after a prefix match (the cursor moves by the prefix)', () => {
    const m = pair('Twenty-eight chars of prefix and then the marked tail is long.');
    const ranges = alignSection(
      m,
      parseXhtml(xhtml('<p>Twenty-eight chars of prefix. Next sentence.</p>')),
    );
    expect(ranges.get('c-s0')?.toString()).toBe('Twenty-eight chars of prefix.');
    expect(ranges.get('c-s1')?.toString()).toBe('Next sentence.');
  });
});

describe('alignSection: the cursor after a prefix match', () => {
  it('resumes after the prefix, so an earlier copy of the next sentence is not taken', () => {
    const m = readMarkedSection(
      'c.xhtml',
      xhtml(
        `<p>${sentence('c-s0', 'Twenty-eight chars of prefix and then the marked tail is long.')} ` +
          `${sentence('c-s1', 'Next sentence.')}</p>`,
      ),
    );
    const original = parseXhtml(
      xhtml(
        '<p id="a">Next sentence.</p><p id="b">Twenty-eight chars of prefix cut. Next sentence.</p>',
      ),
    );
    const ranges = alignSection(m, original);
    expect(ranges.get('c-s0')?.toString()).toBe('Twenty-eight chars of prefix cut.');
    const next = ranges.get('c-s1');
    expect(next?.toString()).toBe('Next sentence.');
    expect(next?.startContainer.parentElement?.id).toBe('b');
  });
});

describe('alignSection: edge cases', () => {
  it('reports full coverage for a section with no sentences', () => {
    const m = readMarkedSection('c.xhtml', xhtml('<p>Nothing marked here.</p>'));
    const ranges = alignSection(m, parseXhtml(xhtml('<p>Nothing marked here.</p>')));
    expect(ranges.coverage).toBe(1);
    expect(ranges.get('any')).toBeNull();
  });

  it('uses the body of an original whose body getter is null', () => {
    // The title repeats the first sentence: with the whole <html> as the stream the
    // sentence would map into <title>.
    const m = readMarkedSection(
      'c.xhtml',
      xhtml(`<h1>${sentence('c-s0', 'Chapter I')}</h1><p>Text.</p>`),
    );
    const original = new DOMParser().parseFromString(
      '<html><head><title>Chapter I</title></head><body><h1>Chapter I</h1><p>Text.</p></body></html>',
      'application/xml',
    );
    expect(original.body).toBeNull();
    const range = alignSection(m, original).get('c-s0');
    expect(range?.toString()).toBe('Chapter I');
    expect(range?.startContainer.parentElement?.localName).toBe('h1');
  });
});

describe('alignSection: ranges after the document changes (D7)', () => {
  const m = readMarkedSection(
    'c.xhtml',
    xhtml(
      `<p id="p">${sentence('c-s0', 'Alpha beta gamma.')} ${sentence('c-s1', 'Delta epsilon.')}</p>`,
    ),
  );
  const fresh = () => parseXhtml(xhtml('<p id="p">Alpha beta gamma. Delta epsilon.</p>'));

  it('returns null instead of throwing when a text node was split', () => {
    const doc = fresh();
    const ranges = alignSection(m, doc);
    expect(ranges.get('c-s0')?.toString()).toBe('Alpha beta gamma.');
    (doc.getElementById('p')!.firstChild as Text).splitText(5);
    expect(() => ranges.get('c-s0')).not.toThrow();
    expect(ranges.get('c-s0')).toBeNull();
    expect(ranges.get('c-s1')).toBeNull();
  });

  it('returns null for a range never built before the split', () => {
    const doc = fresh();
    const ranges = alignSection(m, doc);
    (doc.getElementById('p')!.firstChild as Text).splitText(5);
    expect(ranges.get('c-s1')).toBeNull();
  });

  it('returns null when the text node was removed from the document', () => {
    const doc = fresh();
    const ranges = alignSection(m, doc);
    expect(ranges.get('c-s1')).not.toBeNull();
    doc.getElementById('p')!.remove();
    expect(ranges.get('c-s1')).toBeNull();
    expect(ranges.get('c-s0')).toBeNull();
  });
});
