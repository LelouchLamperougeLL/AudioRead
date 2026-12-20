// @vitest-environment node
import { readdirSync, readFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { describe, expect, test } from 'vitest';

/**
 * Drive errors can carry a request URL, which names a Vault folder or file. So
 * every file that uses the Drive library, and the Google sign-in code under it,
 * logs a caught error only through `loggableError`.
 */
const SRC = resolve(__dirname, '../../..');
const SIGN_IN_FILES = [
  'app/gdrive-callback/page.tsx',
  'components/settings/integrations/GoogleClientIdPage.tsx',
  'services/audiobook/mediaProxy.ts',
  'services/sync/providers/oauth/keychainTokenStore.ts',
  'services/sync/providers/oauth/oauthDesktop.ts',
];
const USES_DRIVE_LIBRARY = /['"][^'"\n]*\/driveLibrary\/[^'"\n]*['"]/;

const coveredFiles = () =>
  readdirSync(SRC, { recursive: true, encoding: 'utf8' })
    .map((path) => path.replace(/\\/g, '/'))
    .filter((path) => /\.tsx?$/.test(path) && !path.startsWith('__tests__/'))
    .map((path) => ({ path, source: readFileSync(join(SRC, path), 'utf8') }))
    .filter(
      ({ path, source }) =>
        path.startsWith('services/driveLibrary/') ||
        SIGN_IN_FILES.includes(path) ||
        USES_DRIVE_LIBRARY.test(source),
    );

/** The text up to the parenthesis that closes the one before `start`. */
const argsFrom = (source: string, start: number): string => {
  let depth = 1;
  let end = start;
  while (end < source.length && depth > 0) {
    if (source[end] === '(') depth++;
    if (source[end] === ')') depth--;
    end++;
  }
  return source.slice(start, end - 1);
};

const rawErrorLogs = (source: string): string[] => {
  const found: string[] = [];
  for (const match of source.matchAll(/\bconsole\.(?:log|info|warn|error|debug)\b(\()?/g)) {
    if (!match[1]) {
      found.push(`${match[0]} passed as a callback`);
      continue;
    }
    const args = argsFrom(source, match.index + match[0].length);
    const bare = args
      .replace(/'(?:[^'\\\n]|\\.)*'/g, "''")
      .replace(/\bloggableError\([\w.]+\)/g, '');
    if (/\b(?:e|err|error)\b/.test(bare)) found.push(args.replace(/\s+/g, ' ').trim());
  }
  return found;
};

describe('log calls in the code that uses Drive', () => {
  test('the scan tells a raw error from a cleaned one', () => {
    expect(rawErrorLogs("console.warn('an error (x)', loggableError(e))")).toEqual([]);
    expect(rawErrorLogs("console.warn('failed', e)")).toEqual(["'failed', e"]);
    expect(rawErrorLogs('save().catch(console.warn)')).toHaveLength(1);
  });

  test('every caught error goes through loggableError', () => {
    const files = coveredFiles();
    const paths = files.map((file) => file.path);
    expect(paths).toEqual(expect.arrayContaining(SIGN_IN_FILES));
    expect(paths).toContain('app/library/page.tsx');
    expect(paths).toContain('services/tts/TTSController.ts');
    expect(
      files.flatMap(({ path, source }) => rawErrorLogs(source).map((call) => `${path}: ${call}`)),
    ).toEqual([]);
  });

  test('the library page logs no file or folder name', () => {
    const source = readFileSync(join(SRC, 'app/library/page.tsx'), 'utf8');
    const named = [...source.matchAll(/\bconsole\.\w+\(/g)]
      .map((match) => argsFrom(source, match.index + match[0].length))
      .filter((args) =>
        /\b(?:file|filename|folder|name)\b/.test(args.replace(/'(?:[^'\\\n]|\\.)*'/g, '')),
      );
    expect(named).toEqual([]);
  });
});
