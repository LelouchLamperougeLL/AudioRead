import { describe, expect, it } from 'vitest';
import { canonicalText } from '@/services/stalign/canonicalText';
import { parseXhtml, xhtml } from './helpers';

const bodyOf = (body: string) => parseXhtml(xhtml(body)).body;

describe('canonicalText', () => {
  it('collapses whitespace runs across nodes and trims the ends', () => {
    const body = bodyOf(
      '\n  <h1> Title\u00a0 </h1>\n<p>\tOne\u2009<b>two</b>\u3000\n three\ufeff </p>  ',
    );
    const ct = canonicalText(body);
    expect(ct.text).toBe('Title One two three');
  });

  it('skips script, style, noscript and template contents', () => {
    const body = bodyOf(
      '<p>a<script>var x = 1;</script>b<style>p{}</style>c<noscript>no</noscript>d<template>t</template>e</p>',
    );
    expect(canonicalText(body).text).toBe('abcde');
  });

  it('maps indices back to text nodes, using the first char of a collapsed run', () => {
    const body = bodyOf('<p><span class="capital">M</span>r. Jones,  \n<i>of</i> the farm.</p>');
    const ct = canonicalText(body);
    expect(ct.text).toBe('Mr. Jones, of the farm.');
    const m = ct.at(0);
    expect(m.node.data).toBe('M');
    expect(m.offset).toBe(0);
    const r = ct.at(1);
    expect(r.node.data).toBe('r. Jones,  \n');
    expect(r.offset).toBe(0);
    // The space after "Jones," is the first char of the run "  \n".
    const space = ct.at(ct.text.indexOf(', of') + 1);
    expect(space.node.data).toBe('r. Jones,  \n');
    expect(space.offset).toBe('r. Jones,'.length);
    const o = ct.at(ct.text.indexOf('of'));
    expect(o.node.data).toBe('of');
    expect(o.offset).toBe(0);
  });

  it('runs in linear time on a large section', () => {
    const para = '<p>Word word,  word\u00a0word. <b>Bold</b> text.\n</p>';
    const body = bodyOf(para.repeat(5000));
    const t0 = performance.now();
    const ct = canonicalText(body);
    const elapsed = performance.now() - t0;
    expect(ct.text.length).toBeGreaterThan(150_000);
    expect(elapsed).toBeLessThan(2000);
  });

  it('treats U+200B as whitespace', () => {
    expect(canonicalText(bodyOf('<p>a\u200bb\u200b\u200bc</p>')).text).toBe('a b c');
  });

  describe('rangeOf', () => {
    const ct = canonicalText(
      bodyOf(
        '<div id="d"><p id="p1">  <b>Hello</b> world </p><p id="p2"></p><p id="p3">Next</p></div>',
      ),
    );
    const doc = (id: string) => ct.at(0).node.ownerDocument.getElementById(id)!;

    it('returns the trimmed canonical span of a subtree', () => {
      expect(ct.text).toBe('Hello world Next');
      expect(ct.rangeOf(doc('p1'))).toEqual([0, 11]);
      expect(ct.rangeOf(doc('p3'))).toEqual([12, 16]);
      expect(ct.rangeOf(doc('d'))).toEqual([0, 16]);
    });

    it('returns null for a subtree without visible text', () => {
      expect(ct.rangeOf(doc('p2'))).toBeNull();
    });

    it('accepts a text node', () => {
      expect(ct.rangeOf(doc('p3').firstChild!)).toEqual([12, 16]);
    });
  });
});
