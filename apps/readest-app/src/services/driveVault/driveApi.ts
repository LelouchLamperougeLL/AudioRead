import type { DriveFile, DriveSharedDrive, TheVaultCheckResult } from './types';
import { MIME_FOLDER, MIME_SHORTCUT, resolveEffectiveId } from './types';
import type { ByteRangeReader } from './mp4Parser';

export const DRIVE_API_BASE_URL = 'https://www.googleapis.com';
const FILE_FIELDS = 'id,name,mimeType,size,parents,shortcutDetails,thumbnailLink';
const LIST_FIELDS = `nextPageToken,files(${FILE_FIELDS})`;

export class DriveApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
  ) {
    super(message);
    this.name = 'DriveApiError';
  }
}

export type FetchLike = (input: string, init?: RequestInit) => Promise<Response>;
export type SleepLike = (ms: number) => Promise<void>;

export interface DriveApiClientDeps {
  getAccessToken: () => Promise<string>;
  onUnauthorized?: () => Promise<string | null>;
  fetchFn?: FetchLike;
  sleep?: SleepLike;
}

const FOLDERS_URL_RE = /\/folders\/([A-Za-z0-9_-]{10,})/;
const ID_PARAM_RE = /[?&]id=([A-Za-z0-9_-]{10,})/;
const RAW_ID_RE = /^[A-Za-z0-9_-]{10,}$/;

export const parseFolderIdFromInput = (input: string): string | null => {
  const trimmed = input.trim();
  if (!trimmed) return null;
  const folderMatch = FOLDERS_URL_RE.exec(trimmed);
  if (folderMatch?.[1]) return folderMatch[1];
  const idMatch = ID_PARAM_RE.exec(trimmed);
  if (idMatch?.[1]) return idMatch[1];
  if (RAW_ID_RE.test(trimmed)) return trimmed;
  return null;
};

const sanitizeDriveId = (raw: string): string => raw.trim().replace(/'/g, '');

const defaultSleep: SleepLike = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

const parseRetryAfterMs = (headerValue: string | null): number | null => {
  if (!headerValue) return null;
  const sec = Number(headerValue.trim());
  if (!Number.isFinite(sec) || sec <= 0) return null;
  return Math.max(500, Math.min(10_000, sec * 1000));
};

export class DriveApiClient {
  private readonly fetchFn: FetchLike;
  private readonly sleep: SleepLike;

  constructor(private readonly deps: DriveApiClientDeps) {
    this.fetchFn = deps.fetchFn ?? ((input, init) => fetch(input, init));
    this.sleep = deps.sleep ?? defaultSleep;
  }

  mediaStreamUrl(fileId: string): string {
    const safeId = encodeURIComponent(sanitizeDriveId(fileId));
    return `${DRIVE_API_BASE_URL}/drive/v3/files/${safeId}?alt=media&supportsAllDrives=true`;
  }

  async listChildren(folderId: string): Promise<DriveFile[]> {
    const safeId = sanitizeDriveId(folderId);
    const query = `'${safeId}' in parents and trashed = false`;
    return this.queryAllPages(query, 'folder,name');
  }

  async listRootFolders(): Promise<DriveFile[]> {
    const query =
      `'root' in parents and trashed = false and ` +
      `(mimeType = '${MIME_FOLDER}' or mimeType = '${MIME_SHORTCUT}')`;
    return this.queryAllPages(query, 'name');
  }

  async listSharedWithMeFolders(): Promise<DriveFile[]> {
    const query =
      `sharedWithMe = true and trashed = false and ` +
      `(mimeType = '${MIME_FOLDER}' or mimeType = '${MIME_SHORTCUT}')`;
    return this.queryAllPages(query, 'name');
  }

  async listSharedDrives(): Promise<DriveSharedDrive[]> {
    const drives: DriveSharedDrive[] = [];
    let pageToken: string | undefined;
    do {
      const url = new URL(`${DRIVE_API_BASE_URL}/drive/v3/drives`);
      url.searchParams.set('pageSize', '100');
      if (pageToken) url.searchParams.set('pageToken', pageToken);
      const data = await this.requestJson<{
        drives?: DriveSharedDrive[];
        nextPageToken?: string;
      }>(url.toString(), 'Drive list shared drives failed');
      if (data.drives) drives.push(...data.drives);
      pageToken = data.nextPageToken || undefined;
    } while (pageToken);
    return drives;
  }

  async getFileMetadata(fileId: string): Promise<DriveFile> {
    const safeId = encodeURIComponent(sanitizeDriveId(fileId));
    const url = new URL(`${DRIVE_API_BASE_URL}/drive/v3/files/${safeId}`);
    url.searchParams.set('supportsAllDrives', 'true');
    url.searchParams.set('fields', FILE_FIELDS);
    return this.requestJson<DriveFile>(url.toString(), 'Drive metadata failed');
  }

  async downloadText(fileId: string): Promise<string> {
    const res = await this.fetchAuthedWithRetry(
      this.mediaStreamUrl(fileId),
      undefined,
      'Drive text download',
    );
    return res.text();
  }

  async downloadBytes(
    fileId: string,
    onProgress?: (loadedBytes: number, totalBytes: number) => void,
  ): Promise<Uint8Array> {
    const res = await this.fetchAuthedWithRetry(
      this.mediaStreamUrl(fileId),
      undefined,
      'Drive file download',
    );
    const totalBytes = Number(res.headers.get('content-length') ?? '0') || 0;
    const reader = res.body?.getReader();
    if (!reader) {
      const buf = new Uint8Array(await res.arrayBuffer());
      onProgress?.(buf.byteLength, totalBytes || buf.byteLength);
      return buf;
    }

    const chunks: Uint8Array[] = [];
    let loaded = 0;
    onProgress?.(0, totalBytes);
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      if (value) {
        chunks.push(value);
        loaded += value.byteLength;
        onProgress?.(loaded, totalBytes);
      }
    }

    const merged = new Uint8Array(loaded);
    let offset = 0;
    for (const chunk of chunks) {
      merged.set(chunk, offset);
      offset += chunk.byteLength;
    }
    return merged;
  }

  createRangeReader(fileId: string): ByteRangeReader {
    const url = this.mediaStreamUrl(fileId);
    return async (offset: number, length: number): Promise<Uint8Array> => {
      if (length <= 0) return new Uint8Array(0);
      const endInclusive = offset + length - 1;
      const res = await this.fetchAuthedWithRetry(
        url,
        { headers: { Range: `bytes=${offset}-${endInclusive}` } },
        'Drive range request',
      );
      return new Uint8Array(await res.arrayBuffer());
    };
  }

  /**
   * Checks whether the signed-in Google account has shared or direct access
   * to `The Vault` containing an `Audiobooks` folder.
   */
  async verifyTheVaultAudiobooksAccess(explicitVaultId?: string): Promise<TheVaultCheckResult> {
    const candidates: DriveFile[] = [];

    if (explicitVaultId?.trim()) {
      try {
        const explicit = await this.getFileMetadata(explicitVaultId.trim());
        candidates.push(explicit);
      } catch {
        // Not shared with this user or inaccessible; fall through to name discovery.
      }
    }

    const [rootFolders, sharedFolders] = await Promise.all([
      this.listRootFolders().catch(() => [] as DriveFile[]),
      this.listSharedWithMeFolders().catch(() => [] as DriveFile[]),
    ]);

    for (const entry of [...sharedFolders, ...rootFolders]) {
      if (entry.name.trim().toLowerCase() === 'the vault') {
        candidates.push(entry);
      }
    }

    const seenIds = new Set<string>();
    for (const candidate of candidates) {
      const targetId = resolveEffectiveId(candidate);
      if (!targetId || seenIds.has(targetId)) continue;
      seenIds.add(targetId);

      try {
        const children = await this.listChildren(targetId);
        const audiobooksDir = children.find((c) => c.name.trim().toLowerCase() === 'audiobooks');
        if (audiobooksDir) {
          return {
            found: true,
            vaultRootId: targetId,
            vaultName: candidate.name || 'The Vault',
            audiobooksFolderId: resolveEffectiveId(audiobooksDir),
          };
        }
      } catch {
        // Ignore inaccessible shortcut/folder and check remaining candidates.
      }
    }

    return { found: false };
  }

  private async queryAllPages(q: string, orderBy: string): Promise<DriveFile[]> {
    const results: DriveFile[] = [];
    let pageToken: string | undefined;

    do {
      const url = new URL(`${DRIVE_API_BASE_URL}/drive/v3/files`);
      url.searchParams.set('q', q);
      url.searchParams.set('supportsAllDrives', 'true');
      url.searchParams.set('includeItemsFromAllDrives', 'true');
      url.searchParams.set('pageSize', '1000');
      url.searchParams.set('orderBy', orderBy);
      url.searchParams.set('fields', LIST_FIELDS);
      if (pageToken) url.searchParams.set('pageToken', pageToken);

      const page = await this.requestJson<{
        files?: DriveFile[];
        nextPageToken?: string;
      }>(url.toString(), 'Drive list failed');

      if (page.files) results.push(...page.files);
      pageToken = page.nextPageToken || undefined;
    } while (pageToken);

    return results;
  }

  private async requestJson<T>(url: string, errorPrefix: string): Promise<T> {
    const res = await this.fetchAuthedWithRetry(url, undefined, errorPrefix);
    return (await res.json()) as T;
  }

  private async fetchAuthedWithRetry(
    url: string,
    init: RequestInit | undefined,
    errorPrefix: string,
  ): Promise<Response> {
    const maxAttempts = 4;
    let refreshedAfter401 = false;
    let token = await this.deps.getAccessToken();
    let lastError: Error | null = null;

    for (let attempt = 0; attempt < maxAttempts; attempt += 1) {
      let retryDelayMs: number | null = null;
      let res: Response | null = null;

      try {
        const headers = new Headers(init?.headers);
        headers.set('Authorization', `Bearer ${token}`);
        res = await this.fetchFn(url, { ...init, headers });
      } catch (err) {
        lastError = err instanceof Error ? err : new Error(String(err));
        if (attempt >= maxAttempts - 1) throw lastError;
        retryDelayMs = 500 * Math.pow(2, attempt);
      }

      if (res) {
        if (res.ok || res.status === 206) return res;

        if (res.status === 401 && !refreshedAfter401 && this.deps.onUnauthorized) {
          refreshedAfter401 = true;
          const nextToken = await this.deps.onUnauthorized();
          if (nextToken) {
            token = nextToken;
            continue;
          }
        }

        const errText = await res.text().catch(() => '');
        const ex = new DriveApiError(
          res.status,
          `${errorPrefix} (${res.status}): ${errText.slice(0, 300)}`,
        );
        lastError = ex;
        const isTransient = [429, 500, 502, 503, 504].includes(res.status);
        if (!isTransient || attempt >= maxAttempts - 1) {
          throw ex;
        }
        retryDelayMs =
          parseRetryAfterMs(res.headers.get('Retry-After')) ?? 500 * Math.pow(2, attempt);
      }

      if (retryDelayMs !== null) {
        await this.sleep(retryDelayMs);
      }
    }

    throw lastError ?? new DriveApiError(500, `${errorPrefix} failed after retries`);
  }
}
