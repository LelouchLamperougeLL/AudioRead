// @vitest-environment happy-dom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BookshelvesEditor } from '@/app/library/components/BookshelvesDialog';
import { useSettingsStore } from '@/store/settingsStore';
import { useLibraryStore } from '@/store/libraryStore';
import { DEFAULT_SYSTEM_SETTINGS as partialSettings } from '@/services/constants';
import type { SystemSettings } from '@/types/settings';
import type { Book } from '@/types/book';
const DEFAULT_SYSTEM_SETTINGS = partialSettings as SystemSettings;

const searchParamsRef = vi.hoisted(() => ({ current: new URLSearchParams() }));
vi.mock('next/navigation', () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  useSearchParams: () => searchParamsRef.current,
}));
vi.mock('@/utils/nav', () => ({ navigateToLibrary: vi.fn() }));
vi.mock('@/context/EnvContext', () => ({ useEnv: () => ({ envConfig: {}, appService: null }) }));
vi.mock('@/services/bookshelves/persistence', () => ({ saveBookshelfDraft: vi.fn() }));
vi.mock('@/hooks/useTranslation', () => ({
  useTranslation: () => (s: string) => s,
}));
vi.mock('@/app/library/components/BookshelfItem', () => ({
  default: ({ item }: { item: Book }) => <span>{item.title}</span>,
}));
vi.mock('@/app/library/components/GroupItem', () => ({ default: () => null }));
vi.mock('@/app/library/components/BookshelfStream', () => ({
  default: ({
    sections,
    renderItem,
  }: React.ComponentProps<typeof import('@/app/library/components/BookshelfStream').default>) => (
    <div data-testid='preview'>
      {sections.map((s) => (
        <div key={s.definition.id}>
          {s.items.map((b) =>
            'hash' in b ? <div key={b.hash}>{renderItem(b, 'grid', s.definition)}</div> : null,
          )}
        </div>
      ))}
    </div>
  ),
}));
vi.mock('@/store/absServerStore', () => ({
  useABSServerStore: () => [],
  isAbsBookOrphaned: () => false,
}));

const make = (hash: string, extra: Partial<Book> = {}): Book => ({
  hash,
  title: `Book ${hash}`,
  author: 'Writer',
  format: 'EPUB',
  createdAt: 1,
  updatedAt: 1,
  ...extra,
});

beforeEach(() => {
  vi.stubGlobal(
    'ResizeObserver',
    class {
      observe() {}
      unobserve() {}
      disconnect() {}
    },
  );
  useSettingsStore.setState({
    settings: { ...DEFAULT_SYSTEM_SETTINGS, version: 1, libraryGroupBy: 'none' },
  });
  useLibraryStore.setState({
    library: [make('stub', { format: 'GDRIVE' }), make('copy', { driveBook: 'stub' }), make('p')],
  });
});
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

describe('bookshelf editor with Drive copies', () => {
  it('previews the stub and ordinary books but not downloaded Drive copies', async () => {
    render(<BookshelvesEditor />);
    fireEvent.click(screen.getByRole('button', { name: 'Default' }));
    await waitFor(() => expect(screen.getByTestId('preview')).toBeTruthy());
    const titles = Array.from(screen.getByTestId('preview').querySelectorAll('span')).map(
      (node) => node.textContent,
    );
    expect(titles).toContain('Book stub');
    expect(titles).toContain('Book p');
    expect(titles).not.toContain('Book copy');
  });
});
