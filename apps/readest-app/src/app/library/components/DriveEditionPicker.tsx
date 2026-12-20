'use client';

import clsx from 'clsx';
import { useCallback, useEffect, useRef, useState } from 'react';
import { PiGoogleDriveLogo } from 'react-icons/pi';
import { MdRefresh } from 'react-icons/md';
import Alert, { destructiveConfirmClass } from '@/components/Alert';
import Dialog from '@/components/Dialog';
import ModalPortal from '@/components/ModalPortal';
import { BoxedList } from '@/components/settings/primitives';
import {
  drivePickerConnectRow,
  runDriveLibrarySync,
} from '@/components/settings/integrations/driveLibraryActions';
import { useEnv } from '@/context/EnvContext';
import { useAppRouter } from '@/hooks/useAppRouter';
import { useTranslation, type TranslationFunc } from '@/hooks/useTranslation';
import {
  loadDrivePickerModel,
  type DriveAudioOption,
  type DriveEditionRef,
  type DriveEpubOption,
  type DrivePickerModel,
} from '@/services/driveLibrary/editions';
import { loggableError } from '@/services/driveLibrary/driveApi';
import { openDriveEpub } from '@/services/driveLibrary/openDriveEpub';
import { setLastEdition } from '@/services/driveLibrary/state';
import { getGoogleConnectionState } from '@/services/sync/providers/gdrive/googleConnection';
import { useDrivePickerStore } from '@/store/drivePickerStore';
import { useLibraryStore } from '@/store/libraryStore';
import { hasDriveCopies, removeDriveCopies } from '@/app/library/utils/driveCopies';
import type { Book } from '@/types/book';
import { formatBytes } from '@/utils/book';
import { formatDuration } from '@/utils/duration';
import { eventDispatcher } from '@/utils/event';
import { navigateToReader } from '@/utils/nav';

interface DriveEditionPickerProps {
  /** Not connected: close the picker and open the Google account prompt (intent `library`). */
  onConnect: () => void;
}

interface DownloadState {
  key: string;
  loaded: number;
  total: number;
}

const toMinutes = (sec: number) => Math.max(1, Math.round(sec / 60));

const audioDetail = (_: TranslationFunc, option: DriveAudioOption): string => {
  const parts = [
    option.trackCount === 1 ? _('1 track') : _('{{count}} tracks', { count: option.trackCount }),
  ];
  const size = formatBytes(option.size);
  if (size) parts.push(size);
  if (option.positionSec && option.positionSec > 0) {
    parts.push(_('Resume at {{time}}', { time: formatDuration(toMinutes(option.positionSec), _) }));
  } else if (option.durationSec && option.durationSec > 0) {
    parts.push(formatDuration(toMinutes(option.durationSec), _));
  }
  return parts.join(' · ');
};

/** One tappable edition row: the boxed-list row anatomy as a button. */
const EditionRow: React.FC<{
  title: string;
  detail?: string;
  badge?: string;
  disabled?: boolean;
  onClick: () => void;
  children?: React.ReactNode;
}> = ({ title, detail, badge, disabled, onClick, children }) => (
  <button
    type='button'
    onClick={onClick}
    disabled={disabled}
    className={clsx(
      'flex min-h-14 w-full items-center gap-3 py-2 pe-4 text-start',
      'hover:bg-base-200/40 transition-colors duration-150',
      'focus-visible:ring-base-content/15 focus-visible:outline-hidden focus-visible:ring-2 focus-visible:ring-inset',
      disabled && 'cursor-not-allowed opacity-60',
    )}
  >
    <span className='flex min-w-0 flex-1 flex-col gap-0.5'>
      <span className='truncate'>{title}</span>
      {detail && <span className='text-base-content/70 truncate text-[0.85em]'>{detail}</span>}
      {children}
    </span>
    {badge && <span className='badge badge-sm badge-ghost eink-bordered shrink-0'>{badge}</span>}
  </button>
);

/**
 * Pick how to open a Drive library book: one of its EPUB editions in the reader
 * (downloaded on first use) or one of its audio editions in the player.
 */
const DriveEditionPicker: React.FC<DriveEditionPickerProps> = ({ onConnect }) => {
  const _ = useTranslation();
  const router = useAppRouter();
  const { appService } = useEnv();
  const book = useDrivePickerStore((s) => s.book);
  const closePicker = useDrivePickerStore((s) => s.close);
  const [model, setModel] = useState<DrivePickerModel | null>(null);
  const [connectRow, setConnectRow] = useState<'none' | 'connect' | 'reconnect'>('none');
  const [loadError, setLoadError] = useState(false);
  const [download, setDownload] = useState<DownloadState | null>(null);
  const [rowError, setRowError] = useState<string | null>(null);
  const [rescanning, setRescanning] = useState(false);
  const [confirmRemove, setConfirmRemove] = useState(false);
  const [removing, setRemoving] = useState(false);
  const hasCopies = useLibraryStore((s) => !!book && hasDriveCopies(s.library, book.hash));
  const abortRef = useRef<AbortController | null>(null);

  const load = useCallback(
    async (stub: Book) => {
      if (!appService) return;
      setLoadError(false);
      try {
        const [next, state] = await Promise.all([
          loadDrivePickerModel(appService, stub),
          getGoogleConnectionState().catch(() => null),
        ]);
        if (useDrivePickerStore.getState().book?.hash !== stub.hash) return;
        setModel(next);
        setConnectRow(drivePickerConnectRow(state));
      } catch (e) {
        console.warn('[drive-library] picker model failed', loggableError(e));
        setLoadError(true);
      }
    },
    [appService],
  );

  useEffect(() => {
    setModel(null);
    setDownload(null);
    setRowError(null);
    setConfirmRemove(false);
    if (book) void load(book);
  }, [book, load]);

  // Closing (or switching books) cancels a running download.
  useEffect(
    () => () => {
      abortRef.current?.abort();
      abortRef.current = null;
    },
    [book],
  );

  const close = () => {
    abortRef.current?.abort();
    abortRef.current = null;
    closePicker();
  };

  const rememberEdition = async (stub: Book, edition: DriveEditionRef) => {
    if (!appService) return;
    try {
      await setLastEdition(appService, stub.hash, edition);
    } catch (e) {
      console.warn('[drive-library] could not save the last edition', loggableError(e));
    }
  };

  const openEpub = async (option: DriveEpubOption) => {
    if (!book || !appService || download) return;
    const controller = new AbortController();
    abortRef.current = controller;
    setRowError(null);
    setDownload({ key: option.key, loaded: 0, total: option.size });
    try {
      const copy = await openDriveEpub(appService, book, option.key, {
        signal: controller.signal,
        onProgress: (loaded, total) => {
          if (!controller.signal.aborted) setDownload({ key: option.key, loaded, total });
        },
      });
      if (controller.signal.aborted) return;
      await rememberEdition(book, { kind: 'epub', key: option.key });
      abortRef.current = null;
      closePicker();
      navigateToReader(router, [copy.hash]);
    } catch (e) {
      if (controller.signal.aborted) return;
      console.warn('[drive-library] EPUB download failed', loggableError(e));
      setRowError(option.key);
      setDownload(null);
      abortRef.current = null;
    }
  };

  const openAudio = async (option: DriveAudioOption) => {
    if (!book || download) return;
    await rememberEdition(book, { kind: 'audio', key: option.key });
    closePicker();
    router.push(`/player?id=${book.hash}`);
  };

  const rescan = async () => {
    if (!book || rescanning) return;
    setRescanning(true);
    await runDriveLibrarySync(appService, _);
    setRescanning(false);
    await load(book);
  };

  const removeCopies = async () => {
    setConfirmRemove(false);
    if (!book || !appService) return;
    setRemoving(true);
    try {
      await removeDriveCopies(appService, book);
    } catch (e) {
      console.warn('[drive-library] could not remove the offline copies', loggableError(e));
      eventDispatcher.dispatch('toast', {
        type: 'error',
        message: _('Failed to remove the offline copies'),
      });
    }
    await load(book);
    setRemoving(false);
  };

  const connect = () => {
    close();
    onConnect();
  };

  const continueOption = (() => {
    const last = model?.lastEdition;
    if (!model || !last) return null;
    if (last.kind === 'epub') {
      const option = model.epubs.find((o) => o.key === last.key);
      return option ? { kind: 'epub' as const, option } : null;
    }
    const option = model.audio.find((o) => o.key === last.key);
    return option ? { kind: 'audio' as const, option } : null;
  })();

  // No edition opens while a download or a removal runs.
  const busy = !!download || removing;

  const epubRow = (option: DriveEpubOption) => {
    const active = download?.key === option.key;
    const percent =
      active && download.total > 0 ? Math.round((download.loaded / download.total) * 100) : 0;
    return (
      <EditionRow
        key={option.key}
        title={option.label || _('EPUB')}
        detail={
          active
            ? _('Downloading… {{percent}}%', { percent })
            : rowError === option.key
              ? _('Download failed. Tap to try again.')
              : formatBytes(option.size)
        }
        badge={option.offline ? _('Offline') : undefined}
        disabled={busy && !active}
        onClick={() => void openEpub(option)}
      >
        {active && (
          <progress
            className='progress eink-bordered mt-1 h-1.5 w-full'
            value={percent}
            max={100}
            aria-label={_('Download progress')}
          />
        )}
      </EditionRow>
    );
  };

  const title = model?.title ?? book?.title ?? '';
  const author = model?.author ?? book?.author;

  // The confirm is the Dialog's sibling: inside it, the portal's touches would
  // still bubble to the sheet's swipe handlers.
  return (
    <>
      <Dialog
        isOpen={!!book}
        onClose={close}
        title={_('Choose an Edition')}
        boxClassName='sm:w-[480px]! sm:max-w-[480px]! sm:h-auto! sm:max-h-[85vh]!'
      >
        <div className='flex flex-col gap-5 pb-6 pt-2'>
          <div className='flex min-w-0 flex-col items-center gap-0.5 text-center'>
            <h2 className='line-clamp-2 text-lg font-semibold'>{title}</h2>
            {author && (
              <span className='text-base-content/70 truncate text-[0.85em]'>{author}</span>
            )}
          </div>
          {!model && !loadError && (
            <div className='flex justify-center py-6'>
              <span className='loading loading-spinner loading-md' aria-label={_('Loading')} />
            </div>
          )}
          {loadError && (
            <BoxedList>
              <EditionRow
                title={_('Could not load this book')}
                detail={_('Tap to try again')}
                onClick={() => book && void load(book)}
              />
            </BoxedList>
          )}
          {model && (connectRow !== 'none' || !model.available) && (
            <BoxedList>
              {connectRow !== 'none' && (
                <button
                  type='button'
                  onClick={connect}
                  className='flex min-h-14 w-full items-center gap-3 pe-4 text-start focus-visible:ring-base-content/15 focus-visible:outline-hidden focus-visible:ring-2 focus-visible:ring-inset'
                >
                  <PiGoogleDriveLogo className='h-5 w-5 shrink-0' aria-hidden='true' />
                  <span className='flex-1'>
                    {connectRow === 'reconnect'
                      ? _('Reconnect Google Drive')
                      : _('Connect Google Drive')}
                  </span>
                </button>
              )}
              {!model.available && (
                <button
                  type='button'
                  onClick={() => void rescan()}
                  disabled={rescanning}
                  className='flex min-h-14 w-full items-center gap-3 pe-4 text-start focus-visible:ring-base-content/15 focus-visible:outline-hidden focus-visible:ring-2 focus-visible:ring-inset'
                >
                  {rescanning ? (
                    <span className='loading loading-spinner loading-xs' aria-hidden='true' />
                  ) : (
                    <MdRefresh className='h-5 w-5 shrink-0' aria-hidden='true' />
                  )}
                  <span className='flex min-w-0 flex-1 flex-col'>
                    <span>{_('Rescan')}</span>
                    <span className='text-base-content/70 text-[0.85em]'>
                      {_('This book is not in the last Google Drive scan')}
                    </span>
                  </span>
                </button>
              )}
            </BoxedList>
          )}
          {continueOption && (
            <BoxedList>
              <EditionRow
                title={_('Continue')}
                detail={
                  continueOption.kind === 'epub'
                    ? _('Read: {{edition}}', { edition: continueOption.option.label || _('EPUB') })
                    : _('Listen: {{edition}}', {
                        edition: continueOption.option.label || _('Audiobook'),
                      })
                }
                disabled={busy}
                onClick={() =>
                  continueOption.kind === 'epub'
                    ? void openEpub(continueOption.option)
                    : void openAudio(continueOption.option)
                }
              />
            </BoxedList>
          )}
          {model && (model.epubs.length > 0 || hasCopies) && (
            <BoxedList title={_('Read')}>
              {model.epubs.map(epubRow)}
              {hasCopies && (
                <EditionRow
                  title={_('Remove offline copies')}
                  disabled={busy}
                  onClick={() => setConfirmRemove(true)}
                />
              )}
            </BoxedList>
          )}
          {model && model.audio.length > 0 && (
            <BoxedList title={_('Listen')}>
              {model.audio.map((option) => (
                <EditionRow
                  key={option.key}
                  title={option.label || _('Audiobook')}
                  detail={audioDetail(_, option)}
                  disabled={busy}
                  onClick={() => void openAudio(option)}
                />
              ))}
            </BoxedList>
          )}
          {model && model.available && model.epubs.length === 0 && model.audio.length === 0 && (
            <p className='text-base-content/70 text-center text-sm'>
              {_('No EPUB or audio files were found for this book')}
            </p>
          )}
        </div>
      </Dialog>
      {confirmRemove && (
        <ModalPortal>
          <Alert
            title={_('Remove offline copies?')}
            message={_(
              'Deletes the downloaded copies of this book, with their highlights and notes, from this device. The book stays in your library and in Google Drive.',
            )}
            confirmLabel={_('Remove')}
            confirmButtonClassName={destructiveConfirmClass}
            onCancel={() => setConfirmRemove(false)}
            onConfirm={() => void removeCopies()}
          />
        </ModalPortal>
      )}
    </>
  );
};

export default DriveEditionPicker;
