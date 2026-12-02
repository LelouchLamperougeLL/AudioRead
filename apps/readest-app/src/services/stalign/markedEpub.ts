import { configureZip } from '@/utils/zip';
import { canonicalText } from './canonicalText';
import { stripBom } from './manifest';
import { type MarkedSection, type MarkedSentence, StalignFormatError } from './types';

const OPS_NS = 'http://www.idpf.org/2007/ops';
const HTML_ENTRY = /\.(xhtml|html|htm)$/i;
const SENTENCE_ID = /-s\d+$/;

/** Block elements that delimit a paragraph for paragraph-level rewind. */
const BLOCKS = new Set([
  'p',
  'h1',
  'h2',
  'h3',
  'h4',
  'h5',
  'h6',
  'li',
  'blockquote',
  'dd',
  'dt',
  'figcaption',
  'pre',
  'td',
  'th',
  'caption',
  'div',
  'section',
  'article',
  'aside',
  'header',
  'footer',
  'body',
]);

/** Largest (x)html entry of a marked EPUB that is inflated, in bytes. */
const MAX_HTML_BYTES = 16 * 1024 * 1024;

const asFormatError = (e: unknown): StalignFormatError =>
  e instanceof StalignFormatError
    ? e
    : new StalignFormatError(
        `marked epub: not a readable archive (${e instanceof Error ? e.message : 'unknown error'})`,
      );

/** Text of every (x)html entry of a marked EPUB, by zip entry name. */
export async function readMarkedEpub(bytes: Uint8Array): Promise<Map<string, string>> {
  await configureZip();
  const { ZipReader, Uint8ArrayReader, TextWriter } = await import('@zip.js/zip.js');
  const reader = new ZipReader(new Uint8ArrayReader(bytes));
  try {
    const out = new Map<string, string>();
    for (const entry of await reader.getEntries()) {
      if (entry.directory || !HTML_ENTRY.test(entry.filename)) continue;
      if (entry.uncompressedSize > MAX_HTML_BYTES) {
        throw new StalignFormatError(
          `marked epub: entry "${entry.filename}" is too large (${entry.uncompressedSize} bytes)`,
        );
      }
      out.set(entry.filename, stripBom(await entry.getData(new TextWriter())));
    }
    return out;
  } catch (e) {
    throw asFormatError(e);
  } finally {
    await reader.close().catch(() => undefined);
  }
}

/** Parses XHTML, falling back to the HTML parser when it is not well-formed. */
export function parseSectionDocument(markup: string): Document {
  const parser = new DOMParser();
  const xml = parser.parseFromString(stripBom(markup), 'application/xhtml+xml');
  if (xml.getElementsByTagName('parsererror').length === 0) return xml;
  return parser.parseFromString(stripBom(markup), 'text/html');
}

export const bodyOf = (doc: Document): Element =>
  doc.body ??
  doc.getElementsByTagNameNS('http://www.w3.org/1999/xhtml', 'body')[0] ??
  doc.getElementsByTagName('body')[0] ??
  doc.documentElement;

const typeOf = (el: Element): string =>
  el.getAttributeNS(OPS_NS, 'type') || el.getAttribute('epub:type') || '';

const hasSentenceType = (el: Element): boolean => typeOf(el).includes('sentence');

/**
 * The sentence elements of a section, in document order: elements with a
 * sentence epub:type, or, when none has one, spans whose id ends in -sN.
 * An element that contains another candidate is a container, not a sentence.
 */
function sentenceElements(body: Element): Element[] {
  const all = Array.from(body.getElementsByTagName('*'));
  const byType = all.some(hasSentenceType);
  const candidates = all.filter((el) =>
    byType
      ? el.id !== '' && hasSentenceType(el)
      : el.localName.toLowerCase() === 'span' && SENTENCE_ID.test(el.id),
  );
  const isCandidate = new Set(candidates);
  const containers = new Set<Element>();
  for (const el of candidates) {
    for (let p = el.parentElement; p && p !== body; p = p.parentElement) {
      if (isCandidate.has(p)) {
        if (containers.has(p)) break;
        containers.add(p);
      }
    }
  }
  return candidates.filter((el) => !containers.has(el));
}

/**
 * Paragraph number of each given element: a document-order counter that steps
 * on entering and on leaving a block element and at every <br>, read where the
 * element starts. Text around a nested block, or on either side of a <br>, is
 * therefore a paragraph of its own.
 */
function paragraphNumbers(body: Element, wanted: Set<Element>): Map<Element, number> {
  const numbers = new Map<Element, number>();
  let counter = 0;
  const enter = (el: Element) => {
    const name = el.localName.toLowerCase();
    if (BLOCKS.has(name) || name === 'br') counter++;
    if (wanted.has(el)) numbers.set(el, counter);
  };
  const leave = (el: Element) => {
    if (BLOCKS.has(el.localName.toLowerCase())) counter++;
  };

  let el: Element = body;
  enter(el);
  for (let done = false; !done; ) {
    if (el.firstElementChild) {
      el = el.firstElementChild;
      enter(el);
      continue;
    }
    for (let cur: Element = el; ; ) {
      leave(cur);
      if (cur === body) {
        done = true;
        break;
      }
      const next: Element | null = cur.nextElementSibling;
      if (next) {
        el = next;
        enter(el);
        break;
      }
      cur = cur.parentElement ?? body;
    }
  }
  return numbers;
}

/**
 * Reads a sentence-marked section: its canonical text and each sentence
 * span's place in it, with the paragraph (block) it belongs to.
 */
export function readMarkedSection(href: string, xhtml: string): MarkedSection {
  const doc = parseSectionDocument(xhtml);
  const body = bodyOf(doc);
  const canonical = canonicalText(body);

  const elements = sentenceElements(body);
  const blocks = paragraphNumbers(body, new Set(elements));

  const sentences: MarkedSentence[] = [];
  for (const el of elements) {
    const range = canonical.rangeOf(el);
    // A span with no visible text cannot be highlighted or aligned.
    if (!range) continue;
    const [start, end] = range;
    sentences.push({
      id: el.id,
      text: canonical.text.slice(start, end),
      start,
      end,
      block: blocks.get(el) ?? -1,
    });
  }
  return { href, text: canonical.text, sentences };
}
