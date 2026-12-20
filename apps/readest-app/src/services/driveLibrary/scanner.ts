/**
 * Walks a Drive folder tree into books with editions, ported from AudioRead 1.x
 * LibraryScanner. Any folder holding its own EPUB/M4B/audio-track files is a
 * book (and is still walked for nested books); other folders are series.
 */
import { DriveApiError } from './driveApi';
import type { DriveApi } from './driveApi';
import { naturalSortKey, parseFolderName, parseMediaFileName, stripExtension } from './metadata';
import type { ParsedFolderName } from './metadata';
import {
  MULTI_FILE_AUDIO_KEY,
  driveFileSize,
  effectiveId,
  effectiveMimeType,
  isDriveFolder,
} from './types';
import type {
  DriveAudioEdition,
  DriveBook,
  DriveCover,
  DriveFile,
  DriveMediaFile,
  DriveScanResult,
  DriveSyncFile,
} from './types';

const AUXILIARY_FOLDERS = new Set([
  'maps',
  'maps & illustrations',
  'covers',
  'illustrations',
  'artwork',
  'extras',
]);
const SYNC_FOLDER = 'sync';
const AUDIO_TRACK_EXTENSIONS = new Set(['mp3', 'm4a', 'opus', 'ogg', 'flac', 'aac']);
const IMAGE_EXTENSIONS = new Set(['png', 'jpg', 'jpeg', 'webp']);

interface Ancestor {
  id: string;
  cleanTitle: string;
  author?: string;
  sortKey: string;
}

const ext = (name: string) => {
  const dot = name.lastIndexOf('.');
  return dot >= 0 && dot < name.length - 1 ? name.slice(dot + 1).toLowerCase() : '';
};

const compareBy =
  <T>(...keys: ((item: T) => string | number)[]) =>
  (a: T, b: T): number => {
    for (const key of keys) {
      const x = key(a);
      const y = key(b);
      if (x < y) return -1;
      if (x > y) return 1;
    }
    return 0;
  };

const toMedia = (file: DriveFile): DriveMediaFile => ({
  fileId: effectiveId(file),
  name: file.name,
  size: driveFileSize(file),
  mimeType: effectiveMimeType(file),
  modifiedTime: file.modifiedTime,
  md5Checksum: file.md5Checksum,
});

const toCover = (file: DriveFile): DriveCover => ({
  fileId: effectiveId(file),
  thumbnailLink: file.thumbnailLink,
  modifiedTime: file.modifiedTime,
  md5Checksum: file.md5Checksum,
});

/** An item's version in the scan's watch set (DriveWatchSet). */
const watchStamp = (file: DriveFile): string =>
  isDriveFolder(file)
    ? file.name
    : `${file.name}|${file.modifiedTime ?? ''}|${file.md5Checksum ?? ''}|${file.size ?? ''}`;

const sameText = (a: string, b: string) => a.toLowerCase() === b.toLowerCase();

const bracketTag = (stem: string) => /\[([^\]]*)\]/.exec(stem)?.[1]?.trim().toLowerCase();

/**
 * The .txt/image that belongs to an M4B: same stem, else the bare title, else an untagged one,
 * else the only one (when it is the folder's only M4B, or the companion names no other edition).
 */
const findBestCompanion = (
  m4b: DriveFile,
  baseTitle: string,
  candidates: DriveFile[],
  soleM4b: boolean,
) => {
  const m4bStem = stripExtension(m4b.name);
  const stem = (f: DriveFile) => stripExtension(f.name);
  return (
    candidates.find((c) => sameText(stem(c), m4bStem)) ??
    candidates.find((c) => !/[[(]/.test(stem(c)) && sameText(stem(c), baseTitle)) ??
    candidates.find((c) => !stem(c).includes('[')) ??
    (candidates.length === 1 &&
    (soleM4b || bracketTag(stem(candidates[0]!)) === bracketTag(m4bStem))
      ? candidates[0]
      : undefined)
  );
};

const syncRole = (name: string): DriveSyncFile['role'] | null => {
  const lower = name.toLowerCase();
  if (lower === 'manifest.json') return 'manifest';
  if (lower.endsWith('.gnp')) return 'gnp';
  if (lower.endsWith('.marked.epub')) return 'marked-epub';
  return null;
};

const toSyncFiles = (children: DriveFile[]): DriveSyncFile[] =>
  children
    .filter((f) => !isDriveFolder(f) && syncRole(f.name))
    .sort(compareBy((f) => f.name.toLowerCase()))
    .map((f) => ({ role: syncRole(f.name)!, label: stripExtension(f.name), file: toMedia(f) }));

const buildBook = (
  folderId: string,
  folderName: string,
  parsed: ParsedFolderName,
  files: DriveFile[],
  ancestors: Ancestor[],
): DriveBook | null => {
  const withExt = (match: (e: string) => boolean) => files.filter((f) => match(ext(f.name)));
  const epubs = withExt((e) => e === 'epub');
  const m4bs = withExt((e) => e === 'm4b');
  const tracks = withExt((e) => AUDIO_TRACK_EXTENSIONS.has(e));
  if (!epubs.length && !m4bs.length && !tracks.length) return null;

  const author = parsed.author ?? [...ancestors].reverse().find((a) => a.author?.trim())?.author;
  const txts = withExt((e) => e === 'txt');
  const images = withExt((e) => IMAGE_EXTENSIONS.has(e));

  const sortedEpubs = [...epubs].sort(
    compareBy(
      (f) => Number(/annotated/i.test(f.name)),
      (f) => Number(/illustrated/i.test(f.name)),
      (f) => f.name.length,
      (f) => f.name.toLowerCase(),
    ),
  );

  let audio: DriveAudioEdition[] = [];
  if (m4bs.length) {
    audio = [...m4bs].sort(compareBy((f) => f.name.toLowerCase())).map((m4b) => {
      const meta = parseMediaFileName(m4b.name, author);
      const txt = findBestCompanion(m4b, meta.baseTitle, txts, m4bs.length === 1);
      const cover = findBestCompanion(m4b, meta.baseTitle, images, m4bs.length === 1);
      const media = toMedia(m4b);
      return {
        key: media.fileId,
        type: 'single',
        label: meta.editionLabel,
        tracks: [media],
        chapterTxt: txt && toMedia(txt),
        cover: cover && toCover(cover),
        totalSize: media.size,
      };
    });
  } else if (tracks.length) {
    const sortedTracks = [...tracks].sort(compareBy((f) => naturalSortKey(f.name))).map(toMedia);
    audio = [
      {
        key: MULTI_FILE_AUDIO_KEY,
        type: 'multi',
        label: 'Standard',
        tracks: sortedTracks,
        totalSize: sortedTracks.reduce((sum, t) => sum + t.size, 0),
      },
    ];
  }

  const sortedImages = [...images].sort(
    compareBy(
      (f) => Number(f.name.includes('[')),
      (f) => f.name.length,
      (f) => f.name.toLowerCase(),
    ),
  );
  const fallbackCover = sortedImages[0];

  return {
    folderId,
    title: parsed.cleanTitle,
    rawFolderName: folderName,
    author,
    year: parsed.year,
    seriesPath: ancestors.map((a) => a.cleanTitle),
    ancestorIds: ancestors.map((a) => a.id),
    seriesSortKey: ancestors.map((a) => a.sortKey).join('/'),
    bookSortKey: parsed.sortKey,
    epubs: sortedEpubs.map((f) => ({
      key: effectiveId(f),
      label: parseMediaFileName(f.name, author).editionLabel,
      file: toMedia(f),
    })),
    audio,
    chapterTxts: txts.map(toMedia),
    cover: audio[0]?.cover ?? (fallbackCover && toCover(fallbackCover)),
    syncFiles: [],
  };
};

export const scanDriveLibrary = async (
  api: Pick<DriveApi, 'getFile' | 'listChildren'>,
  rootId: string,
  opts: {
    signal?: AbortSignal;
    onProgress?: (foldersVisited: number) => void;
    concurrency?: number;
  } = {},
): Promise<DriveScanResult> => {
  const { signal, onProgress, concurrency = 4 } = opts;
  // Unlike 1.x, a root that cannot be resolved or listed fails the whole scan.
  const rootMeta = await api.getFile(rootId);
  const resolvedRootId = effectiveId(rootMeta);
  const root = resolvedRootId === rootMeta.id ? rootMeta : await api.getFile(resolvedRootId);
  const rootName = root.name;

  // Listings are prefetched with bounded concurrency; the walk itself stays a
  // sequential DFS so the visited set (and so every book's series path) matches
  // the one-folder-at-a-time walk.
  const listings = new Map<string, Promise<DriveFile[]>>();
  const waiting: (() => void)[] = [];
  let active = 0;
  const list = (id: string): Promise<DriveFile[]> => {
    let listing = listings.get(id);
    if (!listing) {
      listing = (async () => {
        while (active >= concurrency) await new Promise<void>((r) => waiting.push(r));
        active++;
        try {
          return await api.listChildren(id);
        } finally {
          active--;
          waiting.shift()?.();
        }
      })();
      listing.catch(() => {}); // Rejections are handled where the walk awaits them.
      listings.set(id, listing);
    }
    return listing;
  };

  const visited = new Set<string>();
  const books: DriveBook[] = [];
  const failedFolderIds: string[] = [];
  const errorMessages: string[] = [];
  let foldersVisited = 0;

  const watchedFolders = new Set<string>();
  const watchedItems: Record<string, string> = {
    [rootMeta.id]: watchStamp(rootMeta),
    [resolvedRootId]: rootName,
  };
  const watchFolder = (id: string, children: DriveFile[]) => {
    watchedFolders.add(id);
    for (const child of children) {
      watchedItems[child.id] = watchStamp(child);
      const targetId = child.shortcutDetails?.targetId;
      // A target that is also listed itself keeps its own stamp.
      if (targetId) watchedItems[targetId] ??= '';
    }
  };

  // Only Drive refusing this one folder is a per-folder failure. A sign-in
  // failure, a 401, a lost connection or an abort stops the whole scan, and so
  // does the root, which has no healthy remainder to keep.
  const recordFolderFailure = (e: unknown, id: string, name: string) => {
    signal?.throwIfAborted();
    if (id === resolvedRootId || !(e instanceof DriveApiError) || e.status === 401) throw e;
    failedFolderIds.push(id);
    errorMessages.push(e.message || `Failed to list folder ${name}`);
  };

  const walk = async (id: string, name: string, ancestors: Ancestor[]): Promise<void> => {
    signal?.throwIfAborted();
    if (visited.has(id)) return;
    visited.add(id);
    foldersVisited++;
    onProgress?.(foldersVisited);

    let children: DriveFile[];
    try {
      children = await list(id);
    } catch (e) {
      recordFolderFailure(e, id, name);
      return;
    }
    watchFolder(id, children);

    const subFolders = children.filter(isDriveFolder);
    const files = children.filter((c) => !isDriveFolder(c));
    const folderKey = (f: DriveFile) => f.name.trim().toLowerCase();
    const walkable = subFolders.filter(
      (f) => !AUXILIARY_FOLDERS.has(folderKey(f)) && folderKey(f) !== SYNC_FOLDER,
    );
    for (const sub of walkable) {
      if (!visited.has(effectiveId(sub))) void list(effectiveId(sub));
    }

    const parsed = parseFolderName(name);
    const book = buildBook(id, name, parsed, files, ancestors);
    if (book) {
      const syncFolder = subFolders.find((f) => folderKey(f) === SYNC_FOLDER);
      if (syncFolder) {
        const syncId = effectiveId(syncFolder);
        try {
          const syncChildren = await list(syncId);
          watchFolder(syncId, syncChildren);
          book.syncFiles = toSyncFiles(syncChildren);
        } catch (e) {
          recordFolderFailure(e, syncId, syncFolder.name);
          book.syncListingFailed = true;
        }
      }
      books.push(book);
    }

    const nextAncestors =
      ancestors.length === 0 && id === resolvedRootId
        ? ancestors
        : [
            ...ancestors,
            { id, cleanTitle: parsed.cleanTitle, author: parsed.author, sortKey: parsed.sortKey },
          ];
    for (const sub of walkable) await walk(effectiveId(sub), sub.name, nextAncestors);
  };

  await walk(resolvedRootId, rootName, []);

  books.sort(
    compareBy(
      (b) => b.seriesSortKey,
      (b) => b.bookSortKey,
      (b) => b.title.toLowerCase(),
    ),
  );
  return {
    rootId: resolvedRootId,
    rootName,
    books,
    failedFolderIds,
    errorMessages,
    foldersVisited,
    watch: {
      folders: [...watchedFolders],
      items: watchedItems,
      rootOwnedByMe: root.ownedByMe === true,
    },
  };
};
