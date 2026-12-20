/**
 * Google Drive v3 REST client for the Drive library, ported from AudioRead 1.x
 * DriveApiClient + its auth interceptor. Transport and tokens are injected.
 */
import type { DriveChange, DriveFile } from './types';

export interface DriveApiDeps {
  fetchFn: (input: string, init: RequestInit) => Promise<Response>;
  getAccessToken: (opts?: { forceRefresh?: boolean }) => Promise<string>;
  sleep?: (ms: number) => Promise<void>;
  baseUrl?: string;
}

export class DriveApiError extends Error {
  readonly status: number;
  /** The response body, at most 300 characters: for logs, never for the screen. */
  readonly detail?: string;
  /** Google refused for quota or rate reasons; the same request can work later. */
  readonly rateLimited: boolean;

  constructor(
    status: number,
    message: string,
    extra: { detail?: string; rateLimited?: boolean } = {},
  ) {
    super(message);
    this.name = 'DriveApiError';
    this.status = status;
    this.detail = extra.detail;
    this.rateLimited = !!extra.rateLimited;
  }
}

/** A URL up to the next space, less the quotes, brackets and punctuation that close it. */
const URL_IN_TEXT = /https?:\/\/\S*[^\s)\]}"'>.,;:]/gi;

const errorText = (error: unknown): string => {
  if (error instanceof DriveApiError) {
    return `${error.message}${error.rateLimited ? ' (rate limited)' : ''}`;
  }
  return error instanceof Error ? `${error.name}: ${error.message}` : String(error);
};

/**
 * What to pass to console.* for a caught error. A DriveApiError carries up to 300
 * characters of the Drive response body in `detail`, which devtools and logcat
 * expand, and a request that fails in transport names its URL. Both can name the
 * Vault folder: log the message only, without its URLs. The stack repeats the
 * message, so it stays out too.
 */
export const loggableError = (error: unknown): string =>
  errorText(error).replace(URL_IN_TEXT, '<url>');

const DEFAULT_BASE_URL = 'https://www.googleapis.com';
const FILE_FIELDS =
  'id,name,mimeType,size,modifiedTime,md5Checksum,parents,shortcutDetails,thumbnailLink';
const LIST_FIELDS = `nextPageToken,files(${FILE_FIELDS})`;
const CHANGE_FIELDS =
  'nextPageToken,newStartPageToken,changes(changeType,removed,fileId,file(parents,shortcutDetails/targetId))';
const MAX_ATTEMPTS = 4;
const TRANSIENT_STATUSES = new Set([429, 500, 502, 503, 504]);
// Only the Drive API host gets the token: googleusercontent.com serves arbitrary user content.
const TOKEN_HOST = 'www.googleapis.com';

const isTokenHost = (url: string) => new URL(url).hostname.toLowerCase() === TOKEN_HOST;

const retryAfterMs = (header: string | null): number | null => {
  const seconds = Number.parseInt(header ?? '', 10);
  return Number.isFinite(seconds) ? Math.min(10_000, Math.max(500, seconds * 1000)) : null;
};

const RATE_LIMIT_REASONS = new Set(['rateLimitExceeded', 'userRateLimitExceeded']);

const isRateLimitBody = (body: string): boolean => {
  try {
    const error = (
      JSON.parse(body) as { error?: { status?: string; errors?: { reason?: string }[] } }
    ).error;
    return (
      RATE_LIMIT_REASONS.has(error?.status ?? '') ||
      !!error?.errors?.some((e) => RATE_LIMIT_REASONS.has(e.reason ?? ''))
    );
  } catch {
    return false;
  }
};

const toError = async (res: Response, prefix: string, body?: string) => {
  const text = body ?? (await res.text().catch(() => ''));
  return new DriveApiError(res.status, `${prefix} (${res.status})`, {
    detail: text.slice(0, 300) || undefined,
    rateLimited: res.status === 429 || (res.status === 403 && isRateLimitBody(text)),
  });
};

/** A fetch rejection worth retrying; keeps the original thrown value for the final attempt. */
class TransportError {
  readonly cause: unknown;
  constructor(cause: unknown) {
    this.cause = cause;
  }
}

const errorMessage = (e: unknown) => (typeof e === 'string' ? e : ((e as Error)?.message ?? ''));

/** Aborts and the Tauri HTTP plugin's "Request cancelled" are deliberate, not network failures. */
const isCancel = (e: unknown, signal?: AbortSignal | null) =>
  !!signal?.aborted ||
  (e as { name?: string } | null)?.name === 'AbortError' ||
  /request cancell?ed/i.test(errorMessage(e));

/** At most `length` bytes of the stream, then cancels it so the rest is not downloaded. */
const readUpTo = async (res: Response, length: number): Promise<Uint8Array> => {
  if (!res.body) return new Uint8Array(await res.arrayBuffer()).slice(0, length);
  const reader = res.body.getReader();
  const out = new Uint8Array(length);
  let filled = 0;
  while (filled < length) {
    const { done, value } = await reader.read();
    if (done) break;
    const take = Math.min(value.length, length - filled);
    out.set(value.subarray(0, take), filled);
    filled += take;
  }
  await reader.cancel().catch(() => {});
  return out.slice(0, filled);
};

const FOLDER_URL_ID = /\/folders\/([A-Za-z0-9_-]{10,})/;
const ID_PARAM = /[?&]id=([A-Za-z0-9_-]{10,})/;
const RAW_ID = /^[A-Za-z0-9_-]{10,}$/;

/** A Drive folder id from a folder URL, an `?id=` URL or a raw id; null otherwise. */
export const parseFolderIdFromInput = (input: string): string | null => {
  const trimmed = input.trim();
  if (!trimmed) return null;
  return (
    FOLDER_URL_ID.exec(trimmed)?.[1] ??
    ID_PARAM.exec(trimmed)?.[1] ??
    (RAW_ID.test(trimmed) ? trimmed : null)
  );
};

export class DriveApi {
  private readonly deps: DriveApiDeps;
  private readonly filesUrl: string;
  private readonly changesUrl: string;

  constructor(deps: DriveApiDeps) {
    this.deps = deps;
    this.filesUrl = `${deps.baseUrl ?? DEFAULT_BASE_URL}/drive/v3/files`;
    this.changesUrl = `${deps.baseUrl ?? DEFAULT_BASE_URL}/drive/v3/changes`;
  }

  async listChildren(folderId: string): Promise<DriveFile[]> {
    const q = `'${folderId.trim().replace(/'/g, '')}' in parents and trashed = false`;
    const files: DriveFile[] = [];
    let pageToken: string | undefined;
    do {
      const params = new URLSearchParams({
        q,
        supportsAllDrives: 'true',
        includeItemsFromAllDrives: 'true',
        pageSize: '1000',
        orderBy: 'folder,name',
        fields: LIST_FIELDS,
      });
      if (pageToken) params.set('pageToken', pageToken);
      const page = await this.getJson<{ files?: DriveFile[]; nextPageToken?: string }>(
        `${this.filesUrl}?${params}`,
        'Drive list failed',
      );
      files.push(...(page.files ?? []));
      pageToken = page.nextPageToken?.trim() || undefined;
    } while (pageToken);
    return files;
  }

  getFile(fileId: string): Promise<DriveFile> {
    const params = new URLSearchParams({
      supportsAllDrives: 'true',
      fields: `${FILE_FIELDS},ownedByMe`,
    });
    return this.getJson<DriveFile>(
      `${this.filesUrl}/${encodeURIComponent(fileId)}?${params}`,
      'Drive metadata failed',
    );
  }

  /** The token that `listChanges` takes to list everything that changes from now on. */
  async getStartPageToken(): Promise<string> {
    const { startPageToken } = await this.getJson<{ startPageToken: string }>(
      `${this.changesUrl}/startPageToken?supportsAllDrives=true`,
      'Drive changes failed',
    );
    return startPageToken;
  }

  /** One page of changes; the last page carries `newStartPageToken`. */
  async listChanges(pageToken: string): Promise<{
    changes: DriveChange[];
    nextPageToken?: string;
    newStartPageToken?: string;
  }> {
    const params = new URLSearchParams({
      pageToken,
      pageSize: '1000',
      spaces: 'drive',
      includeRemoved: 'true',
      restrictToMyDrive: 'false',
      supportsAllDrives: 'true',
      includeItemsFromAllDrives: 'true',
      fields: CHANGE_FIELDS,
    });
    const page = await this.getJson<{
      changes?: DriveChange[];
      nextPageToken?: string;
      newStartPageToken?: string;
    }>(`${this.changesUrl}?${params}`, 'Drive changes failed');
    return { ...page, changes: page.changes ?? [] };
  }

  mediaUrl(fileId: string): string {
    return `${this.filesUrl}/${encodeURIComponent(fileId)}?alt=media&supportsAllDrives=true`;
  }

  async readRange(fileId: string, offset: number, length: number): Promise<Uint8Array> {
    if (length <= 0) return new Uint8Array(0);
    const res = await this.send(this.mediaUrl(fileId), {
      headers: { Range: `bytes=${offset}-${offset + length - 1}` },
    });
    if (res.status === 416) return new Uint8Array(0);
    if (!res.ok) throw await toError(res, 'Drive range read failed');
    if (res.status === 200) {
      // The server ignored Range and is sending the whole file.
      if (offset > 0) {
        await res.body?.cancel().catch(() => {});
        throw new DriveApiError(
          200,
          'Drive range read failed (200): server ignored the Range header',
        );
      }
      return readUpTo(res, length);
    }
    return new Uint8Array(await res.arrayBuffer());
  }

  async downloadText(fileId: string): Promise<string> {
    const res = await this.send(this.mediaUrl(fileId), {});
    if (!res.ok) throw await toError(res, 'Drive text download failed');
    return res.text();
  }

  async download(
    fileId: string,
    opts: { onProgress?: (loaded: number, total: number) => void; signal?: AbortSignal } = {},
  ): Promise<Uint8Array> {
    const res = await this.send(this.mediaUrl(fileId), { signal: opts.signal });
    if (!res.ok) throw await toError(res, 'Drive file download failed');
    if (!res.body) return new Uint8Array(await res.arrayBuffer());
    const total = Number(res.headers.get('Content-Length')) || 0;
    const reader = res.body.getReader();
    const chunks: Uint8Array[] = [];
    let loaded = 0;
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      chunks.push(value);
      loaded += value.length;
      opts.onProgress?.(loaded, total);
    }
    const out = new Uint8Array(loaded);
    let pos = 0;
    for (const chunk of chunks) {
      out.set(chunk, pos);
      pos += chunk.length;
    }
    return out;
  }

  /** Adds the Bearer token for www.googleapis.com only; on 401 retries once with a refreshed token. */
  private async send(url: string, init: RequestInit, retryable = false): Promise<Response> {
    // With `retryable`, fetch rejections other than cancellations surface as TransportError.
    const fetchOnce = async (input: RequestInit) => {
      try {
        return await this.deps.fetchFn(url, input);
      } catch (e) {
        const deliberate = e instanceof DriveApiError || isCancel(e, init.signal);
        throw retryable && !deliberate ? new TransportError(e) : e;
      }
    };
    if (!isTokenHost(url)) return fetchOnce(init);
    const attempt = async (forceRefresh: boolean) => {
      const token = await (forceRefresh
        ? this.deps.getAccessToken({ forceRefresh: true })
        : this.deps.getAccessToken());
      const headers = new Headers(init.headers);
      headers.set('Authorization', `Bearer ${token}`);
      return fetchOnce({ ...init, headers });
    };
    const res = await attempt(false);
    return res.status === 401 ? attempt(true) : res;
  }

  /** JSON GET retried on network errors, 429/5xx and rate-limit 403s (4 attempts, Retry-After or 500/1000/2000 ms). */
  private async getJson<T>(url: string, errorPrefix: string): Promise<T> {
    const sleep = this.deps.sleep ?? ((ms: number) => new Promise((r) => setTimeout(r, ms)));
    for (let attempt = 0; ; attempt++) {
      const last = attempt >= MAX_ATTEMPTS - 1;
      let res: Response;
      try {
        res = await this.send(url, {}, true);
      } catch (e) {
        // fetch rejects with a TypeError, a string or a plain Error depending on the transport.
        if (!(e instanceof TransportError)) throw e;
        if (last) throw e.cause;
        await sleep(500 * 2 ** attempt);
        continue;
      }
      if (res.ok) return (await res.json()) as T;
      if (res.status === 403) {
        const body = await res.text().catch(() => '');
        if (!last && isRateLimitBody(body)) {
          await sleep(retryAfterMs(res.headers.get('Retry-After')) ?? 500 * 2 ** attempt);
          continue;
        }
        throw await toError(res, errorPrefix, body);
      }
      if (last || !TRANSIENT_STATUSES.has(res.status)) throw await toError(res, errorPrefix);
      await sleep(retryAfterMs(res.headers.get('Retry-After')) ?? 500 * 2 ** attempt);
    }
  }
}
