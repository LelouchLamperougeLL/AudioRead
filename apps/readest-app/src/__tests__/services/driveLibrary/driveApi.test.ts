// @vitest-environment node
import { describe, expect, it, vi } from 'vitest';
import {
  DriveApi,
  DriveApiError,
  loggableError,
  parseFolderIdFromInput,
} from '@/services/driveLibrary/driveApi';
import { effectiveId, isDriveFolder } from '@/services/driveLibrary/types';

type Call = { url: string; init: RequestInit };

const json = (body: unknown, status = 200, headers: Record<string, string> = {}) =>
  new Response(JSON.stringify(body), { status, headers });

const setup = (responses: unknown[], baseUrl?: string) => {
  const calls: Call[] = [];
  const fetchFn = vi.fn(async (url: string, init: RequestInit) => {
    calls.push({ url, init });
    const next = responses.shift();
    if (!next) throw new Error('no response queued');
    if (next instanceof Response) return next;
    throw next;
  });
  const getAccessToken = vi.fn(async (opts?: { forceRefresh?: boolean }) =>
    opts?.forceRefresh ? 'new_token' : 'old_token',
  );
  const sleep = vi.fn(async (_ms: number) => {});
  const api = new DriveApi({ fetchFn, getAccessToken, sleep, baseUrl });
  const auth = (i: number) => new Headers(calls[i]!.init.headers).get('Authorization');
  return { api, calls, fetchFn, getAccessToken, sleep, auth };
};

describe('DriveApi.listChildren', () => {
  it('sends the all-drives params and follows nextPageToken', async () => {
    const { api, calls, auth } = setup([
      json({
        nextPageToken: 'page2',
        files: [{ id: 'f1', name: 'Dune', mimeType: 'application/vnd.google-apps.folder' }],
      }),
      json({
        files: [
          {
            id: 'sc1',
            name: 'The Vault',
            mimeType: 'application/vnd.google-apps.shortcut',
            shortcutDetails: {
              targetId: 'target_vault',
              targetMimeType: 'application/vnd.google-apps.folder',
            },
          },
        ],
      }),
    ]);

    const files = await api.listChildren(" root_id'x ");
    expect(files).toHaveLength(2);
    expect(effectiveId(files[0]!)).toBe('f1');
    expect(effectiveId(files[1]!)).toBe('target_vault');
    expect(isDriveFolder(files[1]!)).toBe(true);

    const url1 = new URL(calls[0]!.url);
    expect(url1.origin + url1.pathname).toBe('https://www.googleapis.com/drive/v3/files');
    expect(url1.searchParams.get('q')).toBe("'root_idx' in parents and trashed = false");
    expect(url1.searchParams.get('supportsAllDrives')).toBe('true');
    expect(url1.searchParams.get('includeItemsFromAllDrives')).toBe('true');
    expect(url1.searchParams.get('pageSize')).toBe('1000');
    expect(url1.searchParams.get('orderBy')).toBe('folder,name');
    expect(url1.searchParams.get('fields')).toBe(
      'nextPageToken,files(id,name,mimeType,size,modifiedTime,md5Checksum,parents,shortcutDetails,thumbnailLink)',
    );
    expect(url1.searchParams.get('pageToken')).toBeNull();
    expect(new URL(calls[1]!.url).searchParams.get('pageToken')).toBe('page2');
    expect(auth(0)).toBe('Bearer old_token');
  });

  it('retries a transient 503 and succeeds', async () => {
    const { api, calls, sleep } = setup([
      new Response('unavailable', { status: 503 }),
      json({ files: [{ id: 'b1', name: 'Recovered Book', mimeType: 'x' }] }),
    ]);
    const files = await api.listChildren('root_id');
    expect(files.map((f) => f.id)).toEqual(['b1']);
    expect(calls).toHaveLength(2);
    expect(sleep).toHaveBeenCalledWith(500);
  });

  it('uses Retry-After clamped to 500..10000 ms, then backs off, and gives up after 4 attempts', async () => {
    const { api, calls, sleep } = setup([
      new Response('', { status: 429, headers: { 'Retry-After': '60' } }),
      new TypeError('network down'),
      new Response('', { status: 500 }),
      new Response('still down', { status: 502 }),
    ]);
    const err = await api.listChildren('root_id').catch((e: unknown) => e);
    expect(err).toBeInstanceOf(DriveApiError);
    expect((err as DriveApiError).status).toBe(502);
    expect((err as DriveApiError).message).toBe('Drive list failed (502)');
    expect((err as DriveApiError).detail).toBe('still down');
    expect(calls).toHaveLength(4);
    expect(sleep.mock.calls.map((c) => c[0])).toEqual([10_000, 1000, 2000]);
  });

  it.each([
    ['a string', 'error sending request for url'],
    ['a plain Error', new Error('error sending request for url')],
  ])('retries when the transport rejects with %s', async (_label, failure) => {
    const { api, calls, sleep } = setup([failure, json({ files: [{ id: 'b1' }] })]);
    expect((await api.listChildren('root_id')).map((f) => f.id)).toEqual(['b1']);
    expect(calls).toHaveLength(2);
    expect(sleep).toHaveBeenCalledWith(500);
  });

  it('rethrows the original rejection after the last attempt', async () => {
    const { api, calls } = setup(['down', 'down', 'down', 'down']);
    expect(await api.listChildren('root_id').catch((e: unknown) => e)).toBe('down');
    expect(calls).toHaveLength(4);
  });

  it('does not retry a DriveApiError thrown by the transport', async () => {
    const failure = new DriveApiError(400, 'bad');
    const { api, calls } = setup([failure, json({ files: [] })]);
    expect(await api.listChildren('root_id').catch((e: unknown) => e)).toBe(failure);
    expect(calls).toHaveLength(1);
  });

  it.each([
    ['an AbortError', Object.assign(new Error('aborted'), { name: 'AbortError' })],
    ['a plugin cancel string', 'Request cancelled'],
    ['a plugin cancel Error', new Error('Request cancelled')],
  ])('does not retry %s', async (_label, failure) => {
    const { api, calls } = setup([failure, json({ files: [] })]);
    expect(await api.listChildren('root_id').catch((e: unknown) => e)).toBe(failure);
    expect(calls).toHaveLength(1);
  });

  it('does not retry an error thrown by getAccessToken', async () => {
    const failure = new Error('token endpoint unreachable');
    const calls: string[] = [];
    const api = new DriveApi({
      fetchFn: async (url) => {
        calls.push(url);
        return json({ files: [] });
      },
      getAccessToken: async () => {
        throw failure;
      },
      sleep: async () => {},
    });
    expect(await api.listChildren('root_id').catch((e: unknown) => e)).toBe(failure);
    expect(calls).toHaveLength(0);
  });

  it.each([
    ['error.errors[].reason', { error: { errors: [{ reason: 'userRateLimitExceeded' }] } }],
    ['reason rateLimitExceeded', { error: { errors: [{ reason: 'rateLimitExceeded' }] } }],
    ['error.status', { error: { status: 'rateLimitExceeded' } }],
  ])('retries a 403 rate limit signalled by %s', async (_label, body) => {
    const { api, calls, sleep } = setup([json(body, 403), json({ files: [{ id: 'b1' }] })]);
    expect((await api.listChildren('root_id')).map((f) => f.id)).toEqual(['b1']);
    expect(calls).toHaveLength(2);
    expect(sleep).toHaveBeenCalledWith(500);
  });

  it('throws other 403s at once', async () => {
    const { api, calls } = setup([
      json({ error: { errors: [{ reason: 'forbidden' }] } }, 403),
      json({ files: [] }),
    ]);
    const err = (await api.listChildren('root_id').catch((e: unknown) => e)) as DriveApiError;
    expect(err.status).toBe(403);
    expect(err.message).toBe('Drive list failed (403)');
    expect(err.detail).toContain('forbidden');
    expect(calls).toHaveLength(1);
  });

  it('keeps the body out of the message, in detail, at most 300 characters', async () => {
    const { api } = setup([new Response('x'.repeat(400), { status: 403 })]);
    const err = (await api.listChildren('a').catch((e: unknown) => e)) as DriveApiError;
    expect(err.status).toBe(403);
    expect(err.message).toBe('Drive list failed (403)');
    expect(err.detail).toHaveLength(300);
  });

  it('marks a rate-limited 403 and a 429 as rate-limited', async () => {
    const rateLimited = json({ error: { errors: [{ reason: 'rateLimitExceeded' }] } }, 403);
    const forbidden = json({ error: { errors: [{ reason: 'forbidden' }] } }, 403);
    const run = async (responses: Response[]) => {
      const { api } = setup(responses);
      return (await api.listChildren('a').catch((e: unknown) => e)) as DriveApiError;
    };
    const limited403 = await run(Array.from({ length: 4 }, () => rateLimited.clone()));
    expect(limited403.status).toBe(403);
    expect(limited403.rateLimited).toBe(true);
    const limited429 = await run(
      Array.from({ length: 4 }, () => new Response('', { status: 429 })),
    );
    expect(limited429.status).toBe(429);
    expect(limited429.rateLimited).toBe(true);
    const plain403 = await run([forbidden]);
    expect(plain403.status).toBe(403);
    expect(plain403.rateLimited).toBe(false);
  });
});

describe('loggableError', () => {
  it('reduces a DriveApiError to its message, marking a rate limit, and drops the body', () => {
    const detail = '{"error":"SENTINEL-FOLDER-ID"}';
    expect(loggableError(new DriveApiError(403, 'Drive list failed (403)', { detail }))).toBe(
      'Drive list failed (403)',
    );
    const limited = new DriveApiError(403, 'Drive list failed (403)', {
      detail,
      rateLimited: true,
    });
    expect(loggableError(limited)).toBe('Drive list failed (403) (rate limited)');
    expect(String(loggableError(limited))).not.toContain('SENTINEL');
  });

  // How the HTTP plugin words a request that failed in transport.
  const TRANSPORT =
    "error sending request for url (https://www.googleapis.com/drive/v3/files?q='SENTINEL-ID'+in+parents&pageSize=1000)";

  it('keeps the message of a string and drops its URL', () => {
    expect(loggableError(TRANSPORT)).toBe('error sending request for url (<url>)');
    expect(loggableError('text')).toBe('text');
  });

  it('reduces an Error to its name and message, without the URL or the stack', () => {
    const error = new TypeError(TRANSPORT);
    expect(error.stack).toContain('SENTINEL-ID');
    expect(loggableError(error)).toBe('TypeError: error sending request for url (<url>)');
  });

  it('replaces every http and https URL, whatever follows it', () => {
    expect(
      loggableError('HTTP://127.0.0.1:5/s/media?u=SENTINEL, then "https://a.example/SENTINEL".'),
    ).toBe('<url>, then "<url>".');
    expect(loggableError(new DriveApiError(0, 'failed at https://a.example/SENTINEL'))).toBe(
      'failed at <url>',
    );
  });

  it('returns a string for any other value', () => {
    expect(loggableError(undefined)).toBe('undefined');
    expect(loggableError({ toString: () => 'at https://a.example/SENTINEL' })).toBe('at <url>');
  });
});

describe('DriveApi auth', () => {
  it('refreshes the token exactly once on 401 and then succeeds', async () => {
    const { api, getAccessToken, auth } = setup([
      new Response('', { status: 401 }),
      json({ id: 'f', name: 'Folder', mimeType: 'x' }),
    ]);
    expect((await api.getFile('f')).name).toBe('Folder');
    expect(getAccessToken.mock.calls).toEqual([[], [{ forceRefresh: true }]]);
    expect(auth(1)).toBe('Bearer new_token');
  });

  it('throws when the refreshed token also gets 401', async () => {
    const { api, getAccessToken, calls } = setup([
      new Response('', { status: 401 }),
      new Response('nope', { status: 401 }),
    ]);
    const err = (await api.getFile('f').catch((e: unknown) => e)) as DriveApiError;
    expect(err).toBeInstanceOf(DriveApiError);
    expect(err.status).toBe(401);
    expect(calls).toHaveLength(2);
    expect(getAccessToken).toHaveBeenCalledTimes(2);
  });

  it('sends no Authorization and never refreshes for a non-Google host', async () => {
    const { api, getAccessToken, auth } = setup(
      [new Response('', { status: 401 })],
      'http://localhost:8080',
    );
    const err = (await api.getFile('f').catch((e: unknown) => e)) as DriveApiError;
    expect(err.status).toBe(401);
    expect(auth(0)).toBeNull();
    expect(getAccessToken).not.toHaveBeenCalled();
  });

  it.each([
    'https://lh3.googleusercontent.com',
    'https://oauth2.googleapis.com',
    'https://evilgoogleapis.com',
  ])('sends no Authorization to %s (only www.googleapis.com gets the token)', async (baseUrl) => {
    const { api, auth, getAccessToken } = setup([json({ files: [] })], baseUrl);
    await api.listChildren('a');
    expect(auth(0)).toBeNull();
    expect(getAccessToken).not.toHaveBeenCalled();
  });
});

describe('DriveApi changes', () => {
  it('getStartPageToken asks for the start token', async () => {
    const { api, calls, auth } = setup([json({ startPageToken: 'start-1' })]);
    expect(await api.getStartPageToken()).toBe('start-1');
    expect(calls.map((c) => c.url)).toEqual([
      'https://www.googleapis.com/drive/v3/changes/startPageToken?supportsAllDrives=true',
    ]);
    expect(auth(0)).toBe('Bearer old_token');
  });

  it('listChanges sends the changes query', async () => {
    const change = { changeType: 'file', removed: false, fileId: 'f', file: { parents: ['p'] } };
    const { api, calls, auth } = setup([
      json({ changes: [change], nextPageToken: 'p2' }),
      json({ newStartPageToken: 't2' }),
    ]);
    expect(await api.listChanges('t1')).toEqual({ changes: [change], nextPageToken: 'p2' });
    expect(await api.listChanges('p2')).toEqual({ changes: [], newStartPageToken: 't2' });

    const url = new URL(calls[0]!.url);
    expect(url.origin + url.pathname).toBe('https://www.googleapis.com/drive/v3/changes');
    expect(Object.fromEntries(url.searchParams)).toEqual({
      pageToken: 't1',
      pageSize: '1000',
      spaces: 'drive',
      includeRemoved: 'true',
      restrictToMyDrive: 'false',
      supportsAllDrives: 'true',
      includeItemsFromAllDrives: 'true',
      fields:
        'nextPageToken,newStartPageToken,changes(changeType,removed,fileId,file(parents,shortcutDetails/targetId))',
    });
    expect(new URL(calls[1]!.url).searchParams.get('pageToken')).toBe('p2');
    expect(auth(0)).toBe('Bearer old_token');
  });

  it('getFile asks for ownedByMe', async () => {
    const { api, calls } = setup([json({ id: 'f', name: 'F', mimeType: 'x', ownedByMe: true })]);
    expect((await api.getFile('f')).ownedByMe).toBe(true);
    expect(new URL(calls[0]!.url).searchParams.get('fields')).toMatch(/,ownedByMe$/);
  });
});

describe('DriveApi media', () => {
  it('builds the media URL', () => {
    const { api } = setup([]);
    expect(api.mediaUrl('abc')).toBe(
      'https://www.googleapis.com/drive/v3/files/abc?alt=media&supportsAllDrives=true',
    );
  });

  it('reads a byte range with a Range header and accepts 206', async () => {
    const { api, calls, auth } = setup([new Response(new Uint8Array([1, 2, 3]), { status: 206 })]);
    expect(await api.readRange('abc', 10, 3)).toEqual(new Uint8Array([1, 2, 3]));
    expect(calls[0]!.url).toBe(api.mediaUrl('abc'));
    expect(new Headers(calls[0]!.init.headers).get('Range')).toBe('bytes=10-12');
    expect(auth(0)).toBe('Bearer old_token');
  });

  it('returns an empty array on HTTP 416', async () => {
    const { api } = setup([new Response('range not satisfiable', { status: 416 })]);
    expect(await api.readRange('abc', 500, 10)).toEqual(new Uint8Array(0));
  });

  const trackedBody = (chunks: number[][]) => {
    const cancel = vi.fn();
    const queue = [...chunks];
    const body = new ReadableStream<Uint8Array>({
      pull(controller) {
        const next = queue.shift();
        if (next) controller.enqueue(new Uint8Array(next));
        else controller.close();
      },
      cancel,
    });
    return { body, cancel };
  };

  it('cancels the body and throws when a 200 answers a read at a non-zero offset', async () => {
    const { body, cancel } = trackedBody([[1, 2, 3]]);
    const { api } = setup([new Response(body, { status: 200 })]);
    const err = (await api.readRange('abc', 10, 3).catch((e: unknown) => e)) as DriveApiError;
    expect(err).toBeInstanceOf(DriveApiError);
    expect(err.status).toBe(200);
    expect(cancel).toHaveBeenCalled();
  });

  it('reads only length bytes from a 200 at offset 0, then cancels the body', async () => {
    const { body, cancel } = trackedBody([
      [1, 2],
      [3, 4],
      [5, 6],
    ]);
    const { api } = setup([new Response(body, { status: 200 })]);
    expect(await api.readRange('abc', 0, 3)).toEqual(new Uint8Array([1, 2, 3]));
    expect(cancel).toHaveBeenCalled();
  });

  it('returns an empty array for a non-positive length without a request', async () => {
    const { api, calls } = setup([]);
    expect(await api.readRange('abc', 0, 0)).toEqual(new Uint8Array(0));
    expect(calls).toHaveLength(0);
  });

  it('downloads text', async () => {
    const { api } = setup([new Response('00:00 Intro')]);
    expect(await api.downloadText('t')).toBe('00:00 Intro');
  });

  it('streams a download with progress and passes the abort signal', async () => {
    const stream = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(new Uint8Array([1, 2]));
        controller.enqueue(new Uint8Array([3]));
        controller.close();
      },
    });
    const { api, calls } = setup([
      new Response(stream, { status: 200, headers: { 'Content-Length': '3' } }),
    ]);
    const progress: [number, number][] = [];
    const signal = new AbortController().signal;
    const bytes = await api.download('e', { signal, onProgress: (l, t) => progress.push([l, t]) });
    expect(bytes).toEqual(new Uint8Array([1, 2, 3]));
    expect(progress).toEqual([
      [2, 3],
      [3, 3],
    ]);
    expect(calls[0]!.init.signal).toBe(signal);
  });

  it('throws DriveApiError on a failed download without retrying', async () => {
    const { api, calls } = setup([new Response('gone', { status: 404 })]);
    const err = (await api.download('e').catch((e: unknown) => e)) as DriveApiError;
    expect(err.status).toBe(404);
    expect(calls).toHaveLength(1);
  });
});

describe('parseFolderIdFromInput', () => {
  it('extracts Drive ids from URLs and raw ids', () => {
    const id = '1SyntheticFolderId_0123456789-ab';
    expect(parseFolderIdFromInput(`https://drive.google.com/drive/folders/${id}?usp=sharing`)).toBe(
      id,
    );
    expect(parseFolderIdFromInput(`https://drive.google.com/open?id=${id}`)).toBe(id);
    expect(parseFolderIdFromInput(id)).toBe(id);
    expect(parseFolderIdFromInput('not valid')).toBeNull();
    expect(parseFolderIdFromInput('  ')).toBeNull();
  });
});
