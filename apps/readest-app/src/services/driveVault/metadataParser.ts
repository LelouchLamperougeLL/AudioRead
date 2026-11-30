/**
 * Folder & filename metadata parser ported from AudioRead's `BookMetadataParser.kt`.
 * Handles `[Author; Year] Title`, `[Year] Title`, `[Author] Title`,
 * trailing `[Narrator]` / `(Unabridged)` qualifiers, and natural zero-padded sort keys.
 */

export interface ParsedFolderMeta {
  rawName: string;
  cleanTitle: string;
  author: string | null;
  year: string | null;
  sortKey: string;
}

export interface ParsedFileMeta {
  fileName: string;
  stem: string;
  baseTitle: string;
  editionLabel: string;
  bracketTag: string | null;
}

const LEADING_BRACKET_RE = /^\[([^\]]+)]\s*(.+)$/;
const TRAILING_BRACKET_RE = /^(.*?)\s*\[([^\]]+)]\s*$/;
const TRAILING_PAREN_RE = /\(([^)]+)\)\s*$/;
const YEAR_RE = /^\d{4}(?:\s*-\s*\d{4})?$/;
const NUMBER_RE = /\d+/g;

export const stripExtension = (fileName: string): string => {
  const dot = fileName.lastIndexOf('.');
  return dot > 0 ? fileName.slice(0, dot) : fileName;
};

export const fileExtension = (fileName: string): string => {
  const dot = fileName.lastIndexOf('.');
  return dot >= 0 && dot < fileName.length - 1 ? fileName.slice(dot + 1).toLowerCase() : '';
};

export const naturalSortKey = (name: string): string =>
  name.toLowerCase().replace(NUMBER_RE, (digits) => digits.padStart(6, '0'));

const buildFolderSortKey = (year: string | null, title: string): string => {
  const paddedTitle = naturalSortKey(title);
  return year ? `${year.trim()}::${paddedTitle}` : paddedTitle;
};

export const parseFolderName = (rawName: string): ParsedFolderMeta => {
  const trimmed = rawName.trim();
  const match = LEADING_BRACKET_RE.exec(trimmed);
  if (!match) {
    return {
      rawName,
      cleanTitle: trimmed,
      author: null,
      year: null,
      sortKey: buildFolderSortKey(null, trimmed),
    };
  }

  const bracketContent = match[1]!.trim();
  const titlePart = match[2]!.trim() || trimmed;
  const segments = bracketContent
    .split(';')
    .map((s) => s.trim())
    .filter(Boolean);

  let author: string | null = null;
  let year: string | null = null;

  if (segments.length >= 2) {
    const last = segments[segments.length - 1]!;
    if (YEAR_RE.test(last)) {
      year = last;
      author = segments.slice(0, -1).join('; ');
    } else {
      author = segments.join('; ');
    }
  } else if (segments.length === 1) {
    const only = segments[0]!;
    if (YEAR_RE.test(only)) {
      year = only;
    } else {
      author = only;
    }
  }

  return {
    rawName,
    cleanTitle: titlePart,
    author: author && author.trim() ? author.trim() : null,
    year: year && year.trim() ? year.trim() : null,
    sortKey: buildFolderSortKey(year, titlePart),
  };
};

export const parseMediaFileName = (
  fileName: string,
  bookAuthor?: string | null,
): ParsedFileMeta => {
  const stem = stripExtension(fileName);
  const bracketMatch = TRAILING_BRACKET_RE.exec(stem);
  const beforeBracket = (bracketMatch ? bracketMatch[1] : stem)!.trim();
  const bracketTag = bracketMatch?.[2]?.trim() || null;

  const parenMatch = TRAILING_PAREN_RE.exec(beforeBracket);
  const parenQualifier = parenMatch?.[1]?.trim() || null;
  const baseTitle = parenMatch
    ? beforeBracket.slice(0, parenMatch.index).trim()
    : beforeBracket.trim();

  const labelParts: string[] = [];
  if (parenQualifier) labelParts.push(parenQualifier);
  if (bracketTag) {
    const sameAsBookAuthor =
      !!bookAuthor && bracketTag.toLowerCase() === bookAuthor.trim().toLowerCase();
    if (!sameAsBookAuthor) {
      labelParts.push(bracketTag);
    }
  }

  return {
    fileName,
    stem,
    baseTitle: baseTitle || stem,
    editionLabel: labelParts.length > 0 ? labelParts.join(' · ') : stem,
    bracketTag,
  };
};
