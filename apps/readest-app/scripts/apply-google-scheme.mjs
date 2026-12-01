#!/usr/bin/env node
// Writes AudioRead's Google OAuth reverse-DNS redirect scheme into the
// committed files that must carry it.
//
// Google's iOS-type OAuth client redirects to `com.googleusercontent.apps.<id>:/...`,
// where <id> is the client id without its `.apps.googleusercontent.com` suffix.
// The app has to register that exact scheme (Tauri deep-link config, the
// Android manifest overlay, the iOS Info plist), so the committed files hold a
// placeholder (`com.googleusercontent.apps.audioread-google-client-id`) and CI
// runs this script before every build:
//
//   NEXT_PUBLIC_GOOGLE_CLIENT_ID=<id>.apps.googleusercontent.com \
//     node apps/readest-app/scripts/apply-google-scheme.mjs [--file <path>]...
//
// With no --file the default targets below are patched; each --file replaces
// the defaults (useful for testing on a scratch copy). The script is
// idempotent: it rewrites the placeholder or any previously applied client id,
// so running it twice, or with a different id, leaves exactly one scheme.
//
// Run it AFTER any `git checkout .` that restores the overlays (Readest's
// Android CI regenerates gen/android and then checks the committed files out
// again, which would bring the placeholder back).

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const ENV_NAME = 'NEXT_PUBLIC_GOOGLE_CLIENT_ID';
const PREFIX = 'com.googleusercontent.apps.';
const PLACEHOLDER_ID = 'audioread-google-client-id';
const CLIENT_ID_PATTERN = /^(\d+-[a-z0-9]+)\.apps\.googleusercontent\.com$/;
// The placeholder or a real client id (digits, a dash, then lower-case
// alphanumerics) — never `com.googleusercontent.apps.gdrive-oauth`, the
// CFBundleURLName in Info-ios.plist.
const SCHEME_PATTERN = new RegExp(
  `com\\.googleusercontent\\.apps\\.(?:${PLACEHOLDER_ID}|\\d+-[a-z0-9]+)(?![A-Za-z0-9.+-])`,
  'g',
);

const appRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const DEFAULT_TARGETS = [
  { file: 'src-tauri/tauri.conf.json', required: true },
  { file: 'src-tauri/gen/android/app/src/main/AndroidManifest.xml', required: true },
  { file: 'src-tauri/Info-ios.plist', required: true },
];

function fail(message) {
  console.error(`apply-google-scheme: ${message}`);
  process.exit(1);
}

function parseArgs(argv) {
  const files = [];
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === '--file') {
      const value = argv[++i];
      if (!value) fail('--file needs a path');
      files.push(value);
    } else if (arg.startsWith('--file=')) {
      files.push(arg.slice('--file='.length));
    } else if (arg === '--help' || arg === '-h') {
      console.log(
        `Usage: ${ENV_NAME}=<id>.apps.googleusercontent.com node scripts/apply-google-scheme.mjs [--file <path>]...`,
      );
      process.exit(0);
    } else {
      fail(`unknown argument "${arg}" (expected --file <path>)`);
    }
  }
  return files;
}

function deriveScheme(rawClientId) {
  if (rawClientId === undefined || rawClientId.trim() === '') {
    fail(
      `${ENV_NAME} is not set. Set it to the Google OAuth client id, ` +
        `e.g. 1234567890-abcdef.apps.googleusercontent.com.`,
    );
  }
  const clientId = rawClientId.trim().toLowerCase();
  const match = CLIENT_ID_PATTERN.exec(clientId);
  if (!match) {
    fail(
      `${ENV_NAME}="${rawClientId}" is malformed. Expected ` +
        `<digits>-<letters/digits>.apps.googleusercontent.com, e.g. 1234567890-abcdef.apps.googleusercontent.com.`,
    );
  }
  return `${PREFIX}${match[1]}`;
}

function checkTauriConfig(file, text, scheme) {
  let config;
  try {
    config = JSON.parse(text);
  } catch (error) {
    fail(`${file} is not valid JSON after patching: ${error.message}`);
  }
  const deepLink = config?.plugins?.['deep-link'] ?? {};
  const mobile = (deepLink.mobile ?? []).flatMap((entry) => entry.scheme ?? []);
  const desktop = deepLink.desktop?.schemes ?? [];
  if (!mobile.includes(scheme)) fail(`${file}: plugins.deep-link.mobile lacks ${scheme}`);
  if (!desktop.includes(scheme)) fail(`${file}: plugins.deep-link.desktop.schemes lacks ${scheme}`);
}

function patchFile(file, scheme) {
  const original = fs.readFileSync(file, 'utf8');
  const found = original.match(SCHEME_PATTERN) ?? [];
  if (found.length === 0) {
    fail(`${file}: no Google scheme slot found (expected ${PREFIX}${PLACEHOLDER_ID} or a ${PREFIX}<id> scheme)`);
  }
  const patched = original.replace(SCHEME_PATTERN, scheme);
  if (file.endsWith('.json')) checkTauriConfig(file, patched, scheme);

  const replaced = found.filter((value) => value !== scheme);
  if (replaced.length === 0) {
    console.log(`${file}: already ${scheme} (${found.length} occurrence(s)), unchanged`);
    return;
  }
  fs.writeFileSync(file, patched);
  for (const old of [...new Set(replaced)]) {
    const count = replaced.filter((value) => value === old).length;
    console.log(`${file}: ${old} -> ${scheme} (${count} occurrence(s))`);
  }
}

const explicitFiles = parseArgs(process.argv.slice(2));
const scheme = deriveScheme(process.env[ENV_NAME]);
const targets =
  explicitFiles.length > 0
    ? explicitFiles.map((file) => ({ file: path.resolve(file), required: true }))
    : DEFAULT_TARGETS.map((t) => ({ ...t, file: path.join(appRoot, t.file) }));

for (const { file, required } of targets) {
  if (!fs.existsSync(file)) {
    if (required) fail(`${file} does not exist`);
    console.log(`${file}: not present, skipped`);
    continue;
  }
  patchFile(file, scheme);
}
console.log(`apply-google-scheme: done (${scheme})`);
