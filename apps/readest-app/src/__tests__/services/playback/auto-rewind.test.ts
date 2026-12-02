// @vitest-environment node
import { describe, expect, it } from 'vitest';
import {
  type AutoRewindPolicy,
  DEFAULT_AUTO_REWIND,
  autoRewindTarget,
} from '@/services/playback/autoRewind';

const P = DEFAULT_AUTO_REWIND;
const SIX_MIN = 6 * 60 * 1000;

describe('DEFAULT_AUTO_REWIND', () => {
  it('has the decided defaults', () => {
    expect(DEFAULT_AUTO_REWIND).toEqual({
      enabled: true,
      minPauseMs: 2000,
      longPauseMs: 300000,
      shortFallbackSec: 5,
      longFallbackSec: 30,
      maxParagraphRewindSec: 180,
    });
  });
});

describe('autoRewindTarget', () => {
  it('stays put after a pause under the minimum', () => {
    expect(autoRewindTarget({ position: 104, pausedMs: 1500, policy: P, sentenceStart: 100 })).toBe(
      104,
    );
  });

  it('rewinds to the sentence start after a short pause', () => {
    expect(autoRewindTarget({ position: 104, pausedMs: 3000, policy: P, sentenceStart: 100 })).toBe(
      100,
    );
  });

  it('rewinds to the paragraph start after a long pause', () => {
    expect(
      autoRewindTarget({
        position: 104,
        pausedMs: SIX_MIN,
        policy: P,
        sentenceStart: 100,
        paragraphStart: 90,
      }),
    ).toBe(90);
  });

  it('falls back to 30 s after a long pause without sync', () => {
    expect(autoRewindTarget({ position: 104, pausedMs: SIX_MIN, policy: P })).toBe(74);
  });

  it('falls back to 5 s after a short pause without sync', () => {
    expect(
      autoRewindTarget({ position: 104, pausedMs: 3000, policy: P, sentenceStart: null }),
    ).toBe(99);
  });

  it('never goes before the chapter start', () => {
    expect(
      autoRewindTarget({
        position: 12,
        pausedMs: 3000,
        policy: P,
        chapterStart: 9,
        sentenceStart: 0,
      }),
    ).toBe(9);
  });

  it('never moves forward', () => {
    expect(autoRewindTarget({ position: 104, pausedMs: 3000, policy: P, sentenceStart: 110 })).toBe(
      104,
    );
  });

  it('never goes below zero', () => {
    expect(autoRewindTarget({ position: 3, pausedMs: 3000, policy: P })).toBe(0);
  });

  it('honours a user-adjusted long pause', () => {
    const policy: AutoRewindPolicy = { ...P, longPauseMs: 60000 };
    expect(
      autoRewindTarget({
        position: 104,
        pausedMs: 61000,
        policy,
        sentenceStart: 100,
        paragraphStart: 90,
      }),
    ).toBe(90);
  });

  it('rewinds at exactly the minimum pause', () => {
    expect(autoRewindTarget({ position: 104, pausedMs: 2000, policy: P, sentenceStart: 100 })).toBe(
      100,
    );
  });

  it('treats exactly the long pause as long', () => {
    expect(
      autoRewindTarget({
        position: 104,
        pausedMs: P.longPauseMs,
        policy: P,
        sentenceStart: 100,
        paragraphStart: 90,
      }),
    ).toBe(90);
  });

  it('stays put when disabled', () => {
    expect(
      autoRewindTarget({
        position: 104,
        pausedMs: SIX_MIN,
        policy: { ...P, enabled: false },
        paragraphStart: 90,
      }),
    ).toBe(104);
  });

  describe('paragraph rewind cap', () => {
    const long = { position: 400, pausedMs: SIX_MIN, policy: P };

    it('uses the paragraph start up to exactly the cap', () => {
      expect(autoRewindTarget({ ...long, sentenceStart: 395, paragraphStart: 220 })).toBe(220);
    });

    it('falls back to the sentence start when the paragraph is further back', () => {
      expect(autoRewindTarget({ ...long, sentenceStart: 395, paragraphStart: 219 })).toBe(395);
    });

    it('falls back to the time step when the paragraph is too far and there is no sentence', () => {
      expect(autoRewindTarget({ ...long, paragraphStart: 0 })).toBe(370);
      expect(autoRewindTarget({ ...long, sentenceStart: null, paragraphStart: 0 })).toBe(370);
    });

    it('honours a user-adjusted cap', () => {
      const policy: AutoRewindPolicy = { ...P, maxParagraphRewindSec: 20 };
      expect(autoRewindTarget({ ...long, policy, sentenceStart: 395, paragraphStart: 379 })).toBe(
        395,
      );
      expect(autoRewindTarget({ ...long, policy, sentenceStart: 395, paragraphStart: 380 })).toBe(
        380,
      );
    });
  });

  describe('non-finite numbers', () => {
    it('returns the position unchanged for a non-finite position or pause', () => {
      expect(autoRewindTarget({ position: Number.NaN, pausedMs: 5000, policy: P })).toBeNaN();
      expect(
        autoRewindTarget({ position: Number.POSITIVE_INFINITY, pausedMs: 5000, policy: P }),
      ).toBe(Number.POSITIVE_INFINITY);
      expect(
        autoRewindTarget({ position: 104, pausedMs: Number.NaN, policy: P, sentenceStart: 100 }),
      ).toBe(104);
      expect(
        autoRewindTarget({
          position: 104,
          pausedMs: Number.POSITIVE_INFINITY,
          policy: P,
          sentenceStart: 100,
        }),
      ).toBe(104);
    });

    it('counts a non-finite sentence start as missing', () => {
      expect(
        autoRewindTarget({ position: 104, pausedMs: 3000, policy: P, sentenceStart: Number.NaN }),
      ).toBe(99);
    });

    it('counts a non-finite paragraph start as missing', () => {
      expect(
        autoRewindTarget({
          position: 104,
          pausedMs: SIX_MIN,
          policy: P,
          sentenceStart: 100,
          paragraphStart: Number.NaN,
        }),
      ).toBe(100);
      expect(
        autoRewindTarget({
          position: 104,
          pausedMs: SIX_MIN,
          policy: P,
          paragraphStart: Number.NEGATIVE_INFINITY,
        }),
      ).toBe(74);
    });

    it('counts a non-finite chapter start as missing', () => {
      expect(
        autoRewindTarget({
          position: 3,
          pausedMs: 3000,
          policy: P,
          chapterStart: Number.NaN,
          sentenceStart: 1,
        }),
      ).toBe(1);
    });
  });
});
