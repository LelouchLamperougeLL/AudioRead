// Assembles the release assets and latest.json for one AudioRead release.
//
// latest.json is the static Tauri updater manifest:
//   { version, notes, pub_date, platforms: { <key>: { signature, url } } }
// read by tauri-plugin-updater on Windows (key windows-x86_64; it tries
// windows-x86_64-nsis first, then falls back to this one) and by
// src/helpers/updater.ts + src/components/UpdaterWindow.tsx on Android
// (android-arm64 / android-armv7 / android-legacy, picked by CPU arch).
// `signature` is the content of the artifact's .sig file. Every entry must
// carry both fields: the plugin rejects the whole manifest otherwise.
//
// AudioRead 1.5.x (the Kotlin app) does not read latest.json: it asks the
// GitHub API for the latest release and installs the first .apk asset whose
// name contains "release" (case-insensitive), so only the arm64 APK may.
//
// Usage:
//   node scripts/release/make-latest-json.mjs --dir <assets dir> --version 2.0.7 \
//     --repo owner/name [--tag v2.0.7] [--notes-file <file>] [--pub-date <RFC 3339>] \
//     (--tauri-conf <tauri.conf.json> | --pubkey <base64>) \
//     [--out <dir>/latest.json] [--assets-list <file>]
// Every signature is verified against the updater public key first. The
// manifest goes to --out (default <dir>/latest.json) and to stdout;
// --assets-list receives the files to attach to the release, one per line.

import { existsSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { parseArgs } from 'node:util';
import { isMain, runMain } from './cli-utils.mjs';
import { pubkeyFromOptions, verifyFile } from './minisign.mjs';

const VERSION_PATTERN = /^\d+\.\d+\.\d+$/;
const REPO_PATTERN = /^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/;

// The updater platform key and asset name of every artifact a release carries.
export const releaseAssets = (version) => [
  { platform: 'windows-x86_64', file: `AudioRead_${version}_x64-setup.exe` },
  { platform: 'android-arm64', file: `AudioRead_${version}_arm64-release.apk` },
  { platform: 'android-armv7', file: `AudioRead_${version}_armv7.apk` },
  { platform: 'android-legacy', file: `AudioRead_${version}_x86.apk` },
];

// The asset AudioRead 1.5.x would install: the first .apk whose name contains
// "release", else the first .apk (AppUpdateManager.pickApkAsset).
export const legacyUpdaterPick = (assetNames) => {
  const apks = assetNames.filter((name) => name.toLowerCase().endsWith('.apk'));
  return apks.find((name) => name.toLowerCase().includes('release')) ?? apks[0] ?? null;
};

const assertLegacyUpdaterRule = (assets) => {
  const names = assets.map((asset) => asset.file);
  const withRelease = names.filter(
    (name) => name.toLowerCase().endsWith('.apk') && name.toLowerCase().includes('release'),
  );
  const arm64 = assets.find((asset) => asset.platform === 'android-arm64')?.file;
  if (withRelease.length !== 1 || legacyUpdaterPick(names) !== arm64) {
    throw new Error(
      `exactly one APK name may contain "release" and it must be the arm64 one (got: ${withRelease.join(', ') || 'none'})`,
    );
  }
};

export const formatPubDate = (date) => date.toISOString().replace(/\.\d{3}Z$/, 'Z');

export const buildRelease = async ({ dir, version, tag, repo, notes, pubDate, pubkey }) => {
  if (!VERSION_PATTERN.test(version ?? '')) {
    throw new Error(`version "${version}" is not MAJOR.MINOR.PATCH`);
  }
  if (!REPO_PATTERN.test(repo ?? '')) throw new Error(`repo "${repo}" is not owner/name`);
  const releaseTag = tag || `v${version}`;
  if (!pubkey) throw new Error('the updater public key is required');

  const assets = releaseAssets(version);
  assertLegacyUpdaterRule(assets);

  const platforms = {};
  const files = [];
  for (const { platform, file } of assets) {
    const filePath = path.join(dir, file);
    const sigPath = `${filePath}.sig`;
    if (!existsSync(filePath) || statSync(filePath).size === 0) {
      throw new Error(`${filePath} is missing or empty`);
    }
    if (!existsSync(sigPath)) throw new Error(`${sigPath} is missing`);
    const signature = readFileSync(sigPath, 'utf8').trim();
    try {
      await verifyFile(filePath, signature, pubkey);
    } catch (error) {
      throw new Error(`${file}: ${error.message}`);
    }
    platforms[platform] = {
      signature,
      url: `https://github.com/${repo}/releases/download/${encodeURIComponent(releaseTag)}/${encodeURIComponent(file)}`,
    };
    files.push(filePath, sigPath);
  }

  const manifest = {
    version,
    notes: notes?.trim() || `AudioRead ${version}`,
    pub_date: pubDate ?? formatPubDate(new Date()),
    platforms,
  };
  return { manifest, files };
};

const main = async (argv) => {
  const { values } = parseArgs({
    args: argv,
    options: {
      dir: { type: 'string' },
      version: { type: 'string' },
      tag: { type: 'string' },
      repo: { type: 'string' },
      'notes-file': { type: 'string' },
      'pub-date': { type: 'string' },
      pubkey: { type: 'string' },
      'tauri-conf': { type: 'string' },
      out: { type: 'string' },
      'assets-list': { type: 'string' },
    },
  });
  if (!values.dir) throw new Error('--dir is required');
  if (values['pub-date'] && Number.isNaN(Date.parse(values['pub-date']))) {
    throw new Error(`--pub-date "${values['pub-date']}" is not a date`);
  }
  const notes = values['notes-file'] ? readFileSync(values['notes-file'], 'utf8') : undefined;
  const { manifest, files } = await buildRelease({
    dir: values.dir,
    version: values.version,
    tag: values.tag,
    repo: values.repo,
    notes,
    pubDate: values['pub-date'],
    pubkey: pubkeyFromOptions(values),
  });

  const out = values.out ?? path.join(values.dir, 'latest.json');
  const json = `${JSON.stringify(manifest, null, 2)}\n`;
  writeFileSync(out, json);
  if (values['assets-list']) {
    writeFileSync(values['assets-list'], `${[...files, out].join('\n')}\n`);
  }
  process.stdout.write(json);
};

if (isMain(import.meta.url)) runMain('make-latest-json', main);
