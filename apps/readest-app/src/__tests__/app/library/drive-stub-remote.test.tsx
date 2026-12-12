// @vitest-environment happy-dom
import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen } from '@testing-library/react';
import type { Book } from '@/types/book';
import BookItem from '@/app/library/components/BookItem';

vi.mock('next/navigation', () => ({ useRouter: () => ({ push: vi.fn() }) }));
vi.mock('@/context/EnvContext', () => ({ useEnv: () => ({ appService: null }) }));
vi.mock('@/context/AuthContext', () => ({ useAuth: () => ({ user: null }) }));
vi.mock('@/hooks/useTranslation', () => ({
  useTranslation: () => (text: string, params?: { count?: number }) =>
    text.replace('{{count}}', String(params?.count)),
}));
vi.mock('@/hooks/useResponsiveSize', () => ({ useResponsiveSize: (size: number) => size }));
vi.mock('@/hooks/useMedianPageDurationSecs', () => ({ useMedianPageDurationSecs: () => null }));
vi.mock('@/components/BookCover', () => ({ default: () => null }));

const epub: Book = {
  hash: 'epub-book',
  title: 'Dune',
  author: 'Frank Herbert',
  format: 'EPUB',
  createdAt: 1,
  updatedAt: 1,
};
const stub: Book = { ...epub, hash: 'drive-stub', format: 'GDRIVE', filePath: 'gdrive://folder' };

const props = {
  coverFit: 'crop' as const,
  isSelectMode: false,
  bookSelected: false,
  transferProgress: null,
  handleBookUpload: vi.fn(),
  handleBookDownload: vi.fn(),
  showBookDetailsModal: vi.fn(),
  showTimeRemaining: false,
};

afterEach(cleanup);

describe('Drive stub in the library list', () => {
  it('offers no upload button, as it has no local file', () => {
    render(<BookItem {...props} book={stub} mode='grid' />);
    expect(screen.queryByLabelText('Upload Book')).toBeNull();
    expect(screen.queryByLabelText('Download Book')).toBeNull();
  });

  it('still offers the upload button for an ordinary book (control)', () => {
    render(<BookItem {...props} book={epub} mode='grid' />);
    expect(screen.getByLabelText('Upload Book')).toBeTruthy();
  });
});
