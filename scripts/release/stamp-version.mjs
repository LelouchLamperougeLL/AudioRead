// Stamps the release version into the CI checkout (never committed).
//
// Tauri takes the app version from tauri.conf.json "version", which points at
// ../package.json; the frontend (src/utils/version.ts) and build.rs read
// package.json too. So package.json is the one file to stamp. A tauri config
// that carries a literal version instead is stamped as well; one without a
// version would make Tauri fall back to Cargo.toml, so that fails loudly.
//
// Usage: node scripts/release/stamp-version.mjs <version> [--app-dir apps/readest-app]
// Run it after any `git checkout .` in the app directory, which would undo it.

import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { parseArgs } from 'node:util';
import { isMain, runMain } from './cli-utils.mjs';

const VERSION_PATTERN = /^\d+\.\d+\.\d+$/;
const DEFAULT_APP_DIR = path.resolve(
  path.dirname(fileURLToPath(import.meta.url)),
  '../../apps/readest-app',
);
// The base config must decide the version; platform overlays may override it.
const TAURI_CONFIGS = [
  { file: 'src-tauri/tauri.conf.json', required: true },
  { file: 'src-tauri/tauri.windows.conf.json', required: false },
  { file: 'src-tauri/tauri.android.conf.json', required: false },
];

const readJson = (file) => JSON.parse(readFileSync(file, 'utf8'));
const writeJson = (file, value) => writeFileSync(file, `${JSON.stringify(value, null, 2)}\n`);

export const stampVersion = (appDir, version) => {
  if (!VERSION_PATTERN.test(version ?? '')) {
    throw new Error(`version "${version}" is not MAJOR.MINOR.PATCH`);
  }
  const report = [];
  const packagePath = path.join(appDir, 'package.json');
  const pkg = readJson(packagePath);
  report.push(`package.json: ${pkg.version} -> ${version}`);
  pkg.version = version;
  writeJson(packagePath, pkg);

  for (const { file, required } of TAURI_CONFIGS) {
    const confPath = path.join(appDir, file);
    if (!existsSync(confPath)) {
      if (required) throw new Error(`${confPath} does not exist`);
      continue;
    }
    const conf = readJson(confPath);
    const configured = conf.version;
    if (configured === undefined) {
      if (required) {
        throw new Error(`${file} has no "version", so Tauri would use the Cargo.toml version`);
      }
      continue;
    }
    if (typeof configured === 'string' && configured.endsWith('.json')) {
      const target = path.resolve(path.dirname(confPath), configured);
      if (path.relative(packagePath, target) !== '') {
        throw new Error(`${file} takes its version from ${configured}, not package.json`);
      }
      report.push(`${file}: version follows ${configured}`);
      continue;
    }
    report.push(`${file}: ${configured} -> ${version}`);
    conf.version = version;
    writeJson(confPath, conf);
  }
  return report;
};

const main = async (argv) => {
  const { values, positionals } = parseArgs({
    args: argv,
    options: { 'app-dir': { type: 'string' } },
    allowPositionals: true,
  });
  if (positionals.length !== 1) throw new Error('usage: stamp-version.mjs <version> [--app-dir <dir>]');
  const appDir = path.resolve(values['app-dir'] ?? DEFAULT_APP_DIR);
  for (const line of stampVersion(appDir, positionals[0])) console.log(line);
};

if (isMain(import.meta.url)) runMain('stamp-version', main);
