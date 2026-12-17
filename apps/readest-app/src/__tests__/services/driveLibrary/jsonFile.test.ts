// @vitest-environment node
import { describe, expect, test } from 'vitest';
import { readJsonFile, writeJsonFile } from '@/services/driveLibrary/jsonFile';
import type { TextStore } from '@/services/driveLibrary/scanCache';

const memoryStore = (files: Record<string, string> = {}) => {
  const writes: string[] = [];
  const store: TextStore = {
    read: async (path) => files[path] ?? null,
    write: async (path, text) => {
      writes.push(path);
      files[path] = text;
    },
  };
  return { store, files, writes };
};
const isFile = (v: unknown): v is { version: 1 } => (v as { version?: number })?.version === 1;

describe('jsonFile', () => {
  test('writes the backup before the main file', async () => {
    const { store, writes } = memoryStore();
    await writeJsonFile(store, 'x.json', { version: 1 });
    expect(writes).toEqual(['x.json.bak', 'x.json']);
  });

  test('a cut-off main file falls back to the backup, keeps the bad file and restores main', async () => {
    const good = JSON.stringify({ version: 1 });
    const { store, files } = memoryStore({ 'x.json': '{"vers', 'x.json.bak': good });
    expect(await readJsonFile(store, 'x.json', isFile)).toEqual({ version: 1 });
    expect(files['x.json.corrupt']).toBe('{"vers');
    expect(files['x.json']).toBe(good);
  });

  test('a missing main file falls back to the backup', async () => {
    const { store } = memoryStore({ 'x.json.bak': JSON.stringify({ version: 1 }) });
    expect(await readJsonFile(store, 'x.json', isFile)).toEqual({ version: 1 });
  });

  test('a value that fails validation counts as corrupt', async () => {
    const { store, files } = memoryStore({ 'x.json': JSON.stringify({ version: 2 }) });
    expect(await readJsonFile(store, 'x.json', isFile)).toBeNull();
    expect(files['x.json.corrupt']).toBe(JSON.stringify({ version: 2 }));
  });

  test('nothing readable gives null and keeps the corrupt main file', async () => {
    const { store, files } = memoryStore({ 'x.json': '{', 'x.json.bak': '{' });
    expect(await readJsonFile(store, 'x.json', isFile)).toBeNull();
    expect(files['x.json.corrupt']).toBe('{');
  });

  test('a healthy main file is read as is and nothing is written', async () => {
    const { store, writes } = memoryStore({ 'x.json': JSON.stringify({ version: 1 }) });
    expect(await readJsonFile(store, 'x.json', isFile)).toEqual({ version: 1 });
    expect(writes).toEqual([]);
  });
});
