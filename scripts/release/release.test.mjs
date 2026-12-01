// Tests for the release scripts. Run: node --test scripts/release/release.test.mjs

import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { createHash, generateKeyPairSync, randomBytes, sign } from 'node:crypto';
import { mkdirSync, mkdtempSync, readFileSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { after, describe, it } from 'node:test';
import { fileURLToPath } from 'node:url';
import { buildRelease, legacyUpdaterPick, releaseAssets } from './make-latest-json.mjs';
import { verifyBuffer, verifyFile } from './minisign.mjs';
import { stampVersion } from './stamp-version.mjs';
import {
  escapePropertiesValue,
  keystoreProperties,
  writeKeystoreProperties,
} from './write-keystore-properties.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const scratch = mkdtempSync(path.join(tmpdir(), 'audioread-release-test-'));
after(() => rmSync(scratch, { recursive: true, force: true }));

// A real `tauri signer` key and signature (a throwaway keypair, the same
// fixture as apps/readest-app/src-tauri/src/nightly_update.rs).
const TAURI_DATA = Buffer.from('readest-nightly-verify-test\n');
const TAURI_PUBKEY =
  'dW50cnVzdGVkIGNvbW1lbnQ6IG1pbmlzaWduIHB1YmxpYyBrZXk6IEZFQTAxMjIzNUEwRkE0OUIKUldTYnBBOWFJeEtnL2x4Q3dKR3dSWVJCY3dLNXdCR1l4d1YyVkhaZUppOVVNVm1kOGprbU85bTMK';
const TAURI_SIG =
  'dW50cnVzdGVkIGNvbW1lbnQ6IHNpZ25hdHVyZSBmcm9tIHRhdXJpIHNlY3JldCBrZXkKUlVTYnBBOWFJeEtnL3RvRC83dEJEUXZONVFZM1hranhKTUZxQzllR2lGWnNjckZMbCtOa3RXMi80aFdDYUNDUkdOa0NqUjJUQkZDL2dqaUVTeURlNzI0cW1BcUlZY2ZsOGcwPQp0cnVzdGVkIGNvbW1lbnQ6IHRpbWVzdGFtcDoxNzgxNDE0MzExCWZpbGU6bnYuYmluCkQzajlpbVZPOXVDYXdna2JBVWZ0TTE4K1d1cWdEYWVYQzVraGh4U1ZuOGNSTDZaOU5zV093OEVDajBvV0JydVV5VGY2K0tkb0hBbGJHYWprK0NsNUN3PT0K';

// A minisign keypair in Tauri's encoding, for signing test artifacts.
const makeKey = () => {
  const { publicKey, privateKey } = generateKeyPairSync('ed25519');
  const keyId = randomBytes(8);
  const raw = Buffer.from(publicKey.export({ format: 'jwk' }).x, 'base64url');
  const box = `untrusted comment: minisign public key: ${Buffer.from(keyId).reverse().toString('hex').toUpperCase()}\n${Buffer.concat([Buffer.from('Ed'), keyId, raw]).toString('base64')}\n`;
  return { privateKey, keyId, pubkey: Buffer.from(box).toString('base64') };
};

const signLikeTauri = (data, key, fileName) => {
  const trusted = `timestamp:1796000000\tfile:${fileName}`;
  const digest = createHash('blake2b512').update(data).digest();
  const sig = sign(null, digest, key.privateKey);
  const global = sign(null, Buffer.concat([sig, Buffer.from(trusted)]), key.privateKey);
  const box = `untrusted comment: signature from tauri secret key\n${Buffer.concat([Buffer.from('ED'), key.keyId, sig]).toString('base64')}\ntrusted comment: ${trusted}\n${global.toString('base64')}\n`;
  return Buffer.from(box).toString('base64');
};

// Writes every release artifact (+ .sig signed with `key`) into a new dir.
const makeAssets = (version, key, { skip } = {}) => {
  const dir = mkdtempSync(path.join(scratch, 'assets-'));
  for (const { file } of releaseAssets(version)) {
    if (file === skip) continue;
    const data = Buffer.from(`fake ${file} ${randomBytes(16).toString('hex')}`);
    writeFileSync(path.join(dir, file), data);
    writeFileSync(path.join(dir, `${file}.sig`), signLikeTauri(data, key, file));
  }
  return dir;
};

describe('minisign verification', () => {
  it('accepts a signature made by tauri signer', () => {
    assert.equal(verifyBuffer(TAURI_DATA, TAURI_SIG, TAURI_PUBKEY).trustedComment.includes('file:nv.bin'), true);
  });

  it('rejects tampered data', () => {
    assert.throws(
      () => verifyBuffer(Buffer.from('readest-nightly-verify-TAMPERED\n'), TAURI_SIG, TAURI_PUBKEY),
      /does not match the file/,
    );
  });

  it('rejects a signature made with another key', () => {
    assert.throws(() => verifyBuffer(TAURI_DATA, TAURI_SIG, makeKey().pubkey), /signed with key/);
  });

  it('rejects malformed input', () => {
    assert.throws(() => verifyBuffer(TAURI_DATA, '', TAURI_PUBKEY), /empty/);
    assert.throws(() => verifyBuffer(TAURI_DATA, 'bm90IGEgYm94', TAURI_PUBKEY), /minisign box/);
    assert.throws(() => verifyBuffer(TAURI_DATA, TAURI_SIG, 'aGVsbG8='), /minisign box/);
  });

  it('verifies files by streaming', async () => {
    const key = makeKey();
    const file = path.join(scratch, 'stream.bin');
    const data = randomBytes(3 * 1024 * 1024);
    writeFileSync(file, data);
    const signature = signLikeTauri(data, key, 'stream.bin');
    assert.match((await verifyFile(file, signature, key.pubkey)).trustedComment, /file:stream\.bin/);
    writeFileSync(file, Buffer.concat([data, Buffer.from('x')]));
    await assert.rejects(verifyFile(file, signature, key.pubkey), /does not match/);
  });
});

describe('make-latest-json', () => {
  const version = '2.0.42';
  const repo = 'LelouchLamperougeLL/AudioRead';

  it('builds the manifest the updaters parse', async () => {
    const key = makeKey();
    const dir = makeAssets(version, key);
    const { manifest, files } = await buildRelease({
      dir,
      version,
      repo,
      notes: 'Fix the reader\n',
      pubDate: '2026-12-01T10:00:00Z',
      pubkey: key.pubkey,
    });
    assert.deepEqual(Object.keys(manifest), ['version', 'notes', 'pub_date', 'platforms']);
    assert.equal(manifest.version, version);
    assert.equal(manifest.notes, 'Fix the reader');
    assert.equal(manifest.pub_date, '2026-12-01T10:00:00Z');
    assert.deepEqual(Object.keys(manifest.platforms).sort(), [
      'android-arm64',
      'android-armv7',
      'android-legacy',
      'windows-x86_64',
    ]);
    const base = `https://github.com/${repo}/releases/download/v${version}`;
    assert.equal(manifest.platforms['windows-x86_64'].url, `${base}/AudioRead_${version}_x64-setup.exe`);
    assert.equal(manifest.platforms['android-arm64'].url, `${base}/AudioRead_${version}_arm64-release.apk`);
    assert.equal(manifest.platforms['android-armv7'].url, `${base}/AudioRead_${version}_armv7.apk`);
    assert.equal(manifest.platforms['android-legacy'].url, `${base}/AudioRead_${version}_x86.apk`);
    for (const { platform, file } of releaseAssets(version)) {
      const sig = readFileSync(path.join(dir, `${file}.sig`), 'utf8');
      assert.equal(manifest.platforms[platform].signature, sig.trim());
    }
    assert.equal(files.length, 8);
  });

  it('only the arm64 APK is what AudioRead 1.5.x installs', () => {
    const names = releaseAssets(version).map((asset) => asset.file);
    assert.equal(legacyUpdaterPick(names), `AudioRead_${version}_arm64-release.apk`);
    assert.equal(legacyUpdaterPick([...names].reverse()), `AudioRead_${version}_arm64-release.apk`);
    const withRelease = names.filter((name) => /release/i.test(name) && name.endsWith('.apk'));
    assert.deepEqual(withRelease, [`AudioRead_${version}_arm64-release.apk`]);
  });

  it('refuses artifacts signed with a key other than the updater key', async () => {
    const dir = makeAssets(version, makeKey());
    await assert.rejects(
      buildRelease({ dir, version, repo, pubkey: makeKey().pubkey }),
      /x64-setup\.exe: signed with key/,
    );
  });

  it('refuses a missing artifact', async () => {
    const key = makeKey();
    const dir = makeAssets(version, key, { skip: `AudioRead_${version}_armv7.apk` });
    await assert.rejects(buildRelease({ dir, version, repo, pubkey: key.pubkey }), /armv7\.apk is missing/);
  });

  it('refuses a malformed version or repo', async () => {
    await assert.rejects(buildRelease({ dir: scratch, version: 'v2.0.1', repo, pubkey: 'x' }), /MAJOR/);
    await assert.rejects(buildRelease({ dir: scratch, version, repo: 'nope', pubkey: 'x' }), /owner\/name/);
  });

  it('writes latest.json and the upload list from the command line', () => {
    const key = makeKey();
    const dir = makeAssets(version, key);
    const notesFile = path.join(dir, 'notes.txt');
    writeFileSync(notesFile, '--leading dashes are fine\n');
    const list = path.join(dir, 'upload.txt');
    const result = spawnSync(
      process.execPath,
      [
        path.join(here, 'make-latest-json.mjs'),
        '--dir', dir,
        '--version', version,
        '--repo', repo,
        '--notes-file', notesFile,
        '--pubkey', key.pubkey,
        '--assets-list', list,
      ],
      { encoding: 'utf8' },
    );
    assert.equal(result.status, 0, result.stderr);
    const written = JSON.parse(readFileSync(path.join(dir, 'latest.json'), 'utf8'));
    assert.deepEqual(JSON.parse(result.stdout), written);
    assert.equal(written.notes, '--leading dashes are fine');
    assert.match(written.pub_date, /^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ$/);
    const uploads = readFileSync(list, 'utf8').trim().split('\n');
    assert.equal(uploads.length, 9);
    assert.equal(uploads.at(-1), path.join(dir, 'latest.json'));
  });
});

describe('stamp-version', () => {
  const makeApp = (conf) => {
    const appDir = mkdtempSync(path.join(scratch, 'app-'));
    mkdirSync(path.join(appDir, 'src-tauri'));
    writeFileSync(path.join(appDir, 'package.json'), JSON.stringify({ name: 'x', version: '2.0.0' }));
    writeFileSync(path.join(appDir, 'src-tauri/tauri.conf.json'), JSON.stringify(conf));
    return appDir;
  };
  const readVersion = (file) => JSON.parse(readFileSync(file, 'utf8')).version;

  it('stamps package.json when tauri.conf.json follows it', () => {
    const appDir = makeApp({ version: '../package.json' });
    stampVersion(appDir, '2.0.7');
    assert.equal(readVersion(path.join(appDir, 'package.json')), '2.0.7');
    assert.equal(readVersion(path.join(appDir, 'src-tauri/tauri.conf.json')), '../package.json');
  });

  it('also stamps a literal tauri.conf.json version', () => {
    const appDir = makeApp({ version: '1.0.0' });
    stampVersion(appDir, '2.0.7');
    assert.equal(readVersion(path.join(appDir, 'src-tauri/tauri.conf.json')), '2.0.7');
  });

  it('refuses a config without a version and a malformed version', () => {
    assert.throws(() => stampVersion(makeApp({}), '2.0.7'), /Cargo\.toml/);
    assert.throws(() => stampVersion(makeApp({ version: '../package.json' }), '2.0'), /MAJOR/);
  });

  it('matches the committed app configuration', () => {
    const conf = JSON.parse(
      readFileSync(path.join(here, '../../apps/readest-app/src-tauri/tauri.conf.json'), 'utf8'),
    );
    assert.equal(conf.version, '../package.json');
  });
});

describe('write-keystore-properties', () => {
  it('escapes values for java.util.Properties', () => {
    assert.equal(escapePropertiesValue('plain=pass:word#1!'), 'plain=pass:word#1!');
    assert.equal(escapePropertiesValue('back\\slash'), 'back\\\\slash');
    assert.equal(escapePropertiesValue(' lead'), '\\ lead');
    assert.equal(escapePropertiesValue('trail '), 'trail ');
    assert.equal(escapePropertiesValue('caf\u00e9'), 'caf\\u00e9');
    assert.equal(escapePropertiesValue('tab\there'), 'tab\\u0009here');
    assert.equal(escapePropertiesValue('\u{1F511}'), '\\ud83d\\udd11');
  });

  it('writes all four keys from the environment', () => {
    const store = path.join(scratch, 'release.jks');
    writeFileSync(store, 'not really a keystore');
    const out = path.join(scratch, 'keystore.properties');
    writeKeystoreProperties({
      storeFile: store,
      out,
      env: { KEY_ALIAS: 'upload', KEYSTORE_PASSWORD: 'store\\pw', KEY_PASSWORD: 'key pw' },
    });
    assert.equal(
      readFileSync(out, 'utf8'),
      keystoreProperties({
        keyAlias: 'upload',
        storeFile: path.resolve(store),
        storePassword: 'store\\pw',
        keyPassword: 'key pw',
      }),
    );
    assert.match(readFileSync(out, 'utf8'), /^storePassword=store\\\\pw$/m);
    if (process.platform !== 'win32') assert.equal(statSync(out).mode & 0o777, 0o600);
  });

  it('names the missing secrets without printing values', () => {
    assert.throws(
      () =>
        writeKeystoreProperties({
          storeFile: 'x',
          out: 'y',
          env: { KEY_ALIAS: 'a', KEYSTORE_PASSWORD: '', KEY_PASSWORD: undefined },
        }),
      /missing environment: KEYSTORE_PASSWORD, KEY_PASSWORD/,
    );
  });
});
