/**
 * Where playback resumes after a pause: back to the start of the current
 * sentence (short pause) or paragraph (long pause), or a fixed step back when
 * there is no sync data. Never before the chapter start, never forward.
 */
export interface AutoRewindPolicy {
  enabled: boolean;
  /** Pauses shorter than this resume in place. */
  minPauseMs: number;
  /** Pauses at least this long rewind to the paragraph start. User-adjustable. */
  longPauseMs: number;
  /** Seconds to step back after a short pause without sync data. */
  shortFallbackSec: number;
  /** Seconds to step back after a long pause without sync data. */
  longFallbackSec: number;
  /** A paragraph start further back than this is ignored for the sentence start. */
  maxParagraphRewindSec: number;
}

export const DEFAULT_AUTO_REWIND: AutoRewindPolicy = {
  enabled: true,
  minPauseMs: 2000,
  longPauseMs: 300000,
  shortFallbackSec: 5,
  longFallbackSec: 30,
  maxParagraphRewindSec: 180,
};

const finiteOrNull = (value: number | null | undefined): number | null =>
  typeof value === 'number' && Number.isFinite(value) ? value : null;

export function autoRewindTarget(a: {
  position: number;
  pausedMs: number;
  policy: AutoRewindPolicy;
  chapterStart?: number;
  sentenceStart?: number | null;
  paragraphStart?: number | null;
}): number {
  const { position, pausedMs, policy } = a;
  if (!Number.isFinite(position) || !Number.isFinite(pausedMs)) return position;
  if (!policy.enabled || pausedMs < policy.minPauseMs) return position;
  const long = pausedMs >= policy.longPauseMs;
  const sentenceStart = finiteOrNull(a.sentenceStart);
  const paragraphStart = finiteOrNull(a.paragraphStart);
  let synced = sentenceStart;
  if (
    long &&
    paragraphStart !== null &&
    position - paragraphStart <= policy.maxParagraphRewindSec
  ) {
    synced = paragraphStart;
  }
  const target = synced ?? position - (long ? policy.longFallbackSec : policy.shortFallbackSec);
  const floor = Math.max(finiteOrNull(a.chapterStart) ?? 0, 0);
  return Math.min(Math.max(target, floor), position);
}
