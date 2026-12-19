import React from 'react';
import { MdClose } from 'react-icons/md';

import { useTranslation, type TranslationFunc } from '@/hooks/useTranslation';
import { driveScanErrorMessage } from '@/services/driveLibrary/errors';
import { cancelDriveScan, type DriveSyncOutcome } from '@/services/driveLibrary/library';
import { outcomeKey, useDriveLibraryStore } from '@/store/driveLibraryStore';
import { useThemeStore } from '@/store/themeStore';

export type DriveScanBannerModel =
  | { kind: 'scanning'; text: string }
  | { kind: 'failed'; text: string; action: 'reconnect' | 'retry' }
  | null;

/** What the library banner says about the Drive scan; null when it has nothing to say. */
export const driveScanBanner = (
  s: { scanning: boolean; foldersVisited: number; lastOutcome: DriveSyncOutcome | null },
  _: TranslationFunc,
): DriveScanBannerModel => {
  if (s.scanning) {
    const text = _('Scanning Google Drive… {{count}} folders', { count: s.foldersVisited });
    return { kind: 'scanning', text };
  }
  switch (s.lastOutcome?.status) {
    case 'needs-reconnect':
      return {
        kind: 'failed',
        text: driveScanErrorMessage(_, 'needs-reconnect'),
        action: 'reconnect',
      };
    case 'error':
      return {
        kind: 'failed',
        text: driveScanErrorMessage(_, s.lastOutcome.kind),
        action: 'retry',
      };
    default:
      return null;
  }
};

interface DriveScanBannerProps {
  onReconnect: () => void;
  onRetry: () => void;
}

const DriveScanBanner: React.FC<DriveScanBannerProps> = ({ onReconnect, onRetry }) => {
  const _ = useTranslation();
  const scanning = useDriveLibraryStore((s) => s.scanning);
  const foldersVisited = useDriveLibraryStore((s) => s.foldersVisited);
  const lastOutcome = useDriveLibraryStore((s) => s.lastOutcome);
  const insets = useThemeStore((s) => s.safeAreaInsets);
  const dismissedKey = useDriveLibraryStore((s) => s.dismissedOutcomeKey);
  const setDismissedKey = useDriveLibraryStore((s) => s.setDismissedOutcomeKey);
  const key = outcomeKey(lastOutcome);

  const model = driveScanBanner({ scanning, foldersVisited, lastOutcome }, _);
  const banner = model?.kind === 'failed' && dismissedKey === key ? null : model;

  return (
    <>
      {/* Stays mounted: screen readers often miss a live region added with its text. It
          leaves out the scan, whose folder count changes too often to announce. */}
      <span role='status' className='sr-only'>
        {banner?.kind === 'failed' ? banner.text : ''}
      </span>
      {banner && (
        <div
          className='eink-bordered bg-base-300 flex w-full shrink-0 items-center gap-2 py-2 text-sm'
          style={{
            paddingLeft: `${(insets?.left ?? 0) + 16}px`,
            paddingRight: `${(insets?.right ?? 0) + 16}px`,
          }}
        >
          <span className='min-w-0 grow'>{banner.text}</span>
          {banner.kind === 'scanning' ? (
            <button
              type='button'
              className='btn btn-ghost btn-sm eink-bordered shrink-0'
              onClick={cancelDriveScan}
            >
              {_('Cancel')}
            </button>
          ) : (
            <>
              <button
                type='button'
                className='btn btn-contrast btn-sm shrink-0'
                onClick={banner.action === 'reconnect' ? onReconnect : onRetry}
              >
                {banner.action === 'reconnect' ? _('Reconnect') : _('Try again')}
              </button>
              <button
                type='button'
                className='btn btn-ghost btn-circle btn-sm shrink-0'
                aria-label={_('Dismiss')}
                onClick={() => setDismissedKey(key)}
              >
                <MdClose size={18} />
              </button>
            </>
          )}
        </div>
      )}
    </>
  );
};

export default DriveScanBanner;
