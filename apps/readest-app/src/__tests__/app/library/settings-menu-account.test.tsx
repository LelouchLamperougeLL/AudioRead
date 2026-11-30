// @vitest-environment happy-dom
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import SettingsMenu from '@/app/library/components/SettingsMenu';

const mocks = vi.hoisted(() => ({
  setSettingsDialogOpen: vi.fn(),
  setRequestedPanel: vi.fn(),
  setIsDropdownOpen: vi.fn(),
}));

vi.mock('@/hooks/useTranslation', () => ({ useTranslation: () => (key: string) => key }));
vi.mock('@/hooks/useCloudSyncStatus', () => ({
  useCloudSyncStatus: () => ({
    label: 'Synced just now',
    providers: [
      { kind: 'gdrive', name: 'Google Drive', lastSyncedAt: 1, syncing: false, failed: false },
    ],
    syncing: false,
    failed: false,
    needsSignIn: false,
  }),
}));
vi.mock('@/hooks/useTransferQueue', () => ({
  useTransferQueue: () => ({
    stats: { active: 0, pending: 0, failed: 0 },
    hasActiveTransfers: false,
    setIsTransferQueueOpen: vi.fn(),
  }),
}));
vi.mock('@/context/EnvContext', () => ({
  useEnv: () => ({ envConfig: {}, appService: { hasWindow: false } }),
}));
vi.mock('@/store/themeStore', () => ({
  useThemeStore: () => ({ themeMode: 'light', setThemeMode: vi.fn() }),
}));
vi.mock('@/store/libraryStore', () => ({
  useLibraryStore: () => ({ isSyncing: false, setLibrary: vi.fn() }),
}));
vi.mock('@/store/settingsStore', () => ({
  useSettingsStore: () => ({
    settings: { pinCodeEnabled: false },
    setSettingsDialogOpen: mocks.setSettingsDialogOpen,
    setRequestedPanel: mocks.setRequestedPanel,
  }),
}));
vi.mock('@/store/appLockStore', () => ({
  useAppLockStore: () => ({ openDialog: vi.fn() }),
}));
vi.mock('@/services/environment', () => ({
  isTauriAppPlatform: () => false,
  isWebAppPlatform: () => true,
}));
vi.mock('@/services/biometric', () => ({
  getBiometricStatus: vi.fn(),
  getBiometryLabelKey: vi.fn(),
  isBiometricSupported: () => false,
}));
vi.mock('@/utils/window', () => ({
  canToggleFullScreen: () => false,
  tauriHandleSetAlwaysOnTop: vi.fn(),
  toggleFullScreen: vi.fn(),
}));
vi.mock('@/utils/permission', () => ({ requestStoragePermission: vi.fn() }));
vi.mock('@/utils/bridge', () => ({ selectDirectory: vi.fn() }));
vi.mock('@/utils/ambientLight', () => ({ nextThemeMode: () => 'dark' }));
vi.mock('@/helpers/settings', () => ({ saveSysSettings: vi.fn() }));
vi.mock('@/components/stats/ReadingStatsDialog', () => ({
  setReadingStatsDialogVisible: vi.fn(),
}));
vi.mock('@/components/vocabulary/VocabularyDialog', () => ({
  setVocabularyDialogVisible: vi.fn(),
}));
vi.mock('@/app/library/components/BackupWindow', () => ({ setBackupDialogVisible: vi.fn() }));
vi.mock('@/app/library/components/CacheManagerWindow', () => ({
  setCacheManagerDialogVisible: vi.fn(),
}));
vi.mock('@/app/library/components/MigrateDataWindow', () => ({
  setMigrateDataDirDialogVisible: vi.fn(),
}));
vi.mock('@/components/AboutWindow', () => ({ setAboutDialogVisible: vi.fn() }));

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

it('renders third-party Library Sync and About AudioRead without Readest Cloud account rows', () => {
  const onPullLibrary = vi.fn();
  render(
    <SettingsMenu onPullLibrary={onPullLibrary} setIsDropdownOpen={mocks.setIsDropdownOpen} />,
  );

  expect(screen.queryByText('Sign In')).toBeNull();
  expect(screen.queryByText('Account')).toBeNull();
  expect(screen.queryByText('Upgrade to Readest Premium')).toBeNull();
  expect(screen.getByText('About AudioRead')).toBeTruthy();

  fireEvent.click(screen.getByText('Synced just now'));
  expect(onPullLibrary).toHaveBeenCalledWith(true, true);

  fireEvent.click(screen.getByText('Sync Settings'));
  expect(mocks.setRequestedPanel).toHaveBeenCalledWith('Integrations');
  expect(mocks.setSettingsDialogOpen).toHaveBeenCalledWith(true);
});
