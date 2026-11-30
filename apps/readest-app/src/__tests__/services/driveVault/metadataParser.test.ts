// @vitest-environment node
import { describe, expect, it } from 'vitest';
import {
  fileExtension,
  naturalSortKey,
  parseFolderName,
  parseMediaFileName,
  stripExtension,
} from '@/services/driveVault/metadataParser';

describe('metadataParser', () => {
  it('parses [Author; Year] Title folders', () => {
    const meta = parseFolderName('[Brandon Sanderson; 2010] The Way of Kings');
    expect(meta.author).toBe('Brandon Sanderson');
    expect(meta.year).toBe('2010');
    expect(meta.cleanTitle).toBe('The Way of Kings');
    expect(meta.sortKey.startsWith('2010::')).toBe(true);
  });

  it('parses [Year] Title, [Author] Title, and bare folder names', () => {
    const yearOnly = parseFolderName('[1965] Dune');
    expect(yearOnly.author).toBeNull();
    expect(yearOnly.year).toBe('1965');
    expect(yearOnly.cleanTitle).toBe('Dune');

    const authorOnly = parseFolderName('[Frank Herbert] Dune Messiah');
    expect(authorOnly.author).toBe('Frank Herbert');
    expect(authorOnly.year).toBeNull();
    expect(authorOnly.cleanTitle).toBe('Dune Messiah');

    const bare = parseFolderName('Children of Dune');
    expect(bare.author).toBeNull();
    expect(bare.year).toBeNull();
    expect(bare.cleanTitle).toBe('Children of Dune');
  });

  it('extracts narrator/edition labels and elides redundant author tags', () => {
    const narrated = parseMediaFileName(
      'Project Hail Mary (Unabridged) [Ray Porter].m4b',
      'Andy Weir',
    );
    expect(narrated.baseTitle).toBe('Project Hail Mary');
    expect(narrated.editionLabel).toBe('Unabridged · Ray Porter');
    expect(narrated.bracketTag).toBe('Ray Porter');

    const redundant = parseMediaFileName('Foundation [Isaac Asimov].epub', 'Isaac Asimov');
    expect(redundant.baseTitle).toBe('Foundation');
    expect(redundant.editionLabel).toBe('Foundation [Isaac Asimov]');
  });

  it('computes natural zero-padded sort keys and extension helpers', () => {
    expect(naturalSortKey('Part 2.mp3') < naturalSortKey('Part 10.mp3')).toBe(true);
    expect(stripExtension('book.marked.epub')).toBe('book.marked');
    expect(fileExtension('Book.M4B')).toBe('m4b');
    expect(fileExtension('README')).toBe('');
  });
});
