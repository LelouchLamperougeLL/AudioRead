// The clock a Google Drive audiobook plays on.
//
// Its track URLs point at the loopback media proxy, which holds the Google
// Bearer itself and cannot refresh it. The re-grant timer in
// openDriveAudiobook keeps it fresh, but Android may throttle that timer while
// the app is in the background, so an expired token shows up only as a failed
// Range request: the element reports `error`, or `stalled` when the request
// hangs. Re-granting and reloading the track where it stopped recovers that
// once; a failure right after the retry is real and reaches the controller as
// it always has.
import { HtmlAudioClock } from '@/services/audiobook/AudiobookClock';
import type { AudiobookClock } from '@/services/audiobook/AudiobookClock';

type ClockEvent = Parameters<AudiobookClock['addEventListener']>[0];

/** A failure this soon after a retry belongs to the same burst and is not retried again. */
export const RETRY_WINDOW_MS = 30_000;

// HtmlAudioClock hands any event name to its element; its signature lists only
// the three the controller listens for.
const STALLED = 'stalled' as unknown as ClockEvent;

export class DriveAudioClock extends HtmlAudioClock {
  #regrant: () => Promise<void>;
  #errorListeners = new Set<() => void>();
  #url: string | null = null;
  #loadSeq = 0;
  #wantsPlay = false;
  #retriedAt = Number.NEGATIVE_INFINITY;
  #destroyed = false;

  #onError = (): void => this.#onFailure(true);
  #onStalled = (): void => this.#onFailure(false);
  #onVisibilityChange = (): void => {
    if (document.visibilityState === 'visible') void this.#regrant();
  };

  /** `regrant` hands the proxy a current token; it must not reject. */
  constructor(regrant: () => Promise<void>) {
    super({ cors: false });
    this.#regrant = regrant;
    super.addEventListener('error', this.#onError);
    super.addEventListener(STALLED, this.#onStalled);
    document.addEventListener('visibilitychange', this.#onVisibilityChange);
  }

  override load(url: string, startAt: number): Promise<void> {
    this.#url = url;
    this.#loadSeq++;
    return super.load(url, startAt);
  }

  override play(): Promise<void> {
    this.#wantsPlay = true;
    return super.play();
  }

  override pause(): void {
    this.#wantsPlay = false;
    super.pause();
  }

  // The controller's `error` listener hears only failures the retry did not fix.
  override addEventListener(type: ClockEvent, fn: () => void): void {
    if (type === 'error') this.#errorListeners.add(fn);
    else super.addEventListener(type, fn);
  }

  override removeEventListener(type: ClockEvent, fn: () => void): void {
    if (type === 'error') this.#errorListeners.delete(fn);
    else super.removeEventListener(type, fn);
  }

  override destroy(): void {
    this.#destroyed = true;
    super.removeEventListener('error', this.#onError);
    super.removeEventListener(STALLED, this.#onStalled);
    document.removeEventListener('visibilitychange', this.#onVisibilityChange);
    this.#errorListeners.clear();
    super.destroy();
  }

  #onFailure(isError: boolean): void {
    if (Date.now() - this.#retriedAt < RETRY_WINDOW_MS) {
      // The retry failed too. A stall is not an error: the element may still recover.
      if (isError) for (const fn of this.#errorListeners) fn();
      return;
    }
    this.#retriedAt = Date.now();
    void this.#retry();
  }

  async #retry(): Promise<void> {
    const url = this.#url;
    const seq = this.#loadSeq;
    const at = this.currentTime;
    await this.#regrant();
    // Gone, or the controller has moved to another track meanwhile.
    if (!url || this.#destroyed || seq !== this.#loadSeq) return;
    await super.load(url, at);
    // A reload pauses the element; resume only what was playing.
    if (this.#wantsPlay) await super.play().catch(() => undefined);
  }
}
