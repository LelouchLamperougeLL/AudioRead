/**
 * Google Drive v3 REST client for the Drive library, ported from AudioRead 1.x
 * DriveApiClient + its auth interceptor. Transport and tokens are injected.
 */
import type { DriveFile } from './types';

export interface DriveApiDeps {
  fetchFn: (input: string, init: RequestInit) => Promise<Response>;
  getAccessToken: (opts?: { forceRefresh?: boolean }) => Promise<string>;
  sleep?: (ms: number) => Promise<void>;
  baseUrl?: string;
}

export class DriveApiError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = 'DriveApiError';
    this.status = status;
  }
}

const DEFAULT_BASE_URL = 'https://www.googleapis.com';
const FILE_FIELDS =
  'id,name,mimeType,size,modifiedTime,md5Checksum,parents,shortcutDetails,thumbnailLink';
const LIST_FIELDS = `nextPageToken,files(${FILE_FIELDS})`;
const MAX_ATTEMPTS = 4;
const TRANSIENT_STATUSES = new Set([429, 500, 502, 503, 504]);
// Only the Drive API host gets the token: googleusercontent.com serves arbitrary user content.
const TOKEN_HOST = 'www.googleapis.com';

const isTokenHost = (url: string) => new URL(url).hostname.toLowerCase() === TOKEN_HOST;

const retryAfterMs = (header: string | null): number | null => {
  const seconds = Number.parseInt(header ?? '', 10);
  return Number.isFinite(seconds) ? Math.min(10_000, Math.max(500, seconds * 1000)) : null;
};

const toError = async (res: Response, prefix: string) =>
  new DriveApiError(
    res.status,
    `${prefix} (${res.status}): ${(await res.text().catch(() => '')).slice(0, 300)}`,
  );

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

  constructor(deps: DriveApiDeps) {
    this.deps = deps;
    this.filesUrl = `${deps.baseUrl ?? DEFAULT_BASE_URL}/drive/v3/files`;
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
    const params = new URLSearchParams({ supportsAllDrives: 'true', fields: FILE_FIELDS });
    return this.getJson<DriveFile>(
      `${this.filesUrl}/${encodeURIComponent(fileId)}?${params}`,
      'Drive metadata failed',
    );
  }

  mediaUrl(fileId: string): string {
    return `${this.filesUrl}/${encodeURIComponent(fileId)}?alt=media&supportsAllDrives=true`;
  }

  async readRange(fileId: string, offset: number, length: number): Promise<Uint8Array> {
    if (length <= 0) return new Uint8Array(0);
    const res = await this.send(this.mediaUrl(fileId), {
      headers: { Range: `bytes=${offset}-${offset + length - 1}` },
    });
    if (!res.ok) throw await toError(res, 'Drive range read failed');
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
  private async send(url: string, init: RequestInit): Promise<Response> {
    if (!isTokenHost(url)) return this.deps.fetchFn(url, init);
    const attempt = async (forceRefresh: boolean) => {
      const token = await (forceRefresh
        ? this.deps.getAccessToken({ forceRefresh: true })
        : this.deps.getAccessToken());
      const headers = new Headers(init.headers);
      headers.set('Authorization', `Bearer ${token}`);
      return this.deps.fetchFn(url, { ...init, headers });
    };
    const res = await attempt(false);
    return res.status === 401 ? attempt(true) : res;
  }

  /** JSON GET retried on network errors and 429/5xx (4 attempts, Retry-After or 500/1000/2000 ms). */
  private async getJson<T>(url: string, errorPrefix: string): Promise<T> {
    const sleep = this.deps.sleep ?? ((ms: number) => new Promise((r) => setTimeout(r, ms)));
    for (let attempt = 0; ; attempt++) {
      const last = attempt >= MAX_ATTEMPTS - 1;
      let res: Response;
      try {
        res = await this.send(url, {});
      } catch (e) {
        // fetch rejects with a TypeError on network failure.
        if (last || !(e instanceof TypeError)) throw e;
        await sleep(500 * 2 ** attempt);
        continue;
      }
      if (res.ok) return (await res.json()) as T;
      if (last || !TRANSIENT_STATUSES.has(res.status)) throw await toError(res, errorPrefix);
      await sleep(retryAfterMs(res.headers.get('Retry-After')) ?? 500 * 2 ** attempt);
    }
  }
}
