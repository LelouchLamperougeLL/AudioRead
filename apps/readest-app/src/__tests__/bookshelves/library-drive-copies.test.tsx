// @vitest-environment happy-dom
import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen, within } from '@testing-library/react';
import type { Book, BooksGroup } from '@/types/book';
import type { ShelfSection } from '@/app/library/components/BookshelfStream';
import type { BookshelfDefinition } from '@/types/bookshelf';
import { useLibraryStore } from '@/store/libraryStore';
import { useSettingsStore } from '@/store/settingsStore';
import { DEFAULT_SYSTEM_SETTINGS as partialSettings } from '@/services/constants';
import type { SystemSettings } from '@/types/settings';
import Bookshelf from '@/app/library/components/Bookshelf';
const DEFAULT_SYSTEM_SETTINGS = partialSettings as SystemSettings;

const mocks = vi.hoisted(() => ({
  params: new URLSearchParams(),
  translate: (s: string) => s,
  durations: {},
  servers: [],
  router: { push: vi.fn(), replace: vi.fn() },
  initialize: () => {},
  instance: () => undefined,
}));
vi.mock('@/app/library/components/BookshelfDragDrop', () => ({
  BookshelfDragDrop: ({ children }: { children: React.ReactNode }) => children,
  BookshelfDragItem: ({ children }: { children: React.ReactNode }) => children,
}));
vi.mock('next/navigation', () => ({
  useRouter: () => mocks.router,
  useSearchParams: () => mocks.params,
}));
vi.mock('@/context/EnvContext', () => ({ useEnv: () => ({ envConfig: {}, appService: {} }) }));
vi.mock('@/app/library/components/LibrarySearchResults', () => ({
  default: ({ books }: { books: Book[] }) => (
    <div data-testid='content-search-results' data-books={books.map((b) => b.hash).join(',')} />
  ),
}));
vi.mock('@/context/AuthContext', () => ({ useAuth: () => ({ user: null }) }));
vi.mock('@/hooks/useTranslation', () => ({ useTranslation: () => mocks.translate }));
vi.mock('@/hooks/useMedianPageDurationSecs', () => ({
  useMedianPageDurationsSecs: () => mocks.durations,
}));
vi.mock('@/hooks/useResponsiveSize', () => ({ useResponsiveSize: (n: number) => n }));
vi.mock('@/app/library/hooks/useSpatialNavigation', () => ({ useSpatialNavigation: () => {} }));
vi.mock('@/app/library/hooks/useOpenBook', () => ({ useOpenBook: () => ({ openBook: vi.fn() }) }));
vi.mock('@/store/absServerStore', () => ({
  useABSServerStore: () => mocks.servers,
  isAbsBookOrphaned: () => false,
}));
vi.mock('overlayscrollbars-react', () => ({
  useOverlayScrollbars: () => [mocks.initialize, mocks.instance],
}));
vi.mock('@/app/library/components/ShareBookDialog', () => ({ default: () => null }));
vi.mock('@/app/library/components/BookshelfItem', () => ({
  default: ({ item }: { item: Book | BooksGroup }) => (
    <button>{'hash' in item ? item.title : item.name}</button>
  ),
}));
vi.mock('@/app/library/components/SelectModeActions', () => ({ default: () => null }));
vi.mock('@/app/library/components/BookshelfStream', () => ({
  default: ({
    sections,
    renderItem,
  }: {
    sections: ShelfSection[];
    renderItem: (
      item: Book | BooksGroup,
      layout: 'list' | 'grid',
      shelf: BookshelfDefinition,
    ) => React.ReactNode;
  }) => (
    <>
      {sections.map((s) => (
        <section key={s.definition.id} data-testid={s.definition.id}>
          {s.items.map((item) => (
            <div key={'hash' in item ? item.hash : item.id}>
              {renderItem(item, 'grid', s.definition)}
            </div>
          ))}
        </section>
      ))}
    </>
  ),
}));

const make = (hash: string, extra: Partial<Book> = {}): Book => ({
  hash,
  title: `Book ${hash}`,
  author: 'Writer',
  format: 'EPUB',
  createdAt: 1,
  updatedAt: 1,
  progress: [1, 100],
  ...extra,
});
const stub = make('stub', { format: 'GDRIVE', filePath: 'gdrive://folder' });
const copy = make('copy', { driveBook: 'stub' });
const ordinary = make('plain');
const library = [stub, copy, ordinary];

const noop = () => {};
const props = {
  libraryBooks: library,
  isSelectMode: false,
  isSelectAll: false,
  isSelectNone: false,
  onScrollerRef: noop,
  handleImportBooks: noop,
  handleBookDownload: async () => true,
  handleBookUpload: async () => true,
  handleBookDelete: async () => true,
  handleBookPurge: async () => true,
  handleBookDeleteLocalCopy: async () => true,
  handleSetSelectMode: noop,
  handleShowDetailsBook: noop,
  handleLibraryNavigation: noop,
  handlePushLibrary: async () => {},
  booksTransferProgress: {},
  contentSearch: null,
  onSearchContents: noop,
};

beforeEach(() => {
  mocks.params = new URLSearchParams();
  useSettingsStore.setState({
    settings: { ...DEFAULT_SYSTEM_SETTINGS, libraryGroupBy: 'none' },
  });
  useLibraryStore.getState().setLibrary(library);
});
afterEach(cleanup);

describe('Drive copies on the bookshelf', () => {
  it('keeps downloaded Drive copies off the shelf but shows the stub', () => {
    render(<Bookshelf {...props} />);
    const titles = within(screen.getByTestId('default'))
      .getAllByRole('button')
      .map((b) => b.textContent);
    expect(titles).toContain('Book stub');
    expect(titles).toContain('Book plain');
    expect(titles).not.toContain('Book copy');
  });

  it('does not hand Drive copies to the library content search', () => {
    mocks.params = new URLSearchParams('q=Book&search=text');
    render(
      <Bookshelf
        {...props}
        contentSearch={{
          query: 'Book',
          config: { scope: 'book', mode: 'contains', matchCase: false, matchDiacritics: false },
        }}
      />,
    );
    const searched = screen.getByTestId('content-search-results').dataset['books']!.split(',');
    expect(searched).not.toContain('copy');
    expect(searched).toContain('plain');
  });
});
