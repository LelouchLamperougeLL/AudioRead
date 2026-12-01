// @vitest-environment happy-dom
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

/**
 * AudioRead has no accounts or payments, so the cloud-sync premium gate held
 * the Google Drive page (library, Rescan, account) and Drive sync away from
 * everyone. Google Drive is exempt; the other providers keep the gate.
 */

const store = vi.hoisted(() => ({
  settings: {} as Record<string, unknown>,
  requestedSubPage: null as string | null,
  setRequestedSubPage: vi.fn(),
}));
const quota = vi.hoisted(() => ({ plan: 'free' as string | undefined }));
const persistCloudProviderEnabled = vi.hoisted(() => vi.fn(async () => ({})));

vi.mock('next/navigation', () => ({ useRouter: () => ({ push: vi.fn() }) }));
vi.mock('@/context/EnvContext', () => ({
  useEnv: () => ({ envConfig: {}, appService: { isDesktopApp: true } }),
}));
vi.mock('@/context/AuthContext', () => ({ useAuth: () => ({ user: null }) }));
vi.mock('@/hooks/useTranslation', () => ({
  useTranslation: () => (s: string, o?: Record<string, unknown>) =>
    s.replace(/\{\{(\w+)\}\}/g, (_m, k) => String(o?.[k] ?? '')),
}));
vi.mock('@/hooks/useQuotaStats', () => ({
  useQuotaStats: () => ({ userProfilePlan: quota.plan, customizationPurchased: false }),
}));
vi.mock('@/store/settingsStore', () => ({ useSettingsStore: () => store }));
vi.mock('@/services/sync/dataFlow/connectors', () => ({ getFlowConnectors: () => [] }));
vi.mock('@/services/environment', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/environment')>()),
  isTauriAppPlatform: () => true,
  isWebAppPlatform: () => false,
}));
vi.mock('@/app/opds/components/CatalogManager', () => ({ CatalogManager: () => null }));
vi.mock('@/components/settings/integrations/cloudSync', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/components/settings/integrations/cloudSync')>()),
  persistCloudProviderEnabled,
}));
vi.mock('@/components/settings/integrations/GoogleDriveForm', () => ({
  default: () => <div>Drive page body</div>,
}));
vi.mock('@/components/settings/integrations/GoogleClientIdPage', () => ({
  default: () => <div>Client ID page body</div>,
}));

import IntegrationsPanel from '@/components/settings/IntegrationsPanel';

const configured = {
  googleDrive: { enabled: false, accountLabel: 'reader@gmail.com' },
  webdav: { enabled: false, serverUrl: 'https://dav.example.com', username: 'alice' },
};
const rowOf = (toggleLabel: string) => screen.getByLabelText(toggleLabel).parentElement!;

beforeEach(() => {
  vi.stubEnv('NEXT_PUBLIC_GOOGLE_CLIENT_ID', 'builtin.apps.googleusercontent.com');
  store.settings = {};
  store.requestedSubPage = null;
  quota.plan = 'free';
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  vi.unstubAllEnvs();
});

describe('IntegrationsPanel: Google Drive is not premium-gated', () => {
  it('opens the Drive page from its row for a signed-out free user', () => {
    render(<IntegrationsPanel />);
    fireEvent.click(screen.getByRole('button', { name: 'Google Drive' }));
    expect(screen.getByText('Drive page body')).toBeTruthy();
  });

  it.each([
    ['gdrive', 'free', 'Drive page body'],
    ['gdrive', undefined, 'Drive page body'],
    ['gdrive-client', 'free', 'Client ID page body'],
  ])('honours a %s page request on plan %s', (page, plan, body) => {
    store.requestedSubPage = page;
    quota.plan = plan;
    render(<IntegrationsPanel />);
    expect(screen.getByText(body)).toBeTruthy();
    expect(store.setRequestedSubPage).toHaveBeenCalledWith(null);
  });

  it('lets a free user switch Drive sync on while WebDAV stays gated', () => {
    store.settings = configured;
    render(<IntegrationsPanel />);

    const drive = screen.getByLabelText<HTMLInputElement>('Sync with Google Drive');
    expect(drive.disabled).toBe(false);
    fireEvent.click(drive);
    expect(persistCloudProviderEnabled).toHaveBeenCalledWith({}, 'gdrive', true);

    expect(screen.getByLabelText<HTMLInputElement>('Sync with WebDAV').disabled).toBe(true);
  });

  it('shows no Premium chip on the Drive row; WebDAV keeps it', () => {
    render(<IntegrationsPanel />);
    expect(within(rowOf('Sync with Google Drive')).queryByText('Premium')).toBeNull();
    expect(within(rowOf('Sync with WebDAV')).getByText('Premium')).toBeTruthy();
  });

  it('never reports Drive sync as paused for the plan', () => {
    store.settings = {
      googleDrive: { enabled: true, accountLabel: 'reader@gmail.com' },
      webdav: { ...configured.webdav, enabled: true },
    };
    render(<IntegrationsPanel />);
    expect(
      within(rowOf('Sync with Google Drive')).queryByText('Paused — plan required'),
    ).toBeNull();
    expect(within(rowOf('Sync with WebDAV')).getByText('Paused — plan required')).toBeTruthy();
  });
});
