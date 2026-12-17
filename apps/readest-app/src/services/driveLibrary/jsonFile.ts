/** JSON files that survive a write cut off by the OS killing the app (VAULT-06). */
import type { TextStore } from './scanCache';

const parse = <T>(text: string | null, isValid: (v: unknown) => v is T): T | null => {
  if (!text) return null;
  try {
    const value: unknown = JSON.parse(text);
    return isValid(value) ? value : null;
  } catch {
    return null;
  }
};

/** Writes `<path>.bak` first, then `<path>`: a cut-off write always leaves one whole copy. */
export const writeJsonFile = async (store: TextStore, path: string, value: unknown) => {
  const text = JSON.stringify(value);
  await store.write(`${path}.bak`, text);
  await store.write(path, text);
};

/**
 * The parsed file, else the backup. A main file that fails to parse or validate
 * is kept as `<path>.corrupt` before anything else is written. A good backup is
 * also written back over the main file.
 */
export const readJsonFile = async <T>(
  store: TextStore,
  path: string,
  isValid: (value: unknown) => value is T,
): Promise<T | null> => {
  const text = await store.read(path);
  const main = parse(text, isValid);
  if (main) return main;
  if (text) await store.write(`${path}.corrupt`, text);
  const backupText = await store.read(`${path}.bak`);
  const backup = parse(backupText, isValid);
  if (backup && backupText) await store.write(path, backupText);
  return backup;
};
