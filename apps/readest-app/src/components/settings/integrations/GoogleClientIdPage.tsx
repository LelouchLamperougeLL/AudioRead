import clsx from 'clsx';
import React, { useEffect, useState } from 'react';
import { useEnv } from '@/context/EnvContext';
import { useTranslation } from '@/hooks/useTranslation';
import { loggableError } from '@/services/driveLibrary/driveApi';
import {
  GOOGLE_CUSTOM_CLIENT_SECRET_KEY,
  getGoogleConnectionState,
  isBuiltInGoogleClientId,
  type GoogleConnectionState,
} from '@/services/sync/providers/gdrive/googleConnection';
import { useSettingsStore } from '@/store/settingsStore';
import { clearSecureItem, setSecureItem } from '@/utils/bridge';
import { eventDispatcher } from '@/utils/event';
import SubPageHeader from '../SubPageHeader';
import { BoxedList, SettingsRow, Tips } from '../primitives';
import SettingsInput from '../primitives/SettingsInput';

interface GoogleClientIdPageProps {
  onBack: () => void;
}

const primaryButtonClass = clsx(
  'btn btn-contrast',
  'h-10 min-h-10 rounded-lg border-0 px-5 text-sm font-medium',
  'focus-visible:ring-base-content/40 focus-visible:outline-hidden focus-visible:ring-2',
);

const secondaryButtonClass = clsx(
  'btn btn-ghost eink-bordered',
  'h-10 min-h-10 rounded-lg px-4 text-sm font-medium',
  'focus-visible:ring-base-content/40 focus-visible:outline-hidden focus-visible:ring-2',
);

/**
 * Settings → Integrations → Google Drive → Google OAuth Client ID: use your own
 * Google OAuth client instead of the built-in one. The id is device-local
 * settings; the optional secret (Desktop-type clients) lives in the keychain.
 */
const GoogleClientIdPage: React.FC<GoogleClientIdPageProps> = ({ onBack }) => {
  const _ = useTranslation();
  const { envConfig, appService } = useEnv();
  const { settings, setSettings, saveSettings } = useSettingsStore();
  const savedClientId = settings.googleDrive?.customClientId ?? '';
  const [clientId, setClientId] = useState(savedClientId);
  const [clientSecret, setClientSecret] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [connection, setConnection] = useState<GoogleConnectionState | null>(null);
  // The redirect scheme is compiled into the Android manifest, so a custom
  // client cannot receive the sign-in there.
  const unsupported = !!appService?.isAndroidApp;

  const refreshConnection = async () =>
    setConnection(await getGoogleConnectionState().catch(() => null));

  useEffect(() => {
    void refreshConnection();
  }, []);

  const persistClientId = async (customClientId: string | undefined) => {
    const latest = useSettingsStore.getState().settings;
    const next = { ...latest, googleDrive: { ...latest.googleDrive, customClientId } };
    setSettings(next);
    await saveSettings(envConfig, next);
  };

  const handleSave = async () => {
    const id = clientId.trim();
    if (!id || busy) return;
    if (isBuiltInGoogleClientId(id)) {
      setError(_("This is AudioRead's built-in client. Enter your own Google Cloud client ID."));
      return;
    }
    setBusy(true);
    try {
      const secret = clientSecret.trim();
      if (secret) {
        await setSecureItem({ key: GOOGLE_CUSTOM_CLIENT_SECRET_KEY, value: secret });
      } else if (id !== savedClientId) {
        // A different client: its predecessor's secret must not ride along.
        await clearSecureItem({ key: GOOGLE_CUSTOM_CLIENT_SECRET_KEY });
      }
      await persistClientId(id);
      setClientId(id);
      setClientSecret('');
      const connected = (await getGoogleConnectionState().catch(() => null))?.connected;
      eventDispatcher.dispatch('toast', {
        type: 'info',
        message: connected
          ? _('Saved. Disconnect and connect Google Drive again for this client to take effect.')
          : _('Saved. Connect Google Drive again to use this client.'),
      });
      await refreshConnection();
    } catch (e) {
      console.warn('[gdrive] could not save the custom client', loggableError(e));
      eventDispatcher.dispatch('toast', { type: 'error', message: _('Failed to save') });
    } finally {
      setBusy(false);
    }
  };

  const handleUseBuiltIn = async () => {
    if (busy) return;
    setBusy(true);
    try {
      await clearSecureItem({ key: GOOGLE_CUSTOM_CLIENT_SECRET_KEY }).catch((e) =>
        console.warn('[gdrive] could not clear the custom client secret', loggableError(e)),
      );
      await persistClientId(undefined);
      setClientId('');
      setClientSecret('');
      const connected = (await getGoogleConnectionState().catch(() => null))?.connected;
      eventDispatcher.dispatch('toast', {
        type: 'info',
        message: connected
          ? _(
              'Using the built-in client. Disconnect and connect Google Drive again for it to take effect.',
            )
          : _('Using the built-in client'),
      });
      await refreshConnection();
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className='my-4 w-full'>
      <SubPageHeader
        parentLabel={_('Google Drive')}
        currentLabel={_('Google OAuth Client ID')}
        description={_('Sign in to Google Drive with your own Google Cloud OAuth client')}
        onBack={onBack}
      />
      <div className='space-y-5'>
        <BoxedList title={_('Your Client')}>
          <SettingsRow label={_('Current client')} asLabel={false}>
            <span className='text-base-content/70 text-sm'>
              {connection?.clientSource === 'custom' ? _('Your own client') : _('Built-in client')}
            </span>
          </SettingsRow>
          <SettingsRow label={<label htmlFor='google-client-id'>{_('Client ID')}</label>}>
            <SettingsInput
              id='google-client-id'
              type='text'
              dir='ltr'
              autoComplete='off'
              autoCapitalize='none'
              spellCheck={false}
              placeholder='…apps.googleusercontent.com'
              value={clientId}
              disabled={unsupported || busy}
              onChange={(e) => {
                setClientId(e.target.value);
                setError(null);
              }}
            />
          </SettingsRow>
          <SettingsRow
            label={<label htmlFor='google-client-secret'>{_('Client Secret')}</label>}
            description={_('Optional, for a Desktop client')}
          >
            <SettingsInput
              id='google-client-secret'
              type='password'
              dir='ltr'
              autoComplete='off'
              placeholder={savedClientId ? _('Unchanged if empty') : _('Optional')}
              value={clientSecret}
              disabled={unsupported || busy}
              onChange={(e) => setClientSecret(e.target.value)}
            />
          </SettingsRow>
        </BoxedList>
        {error && (
          <p role='alert' className='text-error text-sm'>
            {error}
          </p>
        )}
        <div className='flex flex-wrap justify-end gap-2'>
          {savedClientId && (
            <button
              type='button'
              className={secondaryButtonClass}
              onClick={() => void handleUseBuiltIn()}
              disabled={busy}
            >
              {_('Use the built-in client')}
            </button>
          )}
          <button
            type='button'
            className={primaryButtonClass}
            onClick={() => void handleSave()}
            disabled={unsupported || busy || !clientId.trim()}
          >
            {_('Save')}
          </button>
        </div>
        <Tips>
          {unsupported && (
            <li>
              {_(
                'On Android the sign-in scheme is compiled into the app, so a custom client needs an Android build made with its scheme. These fields are disabled here.',
              )}
            </li>
          )}
          <li>
            {_(
              'Create an iOS client with the bundle ID {{bundleId}}, or a Desktop client and enter its secret for sign-in through this computer.',
              { bundleId: 'com.audioread.app' },
            )}
          </li>
          <li>
            {_(
              'Set the OAuth consent screen to In production. In Testing, Google ends the sign-in after 7 days.',
            )}
          </li>
          <li>{_('On Windows the sign-in link is registered when you connect.')}</li>
          {!unsupported && (
            <li>
              {_(
                'On Android a custom client needs an Android build made with its scheme, so these fields are disabled there.',
              )}
            </li>
          )}
        </Tips>
      </div>
    </div>
  );
};

export default GoogleClientIdPage;
