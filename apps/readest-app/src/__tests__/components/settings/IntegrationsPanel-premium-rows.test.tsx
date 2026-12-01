// @vitest-environment happy-dom
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

/**
 * #7755 sent a signed-out reader on a Premium cloud-sync row to sign-in and a
 * free one to the plans page. AudioRead has neither page: a row never
 * navigates there. Google Drive and OneDrive need AudioRead's own OAuth
 * client id (no Readest fallback), so their rows are hidden without one.
 */

const push = vi.fn();
const auth = vi.hoisted(() => ({ user: null as { id: string } | null }));

vi.mock('next/navigation', () => ({ useRouter: () => ({ push }) }));
vi.mock('@/context/EnvContext', () => ({
  useEnv: () => ({ envConfig: {}, appService: { isDesktopApp: true, isMacOSApp: true } }),
}));
vi.mock('@/context/AuthContext', () => ({ useAuth: () => ({ user: auth.user }) }));
vi.mock('@/hooks/useTranslation', () => ({
  useTranslation: () => (s: string, o?: Record<string, unknown>) =>
    s.replace(/\{\{(\w+)\}\}/g, (_m, k) => String(o?.[k] ?? '')),
}));
vi.mock('@/hooks/useQuotaStats', () => ({
  useQuotaStats: () => ({ userProfilePlan: 'free', customizationPurchased: false }),
}));
vi.mock('@/store/settingsStore', () => ({
  useSettingsStore: () => ({
    settings: {},
    requestedSubPage: null,
    setRequestedSubPage: vi.fn(),
  }),
}));
vi.mock('@/services/sync/dataFlow/connectors', () => ({ getFlowConnectors: () => [] }));
vi.mock('@/services/environment', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/environment')>()),
  isTauriAppPlatform: () => true,
  isWebAppPlatform: () => false,
}));
vi.mock('@/app/opds/components/CatalogManager', () => ({ CatalogManager: () => null }));

import IntegrationsPanel from '@/components/settings/IntegrationsPanel';

const shownRows = ['WebDAV', 'S3 Storage'];

beforeEach(() => {
  vi.stubEnv('NEXT_PUBLIC_GOOGLE_CLIENT_ID', '');
  vi.stubEnv('NEXT_PUBLIC_GOOGLE_WEB_CLIENT_ID', '');
  vi.stubEnv('NEXT_PUBLIC_MICROSOFT_CLIENT_ID', '');
});

afterEach(() => {
  cleanup();
  push.mockClear();
  auth.user = null;
  vi.unstubAllEnvs();
});

describe('IntegrationsPanel premium cloud-sync rows (AudioRead)', () => {
  it.each(shownRows)('never sends a signed-out reader from %s to sign-in', (title) => {
    render(<IntegrationsPanel />);
    fireEvent.click(screen.getByRole('button', { name: title }));
    expect(push).not.toHaveBeenCalled();
  });

  it.each(shownRows)('never sends a free plan from %s to a plans page', (title) => {
    auth.user = { id: 'u1' };
    render(<IntegrationsPanel />);
    fireEvent.click(screen.getByRole('button', { name: title }));
    expect(push).not.toHaveBeenCalled();
  });

  it('hides Google Drive and OneDrive without an AudioRead client id, and iCloud', () => {
    render(<IntegrationsPanel />);
    expect(screen.getByRole('button', { name: 'WebDAV' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Google Drive' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'OneDrive' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'iCloud' })).toBeNull();
  });
});
