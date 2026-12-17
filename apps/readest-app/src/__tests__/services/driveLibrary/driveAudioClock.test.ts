import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  DriveAudioClock,
  RENEW_WAIT_MS,
  RETRY_WINDOW_MS,
} from '@/services/driveLibrary/driveAudioClock';

const TRACK_URL = 'http://127.0.0.1:9/secret/media?u=track-1';

// jsdom has no media pipeline: stub it and keep the element the clock created.
let element: HTMLMediaElement;
let loads: string[];
let plays: number;

beforeEach(() => {
  loads = [];
  plays = 0;
  vi.spyOn(HTMLMediaElement.prototype, 'load').mockImplementation(function (
    this: HTMLMediaElement,
  ) {
    element = this;
    loads.push(this.src);
  });
  vi.spyOn(HTMLMediaElement.prototype, 'play').mockImplementation(async () => {
    plays++;
  });
  vi.spyOn(HTMLMediaElement.prototype, 'pause').mockImplementation(() => {});
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

/** A clock playing TRACK_URL at 42 s, with a spy on what reaches the controller. */
const playingClock = async () => {
  const regrant = vi.fn(async () => {});
  const clock = new DriveAudioClock(regrant);
  const onError = vi.fn();
  clock.addEventListener('error', onError);
  await clock.load(TRACK_URL, 0);
  await clock.play();
  clock.currentTime = 42;
  loads = [];
  plays = 0;
  regrant.mockClear(); // the setup's own play() re-granted once
  return { clock, regrant, onError };
};

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

describe('DriveAudioClock', () => {
  it('re-grants, then reloads the track at the current position and resumes, on an error', async () => {
    const { regrant, onError } = await playingClock();

    element.dispatchEvent(new Event('error'));
    await settle();

    expect(regrant).toHaveBeenCalledTimes(1);
    expect(loads).toEqual([TRACK_URL]);
    expect(element.currentTime).toBe(42);
    expect(plays).toBe(1);
    expect(onError).not.toHaveBeenCalled();
  });

  it('surfaces a second error in the same burst instead of retrying again', async () => {
    const { regrant, onError } = await playingClock();

    element.dispatchEvent(new Event('error'));
    await settle();
    element.dispatchEvent(new Event('error'));
    await settle();

    expect(regrant).toHaveBeenCalledTimes(1);
    expect(loads).toHaveLength(1);
    expect(onError).toHaveBeenCalledTimes(1);
  });

  it('retries again once the burst is over', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    const { regrant, onError } = await playingClock();

    element.dispatchEvent(new Event('error'));
    await settle();
    vi.setSystemTime(Date.now() + RETRY_WINDOW_MS);
    element.dispatchEvent(new Event('error'));
    await settle();

    expect(regrant).toHaveBeenCalledTimes(2);
    expect(loads).toHaveLength(2);
    expect(onError).not.toHaveBeenCalled();
  });

  it('only re-grants on a stall, keeping the buffer', async () => {
    const { regrant, onError } = await playingClock();
    const src = element.src;

    element.dispatchEvent(new Event('stalled'));
    await settle();
    element.dispatchEvent(new Event('stalled'));
    await settle();

    expect(regrant).toHaveBeenCalledTimes(2);
    expect(loads).toEqual([]);
    expect(element.src).toBe(src);
    expect(onError).not.toHaveBeenCalled();
  });

  it('still re-grants and reloads once on an error soon after a stall', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    const { regrant, onError } = await playingClock();

    element.dispatchEvent(new Event('stalled'));
    await settle();
    vi.setSystemTime(Date.now() + 5_000);
    element.dispatchEvent(new Event('error'));
    await settle();

    expect(regrant).toHaveBeenCalledTimes(2);
    expect(loads).toEqual([TRACK_URL]);
    expect(onError).not.toHaveBeenCalled();
  });

  it('re-grants before the controller reloads after a failed retry', async () => {
    const { clock, regrant, onError } = await playingClock();
    element.dispatchEvent(new Event('error'));
    await settle();
    element.dispatchEvent(new Event('error'));
    expect(onError).toHaveBeenCalledTimes(1);
    loads = [];

    let finishRegrant = () => {};
    regrant.mockImplementationOnce(() => new Promise<void>((resolve) => (finishRegrant = resolve)));
    const loading = clock.load(TRACK_URL, 42);
    await settle();
    expect(regrant).toHaveBeenCalledTimes(2);
    expect(loads).toEqual([]);

    finishRegrant();
    await loading;
    expect(loads).toEqual([TRACK_URL]);
  });

  it('re-grants before the element plays, so a resume never carries a stale token', async () => {
    const order: string[] = [];
    let finishRegrant = () => {};
    const regrant = vi.fn(
      () =>
        new Promise<void>((resolve) => {
          finishRegrant = () => {
            order.push('regrant');
            resolve();
          };
        }),
    );
    vi.spyOn(HTMLMediaElement.prototype, 'play').mockImplementation(async () => {
      order.push('play');
    });
    const clock = new DriveAudioClock(regrant);
    await clock.load(TRACK_URL, 0);

    const playing = clock.play();
    await settle();
    expect(order).toEqual([]); // still waiting for the grant

    finishRegrant();
    await playing;
    expect(order).toEqual(['regrant', 'play']);
    expect(regrant).toHaveBeenCalledTimes(1);
    expect(loads).toEqual([TRACK_URL]); // a re-grant does not reload the track
  });

  it('plays after the wait bound when the renewal never settles', async () => {
    vi.useFakeTimers();
    const regrant = vi.fn(() => new Promise<void>(() => {}));
    const clock = new DriveAudioClock(regrant);
    await clock.load(TRACK_URL, 0);

    const playing = clock.play();
    await vi.advanceTimersByTimeAsync(RENEW_WAIT_MS - 1);
    expect(plays).toBe(0);
    await vi.advanceTimersByTimeAsync(1);
    await playing;

    expect(plays).toBe(1);
    expect(regrant).toHaveBeenCalledTimes(1); // the renewal itself keeps running
  });

  it('leaves no timer behind when the renewal wins the wait', async () => {
    vi.useFakeTimers();
    const clock = new DriveAudioClock(async () => {});
    await clock.load(TRACK_URL, 0);

    await clock.play();

    expect(plays).toBe(1);
    expect(vi.getTimerCount()).toBe(0);
  });

  it('leaves play pending and the element silent when the clock was destroyed during the wait', async () => {
    vi.useFakeTimers();
    let finishRegrant = () => {};
    const clock = new DriveAudioClock(
      () => new Promise<void>((resolve) => (finishRegrant = resolve)),
    );
    await clock.load(TRACK_URL, 0);

    let settled = false;
    void clock.play().then(
      () => (settled = true),
      () => (settled = true),
    );
    await vi.advanceTimersByTimeAsync(0);
    clock.destroy();
    finishRegrant();
    await vi.advanceTimersByTimeAsync(RENEW_WAIT_MS + 1);

    expect(settled).toBe(false); // a caller of a closed clock keeps waiting, as on the emptied element
    expect(plays).toBe(0);
  });

  it('loads without a re-grant when nothing failed recently', async () => {
    const { clock, regrant } = await playingClock();

    await clock.load(TRACK_URL, 0);

    expect(regrant).not.toHaveBeenCalled();
    expect(loads).toEqual([TRACK_URL]);
  });

  it('stays paused after the reload when the controller had paused', async () => {
    const { clock } = await playingClock();
    clock.pause();

    element.dispatchEvent(new Event('error'));
    await settle();

    expect(loads).toEqual([TRACK_URL]);
    expect(plays).toBe(0);
  });

  it('does not reload a track the controller has already moved away from', async () => {
    let finishRegrant = () => {};
    const regrant = vi.fn(() => new Promise<void>((resolve) => (finishRegrant = resolve)));
    const clock = new DriveAudioClock(regrant);
    await clock.load(TRACK_URL, 0);

    element.dispatchEvent(new Event('error'));
    await clock.load('http://127.0.0.1:9/secret/media?u=track-2', 0);
    finishRegrant();
    await settle();

    expect(loads).toEqual([TRACK_URL, 'http://127.0.0.1:9/secret/media?u=track-2']);
  });

  it('re-grants when the app comes back to the foreground', async () => {
    const { regrant } = await playingClock();
    const visibility = vi.spyOn(document, 'visibilityState', 'get');

    visibility.mockReturnValue('hidden');
    document.dispatchEvent(new Event('visibilitychange'));
    expect(regrant).not.toHaveBeenCalled();

    visibility.mockReturnValue('visible');
    document.dispatchEvent(new Event('visibilitychange'));
    expect(regrant).toHaveBeenCalledTimes(1);
    expect(loads).toEqual([]);
  });

  it('removes its listeners on destroy', async () => {
    const { clock, regrant, onError } = await playingClock();
    vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('visible');

    clock.destroy();
    loads = [];
    element.dispatchEvent(new Event('error'));
    element.dispatchEvent(new Event('stalled'));
    document.dispatchEvent(new Event('visibilitychange'));
    await settle();

    expect(regrant).not.toHaveBeenCalled();
    expect(onError).not.toHaveBeenCalled();
    expect(loads).toEqual([]);
  });
});
