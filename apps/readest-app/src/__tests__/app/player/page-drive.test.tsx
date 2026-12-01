import { StrictMode } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import type { Book } from '@/types/book';

const mocks = vi.hoisted(() => ({
  openDriveAudiobookSession: vi.fn(),
  openAudiobookSession: vi.fn(),
}));

vi.mock('next/navigation', () => ({
  useSearchParams: () => new URLSearchParams('id=h1'),
}));
vi.mock('@/hooks/useAppRouter', () => ({
  useAppRouter: () => ({ push: vi.fn(), replace: vi.fn(), back: vi.fn() }),
}));
vi.mock('@/hooks/useOpenLaunchLinks', () => ({ useOpenLaunchLinks: () => {} }));
vi.mock('@/hooks/useLibrary', () => ({ useLibrary: () => ({ libraryLoaded: true }) }));
vi.mock('@/hooks/useTheme', () => ({ useTheme: () => undefined }));
vi.mock('@/store/themeStore', () => ({
  useThemeStore: () => ({ safeAreaInsets: { top: 0, bottom: 0 }, isRoundedWindow: false }),
}));

const appService = {};
vi.mock('@/context/EnvContext', () => ({
  useEnv: () => ({ envConfig: { getAppService: async () => appService }, appService }),
}));

vi.mock('@/services/audiobook/openAudiobook', () => ({
  openAudiobookSession: mocks.openAudiobookSession,
  loadAbsEpisodes: vi.fn(),
}));
vi.mock('@/services/bookorbit/openBookOrbitAudiobook', () => ({
  openBookOrbitAudiobookSession: vi.fn(),
}));
vi.mock('@/services/driveLibrary/openDriveAudiobook', () => ({
  openDriveAudiobookSession: mocks.openDriveAudiobookSession,
}));
vi.mock('@/services/tts/TTSSessionManager', () => ({
  ttsSessionManager: {
    getSessionByHash: () => null,
    addEventListener: () => {},
    removeEventListener: () => {},
  },
}));
vi.mock('@/utils/nav', () => ({ navigateToLibrary: vi.fn(), navigateToReader: vi.fn() }));
vi.mock('@/components/Toast', () => ({ Toast: () => null }));
vi.mock('@/components/Spinner', () => ({
  default: ({ loading }: { loading: boolean }) => (loading ? <div data-testid='spinner' /> : null),
}));
vi.mock('@/app/player/components/PlayerView', () => ({
  default: ({ bookKey }: { bookKey: string }) => <div data-testid='player-view'>{bookKey}</div>,
}));

import { useLibraryStore } from '@/store/libraryStore';
import { navigateToLibrary, navigateToReader } from '@/utils/nav';
import PlayerPage from '@/app/player/page';

const driveBook: Book = {
  hash: 'h1',
  format: 'GDRIVE',
  filePath: 'gdrive://folder-1',
  title: 'Dune',
  author: 'Frank Herbert',
  createdAt: 0,
  updatedAt: 0,
};

describe('PlayerPage with a Google Drive book', () => {
  afterEach(() => {
    cleanup();
    useLibraryStore.getState().setLibrary([]);
  });

  it('opens it with the Drive opener and renders the player instead of the reader', async () => {
    const start = vi.fn().mockResolvedValue(undefined);
    mocks.openDriveAudiobookSession.mockResolvedValue({
      bookKey: 'h1-k',
      controller: { kind: 'audiobook', state: 'stopped', start },
    });
    useLibraryStore.getState().setLibrary([driveBook]);

    render(<PlayerPage />);

    await waitFor(() => expect(screen.getByTestId('player-view').textContent).toBe('h1-k'));
    expect(mocks.openDriveAudiobookSession).toHaveBeenCalledWith({
      appService,
      book: driveBook,
      signal: expect.any(AbortSignal),
    });
    expect(mocks.openAudiobookSession).not.toHaveBeenCalled();
    expect(navigateToReader).not.toHaveBeenCalled();
    expect(navigateToLibrary).not.toHaveBeenCalled();
    expect(start).toHaveBeenCalledTimes(1);
  });

  const openSignal = () =>
    (mocks.openDriveAudiobookSession.mock.lastCall?.[0] as { signal: AbortSignal }).signal;

  it('abandons a slow open when the player unmounts', async () => {
    mocks.openDriveAudiobookSession.mockReturnValue(new Promise(() => {}));
    useLibraryStore.getState().setLibrary([driveBook]);

    const { unmount } = render(<PlayerPage />);
    await waitFor(() => expect(mocks.openDriveAudiobookSession).toHaveBeenCalled());
    expect(openSignal().aborted).toBe(false);
    unmount();

    await waitFor(() => expect(openSignal().aborted).toBe(true));
  });

  it("keeps the open alive through StrictMode's effect replay", async () => {
    mocks.openDriveAudiobookSession.mockClear();
    mocks.openDriveAudiobookSession.mockReturnValue(new Promise(() => {}));
    useLibraryStore.getState().setLibrary([driveBook]);

    render(
      <StrictMode>
        <PlayerPage />
      </StrictMode>,
    );
    await waitFor(() => expect(mocks.openDriveAudiobookSession).toHaveBeenCalled());
    await new Promise((resolve) => setTimeout(resolve, 10));

    expect(mocks.openDriveAudiobookSession).toHaveBeenCalledTimes(1);
    expect(openSignal().aborted).toBe(false);
  });
});
