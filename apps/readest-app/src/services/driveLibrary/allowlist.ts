/**
 * The Vault allowlist: which Google accounts may use the built-in OAuth client
 * with the Vault scopes.
 *
 * The owner keeps the plain list in a GitHub secret. CI
 * (`scripts/vault-allowlist.mjs`) compiles it into
 * `NEXT_PUBLIC_VAULT_ALLOWLIST`: a per-build random salt plus one salted,
 * iterated SHA-256 digest (PBKDF2-HMAC-SHA256) per address, padded with random
 * decoys and sorted. Plain addresses never reach the repository or the app.
 *
 * The check runs twice: on the address the user types before OAuth (so people
 * outside the list never reach the consent screen, which has a lifetime user
 * cap) and on the signed-in account after OAuth.
 */

export interface VaultAllowlist {
  /** Format version. */
  v: 1;
  /** Hex-encoded per-build salt. */
  salt: string;
  /** PBKDF2-HMAC-SHA256 iteration count. */
  iterations: number;
  /** Hex-encoded 32-byte digests (members plus decoys). */
  hashes: string[];
}

const HEX_RE = /^[0-9a-f]+$/;
const GMAIL_DOMAINS = new Set(['gmail.com', 'googlemail.com']);

/**
 * The form an address is hashed in, so the typed address, the signed-in
 * account and the owner's list agree. Lowercase and trimmed; for Gmail the
 * domain alias, the dots and any `+tag` in the local part are dropped, because
 * Gmail ignores all three.
 */
export const canonicalizeEmail = (email: string): string => {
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

/** Parse the compiled allowlist; anything malformed reads as "no allowlist". */
export const parseAllowlist = (raw: string | undefined | null): VaultAllowlist | null => {
  if (!raw) return null;
  try {
    const data = JSON.parse(raw) as Partial<VaultAllowlist>;
    if (
      data.v !== 1 ||
      typeof data.salt !== 'string' ||
      !HEX_RE.test(data.salt) ||
      typeof data.iterations !== 'number' ||
      !Number.isInteger(data.iterations) ||
      data.iterations < 1 ||
      !Array.isArray(data.hashes) ||
      !data.hashes.every((h) => typeof h === 'string' && h.length === 64 && HEX_RE.test(h))
    ) {
      return null;
    }
    return { v: 1, salt: data.salt, iterations: data.iterations, hashes: data.hashes };
  } catch {
    return null;
  }
};

const hexToBytes = (hex: string): Uint8Array<ArrayBuffer> => {
  const bytes = new Uint8Array(hex.length / 2);
  for (let i = 0; i < bytes.length; i++) bytes[i] = parseInt(hex.slice(i * 2, i * 2 + 2), 16);
  return bytes;
};

const bytesToHex = (bytes: ArrayBuffer): string =>
  Array.from(new Uint8Array(bytes), (b) => b.toString(16).padStart(2, '0')).join('');

/** PBKDF2-HMAC-SHA256 of the canonical address, as hex. */
export const hashEmail = async (
  email: string,
  saltHex: string,
  iterations: number,
): Promise<string> => {
  const key = await crypto.subtle.importKey(
    'raw',
    new TextEncoder().encode(canonicalizeEmail(email)),
    'PBKDF2',
    false,
    ['deriveBits'],
  );
  const bits = await crypto.subtle.deriveBits(
    { name: 'PBKDF2', hash: 'SHA-256', salt: hexToBytes(saltHex), iterations },
    key,
    256,
  );
  return bytesToHex(bits);
};

/** Whether `email` is on `allowlist`. A missing or empty allowlist admits no one. */
export const isEmailAllowlisted = async (
  email: string,
  allowlist: VaultAllowlist | null,
): Promise<boolean> => {
  if (!allowlist || allowlist.hashes.length === 0) return false;
  const canonical = canonicalizeEmail(email);
  if (!canonical.includes('@')) return false;
  const digest = await hashEmail(canonical, allowlist.salt, allowlist.iterations);
  return allowlist.hashes.includes(digest);
};

/** The allowlist compiled into this build, or null when the build has none. */
export const getBuiltInAllowlist = (): VaultAllowlist | null =>
  parseAllowlist(process.env['NEXT_PUBLIC_VAULT_ALLOWLIST']);
