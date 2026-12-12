// @vitest-environment happy-dom
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';

import ImportMenu from '@/app/library/components/ImportMenu';

vi.mock('@/hooks/useTranslation', () => ({
  useTranslation: () => (key: string) => key,
}));

vi.mock('@/context/EnvContext', () => ({
  useEnv: () => ({ appService: { isOnlineCatalogsAccessible: false } }),
}));

afterEach(() => {
  cleanup();
});

const baseProps = {
  onImportBooksFromFiles: vi.fn(),
  onOpenCatalogManager: vi.fn(),
  onOpenFeeds: vi.fn(),
};

describe('ImportMenu Google Drive entry', () => {
  it('shows Google Drive and calls the prop, then closes the menu', () => {
    const onImportFromGoogleDrive = vi.fn();
    const setIsDropdownOpen = vi.fn();
    render(
      <ImportMenu
        {...baseProps}
        setIsDropdownOpen={setIsDropdownOpen}
        onImportFromGoogleDrive={onImportFromGoogleDrive}
      />,
    );

    const item = screen.getByRole('menuitem', { name: /Google Drive/ });
    // The monochrome Drive glyph renders as an svg sized like its siblings.
    expect(item.querySelector('svg')?.getAttribute('class')).toContain('h-5 w-5');
    fireEvent.click(item);

    expect(onImportFromGoogleDrive).toHaveBeenCalledTimes(1);
    expect(setIsDropdownOpen).toHaveBeenCalledWith(false);
  });

  it('hides the entry when no handler is given', () => {
    render(<ImportMenu {...baseProps} />);
    expect(screen.queryByRole('menuitem', { name: /Google Drive/ })).toBeNull();
  });
});
