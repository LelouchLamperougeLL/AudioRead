// The clock a Google Drive audiobook plays on.
//
// Its track URLs point at the loopback media proxy, which holds the Google
// Bearer itself and cannot refresh it. The re-grant timer in
// openDriveAudiobook keeps it fresh, but Android may throttle that timer while
// the app is in the background, so an expired token shows up only as a failed
// Range request and the element reports `error`. Re-granting and reloading the
// track where it stopped recovers that once; a failure right after the retry
// is real and reaches the controller as it always has, and the controller's
// own reload then waits for a fresh token too. `stalled` only means no data
// arrived for a few seconds, often with plenty still buffered, so it re-grants
// without a reload and leaves the retry window alone.
import { HtmlAudioClock } from '@/services/audiobook/AudiobookClock';
import type { ClockEvent } from '@/services/audiobook/AudiobookClock';

/** A failure this soon after a retry belongs to the same burst and is not retried again. */
export const RETRY_WINDOW_MS = 30_000;
/** Play waits this long for the token to be renewed, then goes ahead; the renewal keeps running. */
export const RENEW_WAIT_MS = 3_000;

export class DriveAudioClock extends HtmlAudioClock {
  #regrant: () => Promise<void>;
  #errorListeners = new Set<() => void>();
  #url: string | null = null;
  #loadSeq = 0;
  #wantsPlay = false;
  #retriedAt = Number.NEGATIVE_INFINITY;
  #surfacedAt = Number.NEGATIVE_INFINITY;
  #destroyed = false;

  #onError = (): void => {
    if (Date.now() - this.#retriedAt < RETRY_WINDOW_MS) {
      this.#surfacedAt = Date.now();
      for (const fn of this.#errorListeners) fn();
      return;
    }
    this.#retriedAt = Date.now();
    void this.#retry();
  };
  #onStalled = (): void => void this.#regrant();
  #onVisibilityChange = (): void => {
    if (document.visibilityState === 'visible') void this.#regrant();
  };

  /** `regrant` hands the proxy a current token; it must not reject. */
  constructor(regrant: () => Promise<void>) {
    super({ cors: false });
    this.#regrant = regrant;
    super.addEventListener('error', this.#onError);
    super.addEventListener('stalled', this.#onStalled);
    document.addEventListener('visibilitychange', this.#onVisibilityChange);
  }

  override async load(url: string, startAt: number): Promise<void> {
    this.#url = url;
    const seq = ++this.#loadSeq;
    // The controller reloads after an error the retry did not fix: give it a fresh token.
    if (Date.now() - this.#surfacedAt < RETRY_WINDOW_MS) {
      await this.#regrant();
      // Another load took over while the token was refreshed.
      if (seq !== this.#loadSeq) return;
    }
    return super.load(url, startAt);
  }

  // The proxy's token is renewed only while playing, so after a long pause it
  // may be stale: renew it before the element asks for more bytes, but wait at
  // most RENEW_WAIT_MS (the refresh has no timeout of its own). A renewal that
  // is still running grants when it lands, and `error` covers a stale token.
  override async play(): Promise<void> {
    this.#wantsPlay = true;
    let timer: ReturnType<typeof setTimeout> | undefined;
    const bound = new Promise<void>((resolve) => {
      timer = setTimeout(resolve, RENEW_WAIT_MS);
    });
    try {
      await Promise.race([this.#regrant(), bound]);
    } finally {
      clearTimeout(timer);
    }
    // Closed while the token was renewed: start nothing, and never settle. The
    // controller does not check that it was shut down after `await play()`, so
    // returning or throwing would run its playing-state, tick and onPlay code
    // on a dead session (the emptied element's own play() never settled either).
    if (this.#destroyed) return new Promise<void>(() => {});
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
    super.removeEventListener('stalled', this.#onStalled);
    document.removeEventListener('visibilitychange', this.#onVisibilityChange);
    this.#errorListeners.clear();
    super.destroy();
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
