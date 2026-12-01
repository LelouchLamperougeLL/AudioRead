#!/usr/bin/env node
/**
 * Compile the Vault allowlist for a build.
 *
 * Reads the owner's plain list of Google account addresses from the
 * VAULT_ALLOWLIST environment variable (a GitHub secret; addresses separated by
 * newlines, commas, semicolons or spaces) and emits NEXT_PUBLIC_VAULT_ALLOWLIST:
 * a per-build random salt plus one PBKDF2-HMAC-SHA256 digest per address,
 * padded with random decoys to PAD_TO entries and sorted, so the bundle shows
 * neither the addresses nor how many there are.
 *
 * Usage (CI):   node scripts/vault-allowlist.mjs --github-env
 *   appends `NEXT_PUBLIC_VAULT_ALLOWLIST=<json>` to the file named by $GITHUB_ENV.
 * Usage (local): node scripts/vault-allowlist.mjs >> .env.local
 *
 * The canonical form must match canonicalizeEmail in
 * src/services/driveLibrary/allowlist.ts; a unit test checks the two agree.
 * Never log the input or the number of addresses: CI logs are public.
 */
import { pbkdf2Sync, randomBytes } from 'node:crypto';
import { appendFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';

export const ITERATIONS = 100_000;
export const PAD_TO = 100;
const GMAIL_DOMAINS = new Set(['gmail.com', 'googlemail.com']);

export const canonicalizeEmail = (email) => {
  const lower = email.normalize('NFKC').trim().toLowerCase();
  const at = lower.lastIndexOf('@');
  if (at <= 0 || at === lower.length - 1) return lower;
  let local = lower.slice(0, at);
  let domain = lower.slice(at + 1);
  if (GMAIL_DOMAINS.has(domain)) {
    domain = 'gmail.com';
    const plus = local.indexOf('+');
    if (plus >= 0) local = local.slice(0, plus);
    local = local.replaceAll('.', '');
  }
  return `${local}@${domain}`;
};

export const parseAddresses = (raw) =>
  [
    ...new Set(
      (raw ?? '')
        .split(/[\s,;]+/)
        .map((s) => canonicalizeEmail(s))
        .filter((s) => s.includes('@')),
    ),
  ];

export const compileAllowlist = (raw, { salt = randomBytes(16).toString('hex') } = {}) => {
  const hashes = parseAddresses(raw).map((address) =>
    pbkdf2Sync(address, Buffer.from(salt, 'hex'), ITERATIONS, 32, 'sha256').toString('hex'),
  );
  while (hashes.length < PAD_TO) hashes.push(randomBytes(32).toString('hex'));
  hashes.sort();
  return { v: 1, salt, iterations: ITERATIONS, hashes };
};

const main = () => {
  const raw = process.env['VAULT_ALLOWLIST'] ?? '';
  const githubEnv = process.argv.includes('--github-env');
  if (parseAddresses(raw).length === 0) {
    // A release without the list would silently send every member to the
    // own-client page, so CI fails instead.
    console.error('vault-allowlist: the VAULT_ALLOWLIST secret is empty or has no addresses.');
    if (githubEnv) process.exitCode = 1;
    return;
  }
  const line = `NEXT_PUBLIC_VAULT_ALLOWLIST=${JSON.stringify(compileAllowlist(raw))}\n`;
  if (githubEnv) {
    const target = process.env['GITHUB_ENV'];
    if (!target) throw new Error('vault-allowlist: --github-env needs $GITHUB_ENV');
    appendFileSync(target, line);
    console.error('vault-allowlist: compiled into NEXT_PUBLIC_VAULT_ALLOWLIST.');
  } else {
    process.stdout.write(line);
  }
};

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) main();
