// @vitest-environment node
import { describe, it, expect } from 'vitest';
import {
  buildAnnotationUrl,
  buildBookAppLink,
  parseAnnotationDeepLink,
  parseBookDeepLink,
  parseDeviceLinkDeepLink,
  parseWidgetEditShelfDeepLink,
  parseWidgetGroupDeepLink,
} from '../../utils/deeplink';

describe('buildAnnotationUrl', () => {
  const link = { bookHash: 'abc', noteId: 'n1', cfi: '/6/4!/4/2' };

  it('builds the custom-scheme app URL when linkType is "app"', () => {
    const url = buildAnnotationUrl(link, 'app');
    expect(url.startsWith('audioread://book/abc/annotation/n1')).toBe(true);
  });

  // AudioRead has no web app: a saved 'web' choice still yields the app link.
  it('builds the audioread:// app URL even when linkType is "web"', () => {
    const url = buildAnnotationUrl(link, 'web');
    expect(url).toBe(buildAnnotationUrl(link, 'app'));
    expect(url.startsWith('audioread://book/abc/annotation/n1')).toBe(true);
    expect(url).not.toContain('readest.com');
  });

  it('preserves the cfi query for both link types', () => {
    const encoded = encodeURIComponent(link.cfi);
    expect(buildAnnotationUrl(link, 'app')).toContain(`cfi=${encoded}`);
    expect(buildAnnotationUrl(link, 'web')).toContain(`cfi=${encoded}`);
  });

  it('omits the cfi query when no cfi is provided', () => {
    const url = buildAnnotationUrl({ bookHash: 'abc', noteId: 'n1' }, 'app');
    expect(url).toBe('audioread://book/abc/annotation/n1');
  });
});

describe('widget group deep link', () => {
  it('parses a group link into its axis and decoded group id', () => {
    expect(parseWidgetGroupDeepLink('readest://widget-group/series/a1b2%20c3')).toEqual({
      groupBy: 'series',
      groupId: 'a1b2 c3',
    });
    expect(parseWidgetGroupDeepLink('readest://widget-group/series')).toBeNull();
    // Malformed percent-encoding is rejected, not thrown.
    expect(parseWidgetGroupDeepLink('readest://widget-group/series/a%')).toBeNull();
  });

  it('only accepts the app scheme, never the web host', () => {
    expect(parseWidgetGroupDeepLink('https://web.readest.com/o/widget-group/series/x')).toBeNull();
  });
});

describe('audioread:// app scheme', () => {
  it('builds book links with the audioread:// scheme', () => {
    expect(buildBookAppLink('abc', '/6/4')).toBe(
      `audioread://book/abc?cfi=${encodeURIComponent('/6/4')}`,
    );
  });

  it('parses audioread:// links and still accepts legacy readest:// links', () => {
    expect(parseBookDeepLink('audioread://book/abc')).toEqual({ bookHash: 'abc' });
    expect(parseBookDeepLink('readest://book/abc')).toEqual({ bookHash: 'abc' });
    expect(parseAnnotationDeepLink('audioread://book/abc/annotation/n1')).toEqual({
      bookHash: 'abc',
      noteId: 'n1',
      cfi: undefined,
    });
    expect(parseWidgetGroupDeepLink('audioread://widget-group/series/s1')).toEqual({
      groupBy: 'series',
      groupId: 's1',
    });
    expect(parseDeviceLinkDeepLink('audioread://link?code=AB')).toEqual({ code: 'AB' });
  });

  it('rejects other custom schemes', () => {
    expect(parseBookDeepLink('foo://book/abc')).toBeNull();
  });
});

describe('widget edit-shelf deep link', () => {
  it('parses the decoded shelf id', () => {
    expect(parseWidgetEditShelfDeepLink('readest://widget-edit-shelf/a1b2%20c3')).toEqual({
      shelfId: 'a1b2 c3',
    });
    expect(parseWidgetEditShelfDeepLink('readest://widget-edit-shelf/')).toBeNull();
    // Malformed percent-encoding is rejected, not thrown.
    expect(parseWidgetEditShelfDeepLink('readest://widget-edit-shelf/a%')).toBeNull();
  });

  it('only accepts the app scheme, never the web host', () => {
    expect(
      parseWidgetEditShelfDeepLink('https://web.readest.com/o/widget-edit-shelf/x'),
    ).toBeNull();
  });
});
