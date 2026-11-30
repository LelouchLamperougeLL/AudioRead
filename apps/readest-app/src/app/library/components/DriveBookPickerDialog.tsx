'use client';

import clsx from 'clsx';
import { useEffect, useMemo, useState } from 'react';
import { MdDownload, MdHeadphones, MdMenuBook, MdPlayArrow } from 'react-icons/md';
import Dialog from '@/components/Dialog';
import { BoxedList } from '@/components/settings/primitives';
import { useAuth } from '@/context/AuthContext';
import { useEnv } from '@/context/EnvContext';
import { useAppRouter } from '@/hooks/useAppRouter';
import { useTranslation } from '@/hooks/useTranslation';
import {
  driveVaultAudioHash,
  ensureDriveBookCoverUrl,
} from '@/services/driveVault/driveVaultBookshelf';
import {
  getImportedHashForDriveEpub,
  openDriveVaultAudiobook,
  openDriveVaultEpub,
} from '@/services/driveVault/driveVaultLibrary';
import type { DriveVaultMediaFile } from '@/services/driveVault/types';
import { useDriveVaultStore } from '@/store/driveVaultStore';
import { useLibraryStore } from '@/store/libraryStore';
import { useSettingsStore } from '@/store/settingsStore';
import { eventDispatcher } from '@/utils/event';

const formatMb = (bytes: number): string =>
  bytes > 0 ? `${Math.max(0.1, bytes / (1024 * 1024)).toFixed(1)} MB` : '';

const formatSecondsCompact = (sec?: number): string => {
  if (!sec || sec <= 0 || !Number.isFinite(sec)) return '';
  const totalMin = Math.floor(sec / 60);
  const h = Math.floor(totalMin / 60);
  const m = totalMin % 60;
  return h > 0 ? `${h}h ${m}m` : `${Math.max(1, m)}m`;
};

/**
 * Folder-cover picker modal shown when clicking a Google Drive book on the main bookshelf.
 * Lets the user open any EPUB edition in the normal EPUB reader or any audiobook in the full TTS/audiobook player.
 */
export function DriveBookPickerDialog() {
  const _ = useTranslation();
  const router = useAppRouter();
  const { appService } = useEnv();
  const { user } = useAuth();
  const { settings } = useSettingsStore();
  const libraryBooks = useLibraryStore((s) => s.library);

  const activePickerBookId = useDriveVaultStore((s) => s.activePickerBookId);
  const setActivePickerBookId = useDriveVaultStore((s) => s.setActivePickerBookId);
  const loaded = useDriveVaultStore((s) => s.loaded);
  const loadCatalog = useDriveVaultStore((s) => s.loadCatalog);
  const books = useDriveVaultStore((s) => s.books);
  const coverUrls = useDriveVaultStore((s) => s.coverUrls);

  const [downloadingFileId, setDownloadingFileId] = useState<string | null>(null);
  const [downloadPct, setDownloadPct] = useState<number | null>(null);
  const [startingAudioKey, setStartingAudioKey] = useState<string | null>(null);

  useEffect(() => {
    if (activePickerBookId && !loaded) {
      void loadCatalog();
    }
  }, [activePickerBookId, loaded, loadCatalog]);

  const book = useMemo(
    () =>
      activePickerBookId ? (books.find((b) => b.bookId === activePickerBookId) ?? null) : null,
    [activePickerBookId, books],
  );

  const stubBook = useMemo(() => {
    if (!book) return null;
    const targetHash = driveVaultAudioHash(book.bookId);
    return libraryBooks.find((b) => b.hash === targetHash && !b.deletedAt) ?? null;
  }, [book, libraryBooks]);

  const coverUrl = book
    ? coverUrls[book.bookId] || stubBook?.coverImageUrl || undefined
    : undefined;

  useEffect(() => {
    if (!activePickerBookId || !appService || !book || coverUrl || !book.coverDriveFileId) return;
    void ensureDriveBookCoverUrl(appService, book).catch(() => {});
  }, [activePickerBookId, appService, book, coverUrl]);

  const epubs = useMemo(
    () => (book ? book.mediaFiles.filter((m) => m.role === 'epub') : []),
    [book],
  );
  const m4bs = useMemo(() => (book ? book.mediaFiles.filter((m) => m.role === 'm4b') : []), [book]);
  const audioTracks = useMemo(
    () =>
      book
        ? book.mediaFiles
            .filter((m) => m.role === 'audio_track')
            .sort((a, b) => a.sortOrder - b.sortOrder)
        : [],
    [book],
  );

  const activeLibraryHashSet = useMemo(() => {
    const set = new Set<string>();
    for (const item of libraryBooks) {
      if (!item.deletedAt && item.downloadedAt) {
        set.add(item.hash);
      }
    }
    return set;
  }, [libraryBooks]);

  const handleClose = () => {
    if (downloadingFileId || startingAudioKey) return;
    setActivePickerBookId(null);
  };

  const handleOpenEpub = async (epubFile: DriveVaultMediaFile) => {
    if (!book || !appService || downloadingFileId) return;
    setDownloadingFileId(epubFile.fileId);
    setDownloadPct(null);
    try {
      await openDriveVaultEpub({
        vaultBook: book,
        epubFile,
        appService,
        settings,
        isLoggedIn: !!user,
        router,
        onProgress: (loadedBytes, totalBytes) => {
          const fallbackTotal = totalBytes || epubFile.sizeBytes || 0;
          if (fallbackTotal > 0) {
            setDownloadPct(Math.min(100, Math.round((loadedBytes / fallbackTotal) * 100)));
          }
        },
      });
      setActivePickerBookId(null);
    } catch (err) {
      eventDispatcher.dispatch('toast', {
        type: 'error',
        message: err instanceof Error ? err.message : _('Failed downloading EPUB from Drive.'),
      });
    } finally {
      setDownloadingFileId(null);
      setDownloadPct(null);
    }
  };

  const handleOpenAudio = async (audioFile?: DriveVaultMediaFile) => {
    if (!book || !appService || startingAudioKey) return;
    const key = audioFile?.fileId ?? 'multi';
    setStartingAudioKey(key);
    try {
      await openDriveVaultAudiobook({
        vaultBook: book,
        audioFile,
        appService,
        router,
      });
      setActivePickerBookId(null);
    } catch (err) {
      eventDispatcher.dispatch('toast', {
        type: 'error',
        message: err instanceof Error ? err.message : _('Failed starting Drive audiobook stream.'),
      });
    } finally {
      setStartingAudioKey(null);
    }
  };

  if (!activePickerBookId) return null;

  const progressLabel = formatSecondsCompact(book?.lastAudioPositionSec);
  const totalTrackBytes = audioTracks.reduce((acc, item) => acc + (item.sizeBytes || 0), 0);
  const hasM4b = m4bs.length > 0;
  const hasTracks = audioTracks.length > 0 && !hasM4b;

  return (
    <Dialog
      isOpen={Boolean(activePickerBookId)}
      onClose={handleClose}
      title={book?.title ?? _('Google Drive')}
      bgClassName='sm:bg-black/75!'
      boxClassName='sm:min-w-[460px] sm:max-w-lg!'
    >
      <div className='bg-base-100 relative flex flex-col gap-5 overflow-y-auto px-2 pb-4 pt-1'>
        {!book ? (
          <div className='flex items-center justify-center py-8'>
            <span className='loading loading-spinner loading-md text-primary' />
          </div>
        ) : (
          <>
            <div className='flex items-start gap-3.5 px-1'>
              {coverUrl ? (
                <img
                  src={coverUrl}
                  alt={book.title}
                  className='bg-base-300 aspect-[28/41] w-20 shrink-0 rounded-md object-cover shadow-xs'
                />
              ) : (
                <div className='bg-base-200 text-base-content/50 flex aspect-[28/41] w-20 shrink-0 flex-col items-center justify-center rounded-md border border-base-300/60 p-1 text-center'>
                  {book.audioType !== 'none' ? (
                    <MdHeadphones className='h-5 w-5 opacity-70' />
                  ) : (
                    <MdMenuBook className='h-5 w-5 opacity-70' />
                  )}
                </div>
              )}

              <div className='min-w-0 flex-1 space-y-1'>
                <h3 className='line-clamp-2 text-base font-semibold leading-snug'>{book.title}</h3>
                {(book.author || book.year) && (
                  <p className='text-base-content/70 truncate text-xs'>
                    {[book.author, book.year].filter(Boolean).join(' · ')}
                  </p>
                )}
                {book.seriesPath && (
                  <p className='text-base-content/60 truncate text-xs'>{book.seriesPath}</p>
                )}
                <div className='flex flex-wrap items-center gap-1.5 pt-1'>
                  {book.hasSyncFolder && (
                    <span className='badge badge-xs badge-primary badge-soft'>
                      {_('Read-Along')}
                    </span>
                  )}
                  {book.hasMapsSubfolder && (
                    <span className='badge badge-xs badge-ghost'>{_('Maps')}</span>
                  )}
                  {progressLabel && (
                    <span className='text-primary text-[11px] font-medium'>
                      {_('Played {{time}}', { time: progressLabel })}
                    </span>
                  )}
                </div>
              </div>
            </div>

            {epubs.length > 0 && (
              <BoxedList title={_('EPUB')}>
                {epubs.map((epub) => {
                  const importedHash = getImportedHashForDriveEpub(book, epub.fileId);
                  const isOffline = Boolean(importedHash && activeLibraryHashSet.has(importedHash));
                  const isThisDownloading = downloadingFileId === epub.fileId;
                  return (
                    <button
                      key={epub.fileId}
                      type='button'
                      disabled={Boolean(downloadingFileId || startingAudioKey)}
                      onClick={() => void handleOpenEpub(epub)}
                      className={clsx(
                        'hover:bg-base-200/60 flex min-h-14 w-full items-center justify-between gap-3 px-4 py-2.5 text-left transition-colors',
                        (downloadingFileId || startingAudioKey) &&
                          !isThisDownloading &&
                          'opacity-50',
                      )}
                    >
                      <div className='flex min-w-0 flex-1 items-center gap-3'>
                        <MdMenuBook className='text-base-content/70 h-5 w-5 shrink-0' />
                        <div className='min-w-0'>
                          <p className='truncate text-sm font-medium'>
                            {epub.editionLabel || epub.fileName}
                          </p>
                          <p className='text-base-content/60 truncate text-xs'>
                            {[
                              epub.fileName !== epub.editionLabel ? epub.fileName : null,
                              formatMb(epub.sizeBytes),
                              isOffline ? _('Offline') : null,
                            ]
                              .filter(Boolean)
                              .join(' · ')}
                          </p>
                        </div>
                      </div>
                      <span className='text-primary inline-flex shrink-0 items-center gap-1.5 text-xs font-medium'>
                        {isThisDownloading ? (
                          <>
                            <span className='loading loading-spinner loading-xs' />
                            {downloadPct !== null ? `${downloadPct}%` : _('Downloading…')}
                          </>
                        ) : isOffline ? (
                          <>
                            <MdMenuBook className='h-4 w-4' />
                            {_('Open')}
                          </>
                        ) : (
                          <>
                            <MdDownload className='h-4 w-4' />
                            {_('Read EPUB')}
                          </>
                        )}
                      </span>
                    </button>
                  );
                })}
              </BoxedList>
            )}

            {(hasM4b || hasTracks) && (
              <BoxedList title={_('Audiobook')}>
                {hasM4b &&
                  m4bs.map((m4b) => {
                    const isThisStarting = startingAudioKey === m4b.fileId;
                    return (
                      <button
                        key={m4b.fileId}
                        type='button'
                        disabled={Boolean(downloadingFileId || startingAudioKey)}
                        onClick={() => void handleOpenAudio(m4b)}
                        className={clsx(
                          'hover:bg-base-200/60 flex min-h-14 w-full items-center justify-between gap-3 px-4 py-2.5 text-left transition-colors',
                          (downloadingFileId || startingAudioKey) &&
                            !isThisStarting &&
                            'opacity-50',
                        )}
                      >
                        <div className='flex min-w-0 flex-1 items-center gap-3'>
                          <MdHeadphones className='text-base-content/70 h-5 w-5 shrink-0' />
                          <div className='min-w-0'>
                            <p className='truncate text-sm font-medium'>
                              {m4b.editionLabel || m4b.fileName}
                            </p>
                            <p className='text-base-content/60 truncate text-xs'>
                              {[
                                m4b.fileName !== m4b.editionLabel ? m4b.fileName : null,
                                formatMb(m4b.sizeBytes),
                                progressLabel
                                  ? _('Played {{time}}', { time: progressLabel })
                                  : null,
                              ]
                                .filter(Boolean)
                                .join(' · ')}
                            </p>
                          </div>
                        </div>
                        <span className='text-primary inline-flex shrink-0 items-center gap-1 text-xs font-medium'>
                          {isThisStarting ? (
                            <span className='loading loading-spinner loading-xs' />
                          ) : (
                            <MdPlayArrow className='h-4 w-4' />
                          )}
                          {progressLabel ? _('Resume') : _('Listen')}
                        </span>
                      </button>
                    );
                  })}

                {hasTracks && (
                  <button
                    type='button'
                    disabled={Boolean(downloadingFileId || startingAudioKey)}
                    onClick={() => void handleOpenAudio()}
                    className={clsx(
                      'hover:bg-base-200/60 flex min-h-14 w-full items-center justify-between gap-3 px-4 py-2.5 text-left transition-colors',
                      (downloadingFileId || startingAudioKey) &&
                        startingAudioKey !== 'multi' &&
                        'opacity-50',
                    )}
                  >
                    <div className='flex min-w-0 flex-1 items-center gap-3'>
                      <MdHeadphones className='text-base-content/70 h-5 w-5 shrink-0' />
                      <div className='min-w-0'>
                        <p className='truncate text-sm font-medium'>{book.title}</p>
                        <p className='text-base-content/60 truncate text-xs'>
                          {[
                            _('{{count}} tracks', { count: audioTracks.length }),
                            formatMb(totalTrackBytes),
                            progressLabel ? _('Played {{time}}', { time: progressLabel }) : null,
                          ]
                            .filter(Boolean)
                            .join(' · ')}
                        </p>
                      </div>
                    </div>
                    <span className='text-primary inline-flex shrink-0 items-center gap-1 text-xs font-medium'>
                      {startingAudioKey === 'multi' ? (
                        <span className='loading loading-spinner loading-xs' />
                      ) : (
                        <MdPlayArrow className='h-4 w-4' />
                      )}
                      {progressLabel ? _('Resume') : _('Listen')}
                    </span>
                  </button>
                )}
              </BoxedList>
            )}

            {epubs.length === 0 && !hasM4b && !hasTracks && (
              <p className='text-base-content/65 py-6 text-center text-sm'>
                {_('No playable audiobook or EPUB files were found in this folder.')}
              </p>
            )}
          </>
        )}
      </div>
    </Dialog>
  );
}
