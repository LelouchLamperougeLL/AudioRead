// @vitest-environment node
import { describe, expect, it } from 'vitest';
import {
  buildSortKey,
  displayName,
  naturalSortKey,
  parseFolderName,
  parseMediaFileName,
  stripExtension,
} from '@/services/driveLibrary/metadata';

describe('parseFolderName', () => {
  it('parses author, year and title from real vault folder names', () => {
    const orwell = parseFolderName('[George Orwell; 1949] 1984');
    expect(orwell.author).toBe('George Orwell');
    expect(orwell.year).toBe('1949');
    expect(orwell.cleanTitle).toBe('1984');

    const hobb = parseFolderName('[Robin Hobb; 1995-2017] The Realm of the Elderlings');
    expect(hobb.author).toBe('Robin Hobb');
    expect(hobb.year).toBe('1995-2017');
    expect(hobb.cleanTitle).toBe('The Realm of the Elderlings');

    const liu = parseFolderName(
      "[Cixin Liu; 2006-2010] Remembrance of Earth's Past (Chinese꞉ 地球往事; Dìqiú Wǎngshì)",
    );
    expect(liu.author).toBe('Cixin Liu');
    expect(liu.year).toBe('2006-2010');
    expect(liu.cleanTitle.startsWith("Remembrance of Earth's Past")).toBe(true);
  });

  it('parses year-only and bracketless folder names with natural sorting', () => {
    const apprentice = parseFolderName("[1995] Assassin's Apprentice");
    expect(apprentice.author).toBeUndefined();
    expect(apprentice.year).toBe('1995');
    expect(apprentice.cleanTitle).toBe("Assassin's Apprentice");

    const arc2 = parseFolderName('ARC 2');
    const arc10 = parseFolderName('ARC 10');
    expect(arc2.author).toBeUndefined();
    expect(arc2.year).toBeUndefined();
    expect(arc2.sortKey < arc10.sortKey).toBe(true);
  });

  it('joins several authors when the last segment is not a year', () => {
    expect(parseFolderName('[Jane Austen; David M. Shapard] Pride').author).toBe(
      'Jane Austen; David M. Shapard',
    );
  });
});

describe('parseMediaFileName', () => {
  it('parses narrator and edition labels from file names', () => {
    const bray = parseMediaFileName('The Martian [R.C. Bray].m4b', 'Andy Weir');
    expect(bray.baseTitle).toBe('The Martian');
    expect(bray.editionLabel).toBe('R.C. Bray');

    const sfx = parseMediaFileName(
      'Ready Player One (SFX Enhanced) [Wil Wheaton].m4b',
      'Ernest Cline',
    );
    expect(sfx.baseTitle).toBe('Ready Player One');
    expect(sfx.editionLabel).toBe('SFX Enhanced · Wil Wheaton');

    expect(
      parseMediaFileName('Pride and Prejudice [Jane Austen].epub', 'Jane Austen').editionLabel,
    ).toBe('Jane Austen');
    expect(
      parseMediaFileName(
        'The Annotated Pride and Prejudice [Jane Austen; David M. Shapard].epub',
        'Jane Austen',
      ).editionLabel,
    ).toBe('Jane Austen; David M. Shapard');
  });

  it('drops the author tag when a qualifier exists and falls back to Standard', () => {
    expect(
      parseMediaFileName('Emma (Illustrated) [Jane Austen].epub', 'jane austen').editionLabel,
    ).toBe('Illustrated');
    expect(parseMediaFileName('Book.epub').editionLabel).toBe('Standard');
  });
});

describe('helpers', () => {
  it('strips the extension only when the dot is not first', () => {
    expect(stripExtension('a.b.txt')).toBe('a.b');
    expect(stripExtension('.hidden')).toBe('.hidden');
  });

  it('builds sort keys with a padded year and padded numbers', () => {
    expect(buildSortKey('1995-1997', 'Book 2')).toBe('1995_book 00002');
    expect(buildSortKey(undefined, 'X')).toBe('9999_x');
  });

  it('sorts "ARC 2" before "ARC 10" with naturalSortKey', () => {
    expect(naturalSortKey('ARC 2') < naturalSortKey('ARC 10')).toBe(true);
    expect(naturalSortKey('02_Chapter_2.mp3')).toBe('000002_chapter_000002.mp000003');
  });

  it('maps Drive-safe lookalike characters for display', () => {
    expect(displayName('Chinese꞉ a∕b')).toBe('Chinese: a/b');
  });
});
