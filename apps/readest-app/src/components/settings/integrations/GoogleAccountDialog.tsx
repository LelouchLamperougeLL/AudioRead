'use client';

import { useEffect, useRef, useState } from 'react';
import Dialog from '@/components/Dialog';
import ModalPortal from '@/components/ModalPortal';
import { useEnv } from '@/context/EnvContext';
import { useTranslation } from '@/hooks/useTranslation';
import { loggableError } from '@/services/driveLibrary/driveApi';
import { persistCloudProviderEnabled } from '@/services/sync/cloudSyncActivation';
import {
  DRIVE_READONLY,
  runGoogleConnect,
  type GoogleConnectResult,
} from '@/services/sync/providers/gdrive/googleConnection';
import { useSettingsStore } from '@/store/settingsStore';
import { openGoogleClientIdPage, runDriveLibrarySync } from './driveLibraryActions';

type ConnectedResult = Extract<GoogleConnectResult, { status: 'connected' }>;

interface GoogleAccountDialogProps {
  isOpen: boolean;
  /** `library`: Import → Google Drive and the edition picker; `sync`: Settings → Google Drive. */
  intent: 'library' | 'sync';
  onClose: () => void;
  /** Called after the dialog closed on a successful connection. */
  onConnected?: (result: ConnectedResult) => void;
  /** Seeds the address field when it contains `@`; an account label can be a display name. */
  initialEmail?: string;
}

type Notice =
  | { kind: 'needs-drive-access'; syncKept: boolean }
  | { kind: 'custom-client-unsupported' }
  | { kind: 'failed' };

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

/**
 * The Google account prompt that guards sign-in. The built-in client's gate
 * reads the Gmail address first (the service decides between the Vault scopes,
 * sync only, or the own-client page); a custom client signs in directly.
 * A failed gate is never an error here: it opens the Client ID page.
 */
const GoogleAccountDialog: React.FC<GoogleAccountDialogProps> = ({
  isOpen,
  intent,
  onClose,
  onConnected,
  initialEmail,
}) => {
  const _ = useTranslation();
  const { envConfig, appService } = useEnv();
  const customClientId = useSettingsStore((s) => s.settings.googleDrive?.customClientId);
  const accountLabel = useSettingsStore((s) => s.settings.googleDrive?.accountLabel);
  const isCustomClient = !!customClientId;
  const seedEmail = () => {
    const seed = initialEmail ?? accountLabel;
    return seed?.includes('@') ? seed : '';
  };
  const [email, setEmail] = useState(seedEmail);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<Notice | null>(null);
  // Bumped by Cancel: the sign-in it abandoned may still finish, and is then ignored.
  const attemptRef = useRef(0);

  useEffect(() => {
    if (!isOpen) return;
    setEmail(seedEmail());
    setBusy(false);
    setNotice(null);
    // Reset only when the dialog (re)opens.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isOpen]);

  const trimmedEmail = email.trim();
  const canContinue = !busy && (isCustomClient || EMAIL_PATTERN.test(trimmedEmail));

  // Escape, the backdrop and swipe-to-dismiss must not drop a running sign-in.
  const close = () => {
    if (!busy) onClose();
  };

  const handleConnected = async (result: ConnectedResult) => {
    onClose();
    onConnected?.(result);
    if (intent === 'sync') await persistCloudProviderEnabled(envConfig, 'gdrive', true);
    // Settings → Connect must not leave the shelf stale when the Vault is readable.
    if (intent === 'library' || (result.libraryRoot && result.scopes.includes(DRIVE_READONLY))) {
      await runDriveLibrarySync(appService, _);
    }
  };

  // Cancel stays live during sign-in: it closes the dialog and drops the late result.
  const cancel = () => {
    attemptRef.current++;
    onClose();
  };

  const connect = async () => {
    if (!canContinue) return;
    const attempt = ++attemptRef.current;
    setBusy(true);
    setNotice(null);
    let result: GoogleConnectResult;
    try {
      result = await runGoogleConnect({
        intent,
        email: isCustomClient ? undefined : trimmedEmail,
      });
    } catch (e) {
      // A cancelled browser sign-in or an OAuth error: quiet, and retryable.
      console.warn('[gdrive] sign-in did not finish', loggableError(e));
      if (attemptRef.current !== attempt) return;
      setNotice({ kind: 'failed' });
      setBusy(false);
      return;
    }
    if (attemptRef.current !== attempt) return;
    setBusy(false);
    switch (result.status) {
      case 'connected':
        await handleConnected(result).catch((e) =>
          console.warn('[gdrive] after connect', loggableError(e)),
        );
        return;
      case 'own-client':
        onClose();
        openGoogleClientIdPage();
        return;
      case 'needs-drive-access':
        setNotice({ kind: 'needs-drive-access', syncKept: result.syncKept });
        return;
      case 'custom-client-unsupported':
        setNotice({ kind: 'custom-client-unsupported' });
        return;
    }
  };

  if (!isOpen) return null;

  return (
    // Above the Settings dialog when Connect is used from the Google Drive page.
    <ModalPortal showOverlay={false}>
      <Dialog
        isOpen={isOpen}
        onClose={close}
        title={_('Connect Google Drive')}
        aboveKeyboard
        boxClassName='sm:w-[460px]! sm:max-w-[460px]! sm:h-auto! sm:max-h-[80vh]!'
      >
        <form
          className='flex flex-col gap-4 pb-6 pt-2'
          onSubmit={(e) => {
            e.preventDefault();
            void connect();
          }}
        >
          <p className='text-base-content/70 text-sm leading-relaxed'>
            {isCustomClient
              ? _('Sign in with your own Google OAuth client. Sign-in opens in your browser.')
              : _(
                  'Enter the Gmail address you use with Google Drive. Sign-in opens in your browser.',
                )}
          </p>
          {!isCustomClient && (
            <div className='flex flex-col gap-1.5'>
              <label className='text-base-content/70 text-xs' htmlFor='google-account-email'>
                {_('Gmail address')}
              </label>
              <input
                id='google-account-email'
                type='email'
                inputMode='email'
                autoComplete='email'
                autoCapitalize='none'
                spellCheck={false}
                autoFocus
                dir='ltr'
                className='input eink-bordered placeholder:text-base-content/35 w-full text-start'
                placeholder='name@gmail.com'
                value={email}
                disabled={busy}
                onChange={(e) => setEmail(e.target.value)}
              />
            </div>
          )}
          {notice && (
            <div
              role='status'
              className='bg-base-200/40 eink-bordered text-base-content/80 rounded-lg p-3 text-sm leading-relaxed'
            >
              {notice.kind === 'needs-drive-access' && (
                <>
                  <p>
                    {_(
                      'Google Drive access was not granted. Continue again and, on the Google screen, tick “{{scope}}”.',
                      { scope: _('See and download all your Google Drive files') },
                    )}
                  </p>
                  {notice.syncKept && (
                    <p className='mt-1'>{_('Sync with Google Drive was kept.')}</p>
                  )}
                </>
              )}
              {notice.kind === 'custom-client-unsupported' && (
                <p>
                  {_(
                    'Your own Google OAuth client cannot sign in on this device. Use the built-in client in Settings → Google Drive → Google OAuth Client ID.',
                  )}
                </p>
              )}
              {notice.kind === 'failed' && <p>{_('Sign-in did not finish. Try again.')}</p>}
            </div>
          )}
          <div className='flex justify-end gap-2 pt-1'>
            <button type='button' className='btn btn-ghost btn-sm eink-bordered' onClick={cancel}>
              {_('Cancel')}
            </button>
            <button type='submit' className='btn btn-contrast btn-sm' disabled={!canContinue}>
              {busy && <span className='loading loading-spinner loading-xs' aria-hidden='true' />}
              {busy ? _('Waiting for sign-in…') : _('Continue')}
            </button>
          </div>
        </form>
      </Dialog>
    </ModalPortal>
  );
};

export default GoogleAccountDialog;
