// Writes gen/android/keystore.properties for the release signing config in
// apps/readest-app/src-tauri/gen/android/app/build.gradle.kts, which reads
// keyAlias, storeFile, storePassword and keyPassword from it.
//
// The secrets come from the environment (KEY_ALIAS, KEYSTORE_PASSWORD,
// KEY_PASSWORD), never from the command line, and are never printed. Values
// are escaped for java.util.Properties, which Gradle loads from a byte stream
// as ISO 8859-1: backslashes are doubled, a leading space is escaped, and any
// character outside printable ASCII becomes a \uXXXX escape, so passwords with
// backslashes or non-ASCII characters survive intact.
//
// Usage: KEY_ALIAS=... KEYSTORE_PASSWORD=... KEY_PASSWORD=... \
//   node scripts/release/write-keystore-properties.mjs --store-file <.jks> --out <keystore.properties>

import { chmodSync, existsSync, statSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { parseArgs } from 'node:util';
import { isMain, runMain } from './cli-utils.mjs';

export const escapePropertiesValue = (value) => {
  let out = '';
  for (let i = 0; i < value.length; i++) {
    const ch = value[i];
    const code = value.charCodeAt(i);
    if (ch === '\\') out += '\\\\';
    else if (code < 0x20 || code > 0x7e) out += `\\u${code.toString(16).padStart(4, '0')}`;
    else if (i === 0 && ch === ' ') out += '\\ ';
    else out += ch;
  }
  return out;
};

export const keystoreProperties = ({ keyAlias, storeFile, storePassword, keyPassword }) => {
  const entries = { keyAlias, storeFile, storePassword, keyPassword };
  return `${Object.entries(entries)
    .map(([key, value]) => `${key}=${escapePropertiesValue(value)}`)
    .join('\n')}\n`;
};

export const writeKeystoreProperties = ({ storeFile, out, env = process.env }) => {
  const required = ['KEY_ALIAS', 'KEYSTORE_PASSWORD', 'KEY_PASSWORD'];
  const missing = required.filter((name) => !env[name]);
  if (missing.length > 0) throw new Error(`missing environment: ${missing.join(', ')}`);
  if (!storeFile) throw new Error('--store-file is required');
  if (!out) throw new Error('--out is required');
  const absoluteStore = path.resolve(storeFile);
  if (!existsSync(absoluteStore) || statSync(absoluteStore).size === 0) {
    throw new Error(`keystore ${absoluteStore} is missing or empty`);
  }
  const content = keystoreProperties({
    keyAlias: env['KEY_ALIAS'],
    storeFile: absoluteStore,
    storePassword: env['KEYSTORE_PASSWORD'],
    keyPassword: env['KEY_PASSWORD'],
  });
  writeFileSync(out, content, { mode: 0o600 });
  chmodSync(out, 0o600);
  return out;
};

const main = async (argv) => {
  const { values } = parseArgs({
    args: argv,
    options: { 'store-file': { type: 'string' }, out: { type: 'string' } },
  });
  const out = writeKeystoreProperties({ storeFile: values['store-file'], out: values.out });
  console.log(`wrote ${out} (keyAlias, storeFile, storePassword, keyPassword)`);
};

if (isMain(import.meta.url)) runMain('write-keystore-properties', main);
