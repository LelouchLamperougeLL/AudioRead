/**
 * Folder and file name parsing for the Drive library, ported from AudioRead 1.x
 * BookMetadataParser. Folder names look like `[Author; 1995] Title`; media files
 * like `Title (Qualifier) [Narrator].m4b`.
 */

const LEADING_BRACKET = /^\[([^\]]+)]\s*(.+)$/;
const TRAILING_BRACKET = /^(.*?)\s*\[([^\]]+)]\s*$/;
const PARENTHETICAL = /\(([^)]+)\)\s*$/;
const YEAR = /^\d{4}(?:\s*-\s*\d{4})?$/;

export interface ParsedFolderName {
  cleanTitle: string;
  author?: string;
  year?: string;
  sortKey: string;
}

export interface ParsedMediaFileName {
  baseTitle: string;
  editionLabel: string;
}

const sameText = (a: string, b: string) => a.toLowerCase() === b.toLowerCase();

export const stripExtension = (fileName: string): string => {
  const dot = fileName.lastIndexOf('.');
  return dot > 0 ? fileName.slice(0, dot) : fileName;
};

export const buildSortKey = (year: string | undefined, title: string): string => {
  const yearPart = year ? year.slice(0, 4).padStart(4, '0') : '9999';
  return `${yearPart}_${title.toLowerCase().replace(/\d+/g, (d) => d.padStart(5, '0'))}`;
};

export const naturalSortKey = (name: string): string =>
  name.toLowerCase().replace(/\d+/g, (d) => d.padStart(6, '0'));

/** Maps the lookalikes Drive users put in names (`꞉`, `∕`) back to `:` and `/`; display only. */
export const displayName = (text: string): string => text.replace(/꞉/g, ':').replace(/∕/g, '/');

export const parseFolderName = (raw: string): ParsedFolderName => {
  const trimmed = raw.trim();
  const match = LEADING_BRACKET.exec(trimmed);
  if (!match) return { cleanTitle: trimmed, sortKey: buildSortKey(undefined, trimmed) };

  const title = match[2]!.trim() || trimmed;
  const segments = match[1]!
    .split(';')
    .map((s) => s.trim())
    .filter(Boolean);
  let author: string | undefined;
  let year: string | undefined;
  const last = segments[segments.length - 1];
  if (last !== undefined && YEAR.test(last)) {
    year = last;
    author = segments.slice(0, -1).join('; ') || undefined;
  } else if (segments.length) {
    author = segments.join('; ');
  }
  return {
    cleanTitle: title,
    ...(author ? { author } : {}),
    ...(year ? { year } : {}),
    sortKey: buildSortKey(year, title),
  };
};

export const parseMediaFileName = (fileName: string, bookAuthor?: string): ParsedMediaFileName => {
  const stem = stripExtension(fileName);
  const bracket = TRAILING_BRACKET.exec(stem);
  const beforeBracket = bracket ? bracket[1]!.trim() : stem;
  const bracketTag = bracket?.[2]?.trim();

  const paren = PARENTHETICAL.exec(beforeBracket);
  const parenQualifier = paren?.[1]?.trim();
  const baseTitle = paren
    ? (
        beforeBracket.slice(0, paren.index) + beforeBracket.slice(paren.index + paren[0].length)
      ).trim()
    : beforeBracket.trim();

  const labelParts: string[] = [];
  if (parenQualifier) labelParts.push(parenQualifier);
  if (bracketTag) {
    const sameAsAuthor = !!bookAuthor?.trim() && sameText(bracketTag, bookAuthor.trim());
    if (!sameAsAuthor || labelParts.length === 0) labelParts.push(bracketTag);
  }

  let editionLabel = 'Standard';
  if (labelParts.length) editionLabel = labelParts.join(' · ');
  else if (baseTitle.trim() && !sameText(baseTitle, stem)) editionLabel = baseTitle;

  return { baseTitle: baseTitle.trim() ? baseTitle : stem, editionLabel };
};
