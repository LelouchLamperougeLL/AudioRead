import clsx from 'clsx';
import React, { useState } from 'react';
import { useEnv } from '@/context/EnvContext';
import { useTranslation } from '@/hooks/useTranslation';
import { connectGoogleDriveWithCustomClient } from '@/services/driveVault/driveVaultSession';
import { useSettingsStore } from '@/store/settingsStore';
import { eventDispatcher } from '@/utils/event';
import { getOSPlatform } from '@/utils/misc';
import { BoxedList, SettingsInput, SettingsRow, SettingsSwitchRow, Tips } from '../primitives';

interface GoogleOAuthClientFormProps {
  onConnected?: () => void;
}

const primaryButtonClass = clsx(
  'btn btn-contrast',
  'h-10 min-h-10 rounded-lg border-0 px-5 text-sm font-medium',
  'focus-visible:ring-base-content/40 focus-visible:outline-hidden focus-visible:ring-2',
);

/**
 * Native Readest-styled form for connecting Google Drive (Library + File Sync)
 * with a user-supplied Google Cloud OAuth Client ID.
 */
const GoogleOAuthClientForm: React.FC<GoogleOAuthClientFormProps> = ({ onConnected }) => {
  const _ = useTranslation();
  const { envConfig } = useEnv();
  const { settings } = useSettingsStore();

  const dv = settings.driveVault;
  const isAndroid = getOSPlatform() === 'android';

  const [clientId, setClientId] = useState(dv?.customClientId ?? '');
  const [clientSecret, setClientSecret] = useState(dv?.customClientSecret ?? '');
  const [useLoopback, setUseLoopback] = useState(!isAndroid && Boolean(dv?.customClientSecret));
  const [isConnecting, setIsConnecting] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const handleConnect = async () => {
    const cleanId = clientId.trim();
    const cleanSecret = clientSecret.trim() || undefined;
    if (!cleanId) {
      setErrorMsg(_('Enter your Google Cloud OAuth Client ID first.'));
      return;
    }

    setIsConnecting(true);
    setErrorMsg(null);
    try {
      await connectGoogleDriveWithCustomClient({
        envConfig,
        clientId: cleanId,
        clientSecret: cleanSecret,
        useLoopback: !isAndroid && (useLoopback || Boolean(cleanSecret)),
      });
      eventDispatcher.dispatch('toast', {
        type: 'info',
        message: _('Connected Google Drive'),
      });
      onConnected?.();
    } catch (err) {
      const msg = err instanceof Error ? err.message : _('Google sign-in failed.');
      setErrorMsg(msg);
    } finally {
      setIsConnecting(false);
    }
  };

  return (
    <div className='space-y-4'>
      {errorMsg && (
        <div className='bg-error/10 text-error rounded-lg px-3.5 py-2.5 text-xs'>{errorMsg}</div>
      )}

      <BoxedList
        title={_('Google OAuth Client ID')}
        description={_(
          'Enter your own free Google Cloud OAuth Client ID to import your Google Drive books and enable Drive file sync.',
        )}
      >
        <SettingsRow label={_('Client ID')}>
          <SettingsInput
            type='text'
            value={clientId}
            onChange={(e) => setClientId(e.target.value)}
            placeholder='1234567890-abcdef.apps.googleusercontent.com'
            aria-label={_('Google OAuth Client ID')}
            className='max-w-[65%] font-mono text-xs!'
          />
        </SettingsRow>

        {!isAndroid && (
          <>
            <SettingsRow
              label={_('Client Secret')}
              description={_('Optional · Desktop app OAuth only')}
            >
              <SettingsInput
                type='password'
                value={clientSecret}
                onChange={(e) => {
                  const val = e.target.value;
                  setClientSecret(val);
                  if (val.trim()) setUseLoopback(true);
                }}
                placeholder={_('Optional')}
                aria-label={_('Client Secret')}
                className='max-w-[65%] font-mono text-xs!'
              />
            </SettingsRow>

            <SettingsSwitchRow
              label={_('Desktop loopback redirect')}
              description={_('Use http://127.0.0.1 for Desktop app OAuth clients')}
              checked={useLoopback}
              onChange={() => setUseLoopback((prev) => !prev)}
            />
          </>
        )}
      </BoxedList>

      {isAndroid && (
        <Tips>
          <li>
            {_(
              'Android routes Google sign-in back through a build-time URL scheme. If your Client ID differs from the APK build Client ID, set AUDIOREAD_GDRIVE_CLIENT_ID when building the APK.',
            )}
          </li>
        </Tips>
      )}

      <details className='eink-bordered border-base-200 bg-base-100 rounded-xl border px-4 py-3 text-xs'>
        <summary className='cursor-pointer font-medium'>
          {_('Quick Setup: Create a free Google OAuth Client ID (3 steps)')}
        </summary>
        <ol className='text-base-content/75 mt-2 list-decimal space-y-1.5 pl-4 leading-relaxed'>
          <li>
            {_('In Google Cloud Console -> APIs & Services -> Library, enable Google Drive API.')}
          </li>
          <li>
            {_(
              'In Google Auth Platform -> Audience, add drive.readonly and drive.file scopes and publish status to "In Production" (staying under 100 personal users requires no verification and avoids 7-day token expiry).',
            )}
          </li>
          <li>
            {_(
              'Create OAuth Client ID: choose "Desktop app" for Windows (paste Client ID + Secret above), or "iOS" with bundle ID com.audioread.app for custom-scheme PKCE.',
            )}
          </li>
        </ol>
      </details>

      <div className='flex justify-end'>
        <button
          type='button'
          disabled={isConnecting || !clientId.trim()}
          onClick={() => void handleConnect()}
          className={clsx(primaryButtonClass, (isConnecting || !clientId.trim()) && 'opacity-50')}
        >
          {isConnecting ? (
            <>
              <span className='loading loading-spinner loading-sm' />
              {_('Waiting for sign-in…')}
            </>
          ) : (
            _('Connect Google Drive')
          )}
        </button>
      </div>
    </div>
  );
};

export default GoogleOAuthClientForm;
