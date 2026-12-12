import { pbkdf2Sync } from 'node:crypto';
import { existsSync, mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { execFileSync } from 'node:child_process';
import { describe, expect, it } from 'vitest';
import {
  canonicalizeEmail,
  hashEmail,
  isEmailAllowlisted,
  parseAllowlist,
  type VaultAllowlist,
} from '@/services/driveLibrary/allowlist';
import * as ci from '../../../../scripts/vault-allowlist.mjs';

const SALT = '00112233445566778899aabbccddeeff';
const SCRIPT = join(__dirname, '../../../../scripts/vault-allowlist.mjs');

describe('canonicalizeEmail', () => {
  it('drops Gmail dots, +tags, case and the googlemail alias', () => {
    expect(canonicalizeEmail('  John.Doe+books@GoogleMail.com ')).toBe('johndoe@gmail.com');
    expect(canonicalizeEmail('J.o.h.n.doe@gmail.com')).toBe('johndoe@gmail.com');
  });

  it('keeps dots and tags for other domains', () => {
    expect(canonicalizeEmail('A.B+x@Example.com')).toBe('a.b+x@example.com');
  });

  it('splits at the last @ and leaves malformed input lowercased', () => {
    expect(canonicalizeEmail('"a.b@c"@gmail.com')).toBe('"ab@c"@gmail.com');
    expect(canonicalizeEmail('Not An Email')).toBe('not an email');
    expect(canonicalizeEmail('@gmail.com')).toBe('@gmail.com');
  });

  it('matches the CI compiler for every case', () => {
    for (const input of ['  John.Doe+books@GoogleMail.com ', 'A.B+x@Example.com', 'x@y', 'q']) {
      expect(ci.canonicalizeEmail(input)).toBe(canonicalizeEmail(input));
    }
  });
});

describe('hashEmail', () => {
  it('is PBKDF2-HMAC-SHA256 of the canonical address', async () => {
    const expected = pbkdf2Sync('johndoe@gmail.com', Buffer.from(SALT, 'hex'), 1000, 32, 'sha256');
    expect(await hashEmail('John.Doe@gmail.com', SALT, 1000)).toBe(expected.toString('hex'));
  });
});

describe('isEmailAllowlisted', () => {
  const allowlist = async (...emails: string[]): Promise<VaultAllowlist> => ({
    v: 1,
    salt: SALT,
    iterations: 1000,
    hashes: await Promise.all(emails.map((e) => hashEmail(e, SALT, 1000))),
  });

  it('admits a member however the address is written', async () => {
    const list = await allowlist('member@gmail.com');
    expect(await isEmailAllowlisted('Mem.ber+vault@googlemail.com', list)).toBe(true);
  });

  it('rejects everyone else, and everyone when there is no list', async () => {
    const list = await allowlist('member@gmail.com');
    expect(await isEmailAllowlisted('stranger@gmail.com', list)).toBe(false);
    expect(await isEmailAllowlisted('not-an-address', list)).toBe(false);
    expect(await isEmailAllowlisted('member@gmail.com', null)).toBe(false);
    expect(await isEmailAllowlisted('member@gmail.com', { ...list, hashes: [] })).toBe(false);
  });
});

describe('parseAllowlist', () => {
  const valid = { v: 1, salt: SALT, iterations: 5, hashes: ['a'.repeat(64)] };

  it('accepts the compiled format', () => {
    expect(parseAllowlist(JSON.stringify(valid))).toEqual(valid);
  });

  it('reads anything malformed as no allowlist', () => {
    expect(parseAllowlist(undefined)).toBeNull();
    expect(parseAllowlist('')).toBeNull();
    expect(parseAllowlist('{not json')).toBeNull();
    expect(parseAllowlist(JSON.stringify({ ...valid, v: 2 }))).toBeNull();
    expect(parseAllowlist(JSON.stringify({ ...valid, salt: 'xyz' }))).toBeNull();
    expect(parseAllowlist(JSON.stringify({ ...valid, iterations: 0 }))).toBeNull();
    expect(parseAllowlist(JSON.stringify({ ...valid, hashes: ['abc'] }))).toBeNull();
  });
});

describe('scripts/vault-allowlist.mjs', () => {
  const RAW =
    'First.Member@gmail.com, second@googlemail.com;\nthird@example.com  first.member@gmail.com';

  it('compiles deduplicated digests, padded and sorted, that the app accepts', async () => {
    const compiled = ci.compileAllowlist(RAW, { salt: SALT });
    const list = parseAllowlist(JSON.stringify(compiled));
    expect(list).not.toBeNull();
    expect(list!.hashes).toHaveLength(ci.PAD_TO);
    expect([...list!.hashes].sort()).toEqual(list!.hashes);
    for (const member of ['firstmember@gmail.com', 'second@gmail.com', 'third@example.com']) {
      expect(await isEmailAllowlisted(member, list)).toBe(true);
    }
    expect(await isEmailAllowlisted('stranger@gmail.com', list)).toBe(false);
  });

  it('writes one GITHUB_ENV line that never contains an address', () => {
    const dir = mkdtempSync(join(tmpdir(), 'vault-allowlist-'));
    const envFile = join(dir, 'github_env');
    try {
      execFileSync(process.execPath, [SCRIPT, '--github-env'], {
        env: { ...process.env, VAULT_ALLOWLIST: RAW, GITHUB_ENV: envFile },
        stdio: ['ignore', 'pipe', 'pipe'],
      });
      const lines = readFileSync(envFile, 'utf8').trim().split('\n');
      expect(lines).toHaveLength(1);
      expect(lines[0]!.startsWith('NEXT_PUBLIC_VAULT_ALLOWLIST={')).toBe(true);
      expect(lines[0]!).not.toMatch(/member|second|third|@/i);
      expect(parseAllowlist(lines[0]!.slice('NEXT_PUBLIC_VAULT_ALLOWLIST='.length))).not.toBeNull();
    } finally {
      rmSync(dir, { recursive: true, force: true });
    }
  });

  it('fails the CI step when the secret holds no address', () => {
    const dir = mkdtempSync(join(tmpdir(), 'vault-allowlist-'));
    const envFile = join(dir, 'github_env');
    try {
      expect(() =>
        execFileSync(process.execPath, [SCRIPT, '--github-env'], {
          env: { ...process.env, VAULT_ALLOWLIST: ' , ;', GITHUB_ENV: envFile },
          stdio: ['ignore', 'pipe', 'pipe'],
        }),
      ).toThrow();
      expect(existsSync(envFile)).toBe(false);
    } finally {
      rmSync(dir, { recursive: true, force: true });
    }
  });
});
