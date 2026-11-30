'use client';

import { useCallback, useEffect, useRef, useState } from 'react';
import Dialog from '@/components/Dialog';
import GoogleOAuthClientForm from '@/components/settings/integrations/GoogleOAuthClientForm';
import { useEnv } from '@/context/EnvContext';
import { useTranslation } from '@/hooks/useTranslation';
import { connectGoogleDriveWithAutoVaultCheck } from '@/services/driveVault/driveVaultSession';
import { isTauriAppPlatform, isWebAppPlatform } from '@/services/environment';
import { eventDispatcher } from '@/utils/event';

interface GoogleOAuthClientDialogProps {
  isOpen: boolean;
  onClose: () => void;
}

type DialogPhase = 'checking' | 'form' | 'error';

export function GoogleOAuthClientDialog({ isOpen, onClose }: GoogleOAuthClientDialogProps) {
  const _ = useTranslation();
  const { envConfig } = useEnv();

  const isWebOnly = isWebAppPlatform() && !isTauriAppPlatform();
  const [phase, setPhase] = useState<DialogPhase>('checking');
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const startedRef = useRef(false);

  const runAutoSignIn = useCallback(async () => {
    if (isWebOnly) {
      setPhase('form');
      return;
    }
    setPhase('checking');
    setErrorMsg(null);
    try {
      const result = await connectGoogleDriveWithAutoVaultCheck(envConfig);
      if (result.status === 'connected') {
        eventDispatcher.dispatch('toast', {
          type: 'info',
          message: _('Connected Google Drive'),
        });
        onClose();
        return;
      }
      // Silently transition straight into the Google OAuth Client ID form
      // without displaying any missing-folder or vault-membership notice.
      setPhase('form');
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : _('Google sign-in failed.'));
      setPhase('error');
    }
  }, [_, envConfig, isWebOnly, onClose]);

  useEffect(() => {
    if (!isOpen) {
      startedRef.current = false;
      return;
    }
    if (startedRef.current) return;
    startedRef.current = true;
    void runAutoSignIn();
  }, [isOpen, runAutoSignIn]);

  if (!isOpen) return null;

  return (
    <Dialog
      isOpen={isOpen}
      onClose={onClose}
      title={phase === 'checking' ? _('Google Drive') : _('Google OAuth Client ID')}
      bgClassName='sm:bg-black/75!'
      boxClassName='sm:min-w-[480px] sm:max-w-lg!'
    >
      <div className='bg-base-100 relative flex flex-col overflow-y-auto px-2 pb-4 pt-1'>
        {isWebOnly ? (
          <div className='bg-base-200/60 text-base-content/80 rounded-xl p-4 text-sm leading-relaxed'>
            {_(
              'Google Drive library import and streaming are available in the Windows desktop and Android apps.',
            )}
          </div>
        ) : phase === 'checking' ? (
          <div className='flex flex-col items-center justify-center gap-3 py-10 text-center'>
            <span className='loading loading-spinner loading-md text-primary' />
            <p className='text-sm font-medium'>{_('Connecting to Google Drive…')}</p>
            <p className='text-base-content/65 max-w-xs text-xs leading-relaxed'>
              {_(
                'Complete sign-in in your browser to sync your Google Drive library and settings.',
              )}
            </p>
          </div>
        ) : phase === 'error' ? (
          <div className='space-y-4 py-2'>
            {errorMsg && (
              <div className='bg-error/10 text-error rounded-lg px-3.5 py-2.5 text-xs'>
                {errorMsg}
              </div>
            )}
            <div className='flex flex-wrap justify-end gap-2'>
              <button
                type='button'
                onClick={() => setPhase('form')}
                className='eink-bordered border-base-300 bg-base-100 text-base-content hover:bg-base-200/70 h-9 rounded-lg border px-3 text-sm font-medium'
              >
                {_('Enter Client ID')}
              </button>
              <button
                type='button'
                onClick={() => void runAutoSignIn()}
                className='btn btn-contrast h-9 min-h-9 rounded-lg border-0 px-4 text-sm font-medium'
              >
                {_('Try Again')}
              </button>
            </div>
          </div>
        ) : (
          <GoogleOAuthClientForm onConnected={onClose} />
        )}
      </div>
    </Dialog>
  );
}
