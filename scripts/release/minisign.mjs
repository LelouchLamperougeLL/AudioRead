// Verifies Tauri updater signatures (minisign) with Node's built-in crypto.
//
// An installed AudioRead accepts an update only when the artifact's signature
// verifies under the `plugins.updater.pubkey` it was built with
// (tauri-plugin-updater -> minisign-verify). CI runs the same check before it
// publishes, so artifacts signed with a TAURI_SIGNING_PRIVATE_KEY that does not
// match the committed public key never reach a release every app would reject.
//
// Formats, as Tauri stores them (base64 on the outside):
//   pubkey     base64("untrusted comment: ...\n" + base64("Ed" | keyId[8] | key[32]) + "\n")
//   signature  base64("untrusted comment: ...\n" + base64(alg[2] | keyId[8] | sig[64]) + "\n"
//                     + "trusted comment: <text>\n" + base64(globalSig[64]) + "\n")
// alg "ED" signs BLAKE2b-512(file), which is what `tauri signer sign` and the
// bundler emit; "Ed" signs the raw file (legacy, still accepted by Tauri).
// globalSig signs sig[64] followed by the trusted comment text.
//
// Usage:
//   node scripts/release/minisign.mjs (--tauri-conf <tauri.conf.json> | --pubkey <base64>) <file>...
// verifies each <file> against <file>.sig and exits 1 on the first failure.

import { createHash, createPublicKey, verify } from 'node:crypto';
import { createReadStream, readFileSync } from 'node:fs';
import { parseArgs } from 'node:util';
import { isMain, runMain } from './cli-utils.mjs';

const TRUSTED_PREFIX = 'trusted comment: ';

const decodeBox = (base64Text, what) => {
  if (typeof base64Text !== 'string' || base64Text.trim() === '') {
    throw new Error(`${what} is empty`);
  }
  const text = Buffer.from(base64Text.trim(), 'base64').toString('utf8');
  const lines = text.split(/\r?\n/);
  if (!lines[0]?.startsWith('untrusted comment:')) {
    throw new Error(`${what} is not a base64-encoded minisign box`);
  }
  return lines;
};

const decodeLine = (line, length, what) => {
  const bytes = Buffer.from((line ?? '').trim(), 'base64');
  if (bytes.length !== length) {
    throw new Error(`${what} has ${bytes.length} bytes, expected ${length}`);
  }
  return bytes;
};

export const parsePublicKey = (pubkeyBase64) => {
  const lines = decodeBox(pubkeyBase64, 'public key');
  const bin = decodeLine(lines[1], 42, 'public key');
  const alg = bin.subarray(0, 2).toString('latin1');
  if (alg !== 'Ed' && alg !== 'ED') throw new Error(`public key algorithm "${alg}" is unsupported`);
  const key = createPublicKey({
    key: { kty: 'OKP', crv: 'Ed25519', x: bin.subarray(10, 42).toString('base64url') },
    format: 'jwk',
  });
  return { keyId: bin.subarray(2, 10), key };
};

export const parseSignature = (signatureBase64) => {
  const lines = decodeBox(signatureBase64, 'signature');
  const bin = decodeLine(lines[1], 74, 'signature');
  const trusted = lines[2] ?? '';
  if (!trusted.startsWith(TRUSTED_PREFIX)) throw new Error('signature has no trusted comment');
  const alg = bin.subarray(0, 2).toString('latin1');
  if (alg !== 'Ed' && alg !== 'ED') throw new Error(`signature algorithm "${alg}" is unsupported`);
  return {
    prehashed: alg === 'ED',
    keyId: bin.subarray(2, 10),
    signature: bin.subarray(10, 74),
    trustedComment: trusted.slice(TRUSTED_PREFIX.length),
    globalSignature: decodeLine(lines[3], 64, 'global signature'),
  };
};

// Hex key id as minisign prints it (little-endian u64).
const keyIdHex = (keyId) => Buffer.from(keyId).reverse().toString('hex').toUpperCase();

const blake2b512 = (data) => createHash('blake2b512').update(data).digest();

const blake2b512File = (file) =>
  new Promise((resolve, reject) => {
    const hash = createHash('blake2b512');
    createReadStream(file)
      .on('error', reject)
      .on('data', (chunk) => hash.update(chunk))
      .on('end', () => resolve(hash.digest()));
  });

// `message` is the file content for a legacy "Ed" signature and its
// BLAKE2b-512 digest for "ED". Throws with the reason when verification fails.
const verifyParsed = (message, sig, pub) => {
  if (!sig.keyId.equals(pub.keyId)) {
    throw new Error(
      `signed with key ${keyIdHex(sig.keyId)}, but the updater public key is ${keyIdHex(pub.keyId)}`,
    );
  }
  if (!verify(null, message, pub.key, sig.signature)) {
    throw new Error('signature does not match the file');
  }
  const global = Buffer.concat([sig.signature, Buffer.from(sig.trustedComment, 'utf8')]);
  if (!verify(null, global, pub.key, sig.globalSignature)) {
    throw new Error('trusted comment signature is invalid');
  }
  return { trustedComment: sig.trustedComment };
};

export const verifyBuffer = (data, signatureBase64, pubkeyBase64) => {
  const sig = parseSignature(signatureBase64);
  const pub = parsePublicKey(pubkeyBase64);
  return verifyParsed(sig.prehashed ? blake2b512(data) : data, sig, pub);
};

export const verifyFile = async (file, signatureBase64, pubkeyBase64) => {
  const sig = parseSignature(signatureBase64);
  const pub = parsePublicKey(pubkeyBase64);
  const message = sig.prehashed ? await blake2b512File(file) : readFileSync(file);
  return verifyParsed(message, sig, pub);
};

export const readUpdaterPubkey = (tauriConfPath) => {
  const conf = JSON.parse(readFileSync(tauriConfPath, 'utf8'));
  const pubkey = conf?.plugins?.updater?.pubkey;
  if (typeof pubkey !== 'string' || pubkey.trim() === '') {
    throw new Error(`${tauriConfPath} has no plugins.updater.pubkey`);
  }
  return pubkey.trim();
};

// Resolves the public key from --pubkey or --tauri-conf (exactly one).
export const pubkeyFromOptions = ({ pubkey, 'tauri-conf': tauriConf }) => {
  if (pubkey && tauriConf) throw new Error('pass --pubkey or --tauri-conf, not both');
  if (pubkey) return pubkey.trim();
  if (tauriConf) return readUpdaterPubkey(tauriConf);
  throw new Error('pass --pubkey <base64> or --tauri-conf <tauri.conf.json>');
};

const main = async (argv) => {
  const { values, positionals } = parseArgs({
    args: argv,
    options: { pubkey: { type: 'string' }, 'tauri-conf': { type: 'string' } },
    allowPositionals: true,
  });
  if (positionals.length === 0) throw new Error('no files to verify');
  const pubkey = pubkeyFromOptions(values);
  for (const file of positionals) {
    const signature = readFileSync(`${file}.sig`, 'utf8');
    try {
      const { trustedComment } = await verifyFile(file, signature, pubkey);
      console.log(`verified ${file} (${trustedComment.replace(/\t/g, ' ')})`);
    } catch (error) {
      throw new Error(`${file}: ${error.message}`);
    }
  }
};

if (isMain(import.meta.url)) runMain('minisign', main);
