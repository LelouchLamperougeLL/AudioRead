import { describe, expect, it } from 'vitest';
import { bodyOf, readMarkedEpub, readMarkedSection } from '@/services/stalign/markedEpub';
import { StalignFormatError } from '@/services/stalign/types';
import { sentence, xhtml, zipOf } from './helpers';

const CHAPTER = xhtml(
  `<h1>${sentence('c1.xhtml-s0', 'Chapter One')}</h1>\n` +
    `<p>${sentence('c1.xhtml-s1', '<span class="capital">T</span>he hen sat. ')}` +
    `${sentence('c1.xhtml-s2', ' The fox  waited.\n')}</p>\n` +
    `<ul><li>${sentence('c1.xhtml-s3', 'First item.')}</li>` +
    `<li>${sentence('c1.xhtml-s4', 'Second item.')}</li></ul>` +
    `<p><span id="not-a-sentence">Plain.</span></p>`,
);

describe('readMarkedSection', () => {
  const section = readMarkedSection('OEBPS/Text/c1.xhtml', CHAPTER);

  it('reads the section text and every sentence span in order', () => {
    expect(section.href).toBe('OEBPS/Text/c1.xhtml');
    expect(section.text).toBe(
      'Chapter One The hen sat. The fox waited. First item.Second item.Plain.',
    );
    expect(section.sentences.map((s) => s.id)).toEqual([
      'c1.xhtml-s0',
      'c1.xhtml-s1',
      'c1.xhtml-s2',
      'c1.xhtml-s3',
      'c1.xhtml-s4',
    ]);
  });

  it('trims each sentence and indexes it into the section stream', () => {
    const texts = section.sentences.map((s) => s.text);
    expect(texts).toEqual([
      'Chapter One',
      'The hen sat.',
      'The fox waited.',
      'First item.',
      'Second item.',
    ]);
    for (const s of section.sentences) {
      expect(section.text.slice(s.start, s.end)).toBe(s.text);
    }
  });

  it('groups sentences by their block ancestor', () => {
    const [h1, p1, p2, li1, li2] = section.sentences.map((s) => s.block);
    expect(p1).toBe(p2);
    expect(new Set([h1, p1, li1, li2]).size).toBe(4);
    expect(h1!).toBeLessThan(p1!);
    expect(p1!).toBeLessThan(li1!);
    expect(li1!).toBeLessThan(li2!);
  });

  it('falls back to the HTML parser when the XHTML is not well-formed', () => {
    const html = xhtml(`<p>${sentence('x-s0', 'A&nbsp;b.')}<br></p>`);
    const s = readMarkedSection('x.xhtml', html);
    expect(s.text).toBe('A b.');
    expect(s.sentences).toEqual([{ id: 'x-s0', text: 'A b.', start: 0, end: 4, block: 2 }]);
  });
});

describe('readMarkedEpub', () => {
  it('returns the text of every (x)html entry', async () => {
    const bytes = await zipOf([
      ['mimetype', 'application/epub+zip'],
      ['OEBPS/content.opf', '<package/>'],
      ['OEBPS/Text/c1.xhtml', CHAPTER],
      ['OEBPS/Text/c2.html', '<p>two</p>'],
      ['OEBPS/Text/c3.htm', '\ufeff<p>three</p>'],
      ['OEBPS/style.css', 'p{}'],
    ]);
    const map = await readMarkedEpub(bytes);
    expect([...map.keys()].sort()).toEqual([
      'OEBPS/Text/c1.xhtml',
      'OEBPS/Text/c2.html',
      'OEBPS/Text/c3.htm',
    ]);
    expect(map.get('OEBPS/Text/c1.xhtml')).toBe(CHAPTER);
    expect(map.get('OEBPS/Text/c3.htm')).toBe('<p>three</p>');
  });
});

const ids = (markup: string): string[] =>
  readMarkedSection('x.xhtml', xhtml(markup)).sentences.map((s) => s.id);

describe('readMarkedSection: sentence detection', () => {
  it('detects a span by its epub:type alone, whatever its id', () => {
    const s = readMarkedSection(
      'x.xhtml',
      xhtml(
        `<p>${sentence('sent12', 'Twelve.')} <span id="sent13">Plain id.</span> ` +
          `<span epub:type="storyteller:sentence-span">No id.</span></p>`,
      ),
    );
    expect(s.sentences.map((x) => [x.id, x.text])).toEqual([['sent12', 'Twelve.']]);
  });

  it('uses the -sN id fallback only when no element has a sentence epub:type', () => {
    expect(ids('<p><span id="a-s0">One.</span> <span id="a-s1">Two.</span></p>')).toEqual([
      'a-s0',
      'a-s1',
    ]);
    expect(ids(`<p>${sentence('sent0', 'One.')} <span id="a-s1">Two.</span></p>`)).toEqual([
      'sent0',
    ]);
  });

  it('applies the -sN id fallback to span elements only', () => {
    expect(
      ids('<div id="part-s1">Div.</div><p id="p-s2">Para.</p><span id="x-s3">Span.</span>'),
    ).toEqual(['x-s3']);
  });

  it('skips a container whose id looks like a sentence id', () => {
    const s = readMarkedSection(
      'x.xhtml',
      xhtml(
        '<section><span id="part-s1"><span id="c-s0">Alpha beta.</span> ' +
          '<span id="c-s1">Delta.</span></span></section>',
      ),
    );
    expect(s.sentences.map((x) => [x.id, x.text])).toEqual([
      ['c-s0', 'Alpha beta.'],
      ['c-s1', 'Delta.'],
    ]);
  });

  it('skips a sentence element that contains another sentence element', () => {
    const s = readMarkedSection(
      'x.xhtml',
      xhtml(`<p>${sentence('x-s0', `${sentence('c-s1', 'Inner.')} Outer tail.`)}</p>`),
    );
    expect(s.sentences.map((x) => [x.id, x.text])).toEqual([['c-s1', 'Inner.']]);
  });

  it('skips empty and whitespace-only sentence spans', () => {
    const s = readMarkedSection(
      'x.xhtml',
      xhtml(
        `<p>${sentence('a-s0', '')}${sentence('a-s1', ' \u00a0 ')}` +
          `${sentence('a-s2', '<i></i>')}${sentence('a-s3', 'Real.')}</p>`,
      ),
    );
    expect(s.sentences.map((x) => x.id)).toEqual(['a-s3']);
  });

  it('reports no sentences for a section without any', () => {
    const s = readMarkedSection('x.xhtml', xhtml('<p>Just text.</p>'));
    expect(s.text).toBe('Just text.');
    expect(s.sentences).toEqual([]);
  });
});

describe('readMarkedSection: paragraph numbers', () => {
  const blocksOf = (markup: string): number[] =>
    readMarkedSection('x.xhtml', xhtml(markup)).sentences.map((s) => s.block);

  it('gives text around a nested block three different paragraphs', () => {
    const b = blocksOf(
      `<div>${sentence('a-s0', 'Intro.')}<p>${sentence('a-s1', 'Para.')}</p>${sentence('a-s2', 'Outro.')}</div>`,
    );
    expect(new Set(b).size).toBe(3);
    expect(b[0]!).toBeLessThan(b[1]!);
    expect(b[1]!).toBeLessThan(b[2]!);
  });

  it('starts a new paragraph at every <br>', () => {
    const b = blocksOf(
      `<div>${sentence('a-s0', 'One.')}<br/>${sentence('a-s1', 'Two.')}<br/>${sentence('a-s2', 'Three.')}</div>`,
    );
    expect(new Set(b).size).toBe(3);
    expect(b[0]!).toBeLessThan(b[1]!);
    expect(b[1]!).toBeLessThan(b[2]!);
  });

  it('numbers blocks in document order from the body, counting enters and leaves', () => {
    // body enter = 1, p enter = 2, p leave = 3, p enter = 4.
    expect(
      blocksOf(`<p>${sentence('a-s0', 'One.')}</p><p>${sentence('a-s1', 'Two.')}</p>`),
    ).toEqual([2, 4]);
  });

  it('keeps sentences of the same paragraph together', () => {
    const b = blocksOf(`<p>${sentence('a-s0', 'One.')} ${sentence('a-s1', 'Two.')}</p>`);
    expect(b[0]).toBe(b[1]);
  });
});

describe('readMarkedEpub: corrupt and oversized archives', () => {
  it('throws StalignFormatError for bytes that are not a zip', async () => {
    await expect(readMarkedEpub(new Uint8Array([1, 2, 3]))).rejects.toBeInstanceOf(
      StalignFormatError,
    );
  });

  it('rejects an (x)html entry over 16 MB', async () => {
    const bytes = await zipOf([['OEBPS/Text/big.xhtml', ' '.repeat(16 * 1024 * 1024 + 1)]]);
    await expect(readMarkedEpub(bytes)).rejects.toBeInstanceOf(StalignFormatError);
    await expect(readMarkedEpub(bytes)).rejects.toThrow(/too large/);
  });
});

describe('bodyOf', () => {
  it('finds the body of a document whose body getter is null', () => {
    const doc = new DOMParser().parseFromString(
      '<html><head><title>Title</title></head><body><p>Text</p></body></html>',
      'application/xml',
    );
    expect(doc.body).toBeNull();
    expect(bodyOf(doc).localName).toBe('body');
  });

  it('falls back to the document element when there is no body', () => {
    const doc = new DOMParser().parseFromString('<root>x</root>', 'application/xml');
    expect(bodyOf(doc)).toBe(doc.documentElement);
  });
});
