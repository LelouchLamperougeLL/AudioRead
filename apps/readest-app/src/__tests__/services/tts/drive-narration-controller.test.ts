import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest';

import { readMarkedSection } from '@/services/stalign/markedEpub';
import { buildTimeline } from '@/services/stalign/timeline';
import type { GnpClip } from '@/services/stalign/types';
import { TTSController } from '@/services/tts/TTSController';
import type { TTSClient, TTSMessageEvent } from '@/services/tts/TTSClient';
import { clearDriveSyncRegistry, setDriveSync } from '@/services/tts/driveNarration';
import { MEDIA_OVERLAY_VOICE_ID } from '@/services/tts/mediaOverlay';
import type { PairedAudiobook, PairedAudiobookDriveSource } from '@/types/book';
import type { AppService } from '@/types/system';
import type { FoliateView } from '@/types/view';

// Narration-source selection for a Drive copy. Synthesis clients are fakes, as
// in media-overlay-controller.test.ts; the narration client is the real one.
const makeMockClient = (name: string, mediaClock: boolean): TTSClient => ({
  name,
  initialized: true,
  init: vi.fn().mockResolvedValue(true),
  shutdown: vi.fn().mockResolvedValue(undefined),
  speak: vi.fn().mockImplementation(async function* (): AsyncIterable<TTSMessageEvent> {
    yield { code: 'end', message: 'done' };
  }),
  pause: vi.fn().mockResolvedValue(true),
  resume: vi.fn().mockResolvedValue(true),
  stop: vi.fn().mockResolvedValue(undefined),
  setPrimaryLang: vi.fn(),
  setRate: vi.fn().mockResolvedValue(undefined),
  setPitch: vi.fn().mockResolvedValue(undefined),
  setVoice: vi.fn().mockResolvedValue(undefined),
  getAllVoices: vi.fn().mockResolvedValue([]),
  getVoices: vi.fn().mockResolvedValue([{ id: name, name, voices: [] }]),
  getGranularities: vi.fn().mockReturnValue(['sentence']),
  getCapabilities: vi.fn().mockReturnValue({
    wordBoundaries: false,
    mediaClock,
    gapControl: false,
    liveRateChange: false,
  }),
  getVoiceId: vi.fn().mockReturnValue(name),
  getSpeakingLang: vi.fn().mockReturnValue('en'),
});

vi.mock('@/services/tts/WebSpeechClient', () => ({
  WebSpeechClient: vi.fn().mockImplementation(function (this: Record<string, unknown>) {
    Object.assign(this, makeMockClient('web-speech', false));
  }),
}));
vi.mock('@/services/tts/EdgeTTSClient', () => ({
  DEFAULT_SENTENCE_GAP_SEC: 0.15,
  EdgeTTSClient: vi.fn().mockImplementation(function (this: Record<string, unknown>) {
    Object.assign(this, makeMockClient('edge-tts', true));
  }),
}));
vi.mock('@/services/tts/NativeTTSClient', () => ({
  NativeTTSClient: vi.fn().mockImplementation(function (this: Record<string, unknown>) {
    Object.assign(this, makeMockClient('native-tts', false));
  }),
}));
vi.mock('@/services/tts/TTSUtils', () => ({
  TTSUtils: {
    getPreferredClient: vi.fn().mockReturnValue('edge-tts'),
    setPreferredClient: vi.fn(),
    setPreferredVoice: vi.fn(),
    getPreferredVoice: vi.fn().mockReturnValue(null),
  },
}));
vi.mock('foliate-js/overlayer.js', () => ({ Overlayer: { highlight: 'highlightFn' } }));
vi.mock('foliate-js/text-walker.js', () => ({ textWalker: vi.fn() }));
vi.mock('foliate-js/tts.js', () => ({
  TTS: vi.fn().mockImplementation(function (this: Record<string, unknown>) {
    Object.assign(this, {
      start: vi.fn().mockReturnValue('<speak>text-source</speak>'),
      resume: vi.fn().mockReturnValue('<speak>text-source</speak>'),
      next: vi.fn().mockReturnValue(undefined),
      prev: vi.fn().mockReturnValue(undefined),
      from: vi.fn().mockReturnValue('<speak>text-source</speak>'),
      setMark: vi.fn(),
      getLastRange: vi.fn(),
      doc: null,
    });
  }),
  getSentences: vi.fn().mockImplementation(function* () {}),
}));

const drive = vi.hoisted(() => ({
  loadDriveSync: vi.fn(async (_folderId: string, _editionKey: string) => true),
  startNarrationRegrantTimer: vi.fn(() => () => {}),
  driveNarrationUrl: vi.fn(
    async (_folderId: string, _editionKey: string, _href: string) =>
      'http://127.0.0.1:1/proxy/audio',
  ),
}));
vi.mock('@/services/driveLibrary/narration', () => drive);

// Synthetic text only.
const HREF = 'OEBPS/Text/c1.xhtml';
const MARKED =
  '<html xmlns="http://www.w3.org/1999/xhtml"><body><p><span id="c1.xhtml-s1">Alpha one.</span> <span id="c1.xhtml-s2">Beta two.</span></p></body></html>';
const clipsFor = (audio: string, offset: number): GnpClip[] => [
  { href: HREF, id: 'c1.xhtml-s1', audio, begin: offset, end: offset + 2, matched: true },
  { href: HREF, id: 'c1.xhtml-s2', audio, begin: offset + 2, end: offset + 4, matched: true },
];
const loadSync = (editionKey: string) => {
  const marked = readMarkedSection(HREF, MARKED);
  const clips = clipsFor(`Story [${editionKey}].m4b`, editionKey === 'A' ? 0 : 100);
  setDriveSync('F', editionKey, {
    timeline: buildTimeline(clips, new Map([[HREF, marked]])),
    sections: new Map([[HREF, marked]]),
    hrefs: [HREF],
  });
};

const makeDoc = (html: string) =>
  new DOMParser().parseFromString(
    `<!DOCTYPE html><html lang="en"><body>${html}</body></html>`,
    'text/html',
  );

const makeView = (overlay = false) => {
  const docs = [makeDoc('<p>Front.</p>'), makeDoc('<p>Alpha one. Beta two.</p>')];
  return {
    book: {
      toc: [],
      sections: [
        { id: 'OEBPS/Text/front.xhtml', createDocument: vi.fn().mockResolvedValue(docs[0]) },
        {
          id: HREF,
          createDocument: vi.fn().mockResolvedValue(docs[1]),
          mediaOverlay: overlay ? { href: 'OEBPS/ch.smil', id: 'smil1' } : null,
        },
      ],
      media: { narrator: 'Jane Reader' },
      loadText: vi.fn(async () => '<smil xmlns="http://www.w3.org/ns/SMIL"><body></body></smil>'),
      loadBlob: vi.fn(async () => new Blob([new Uint8Array(4)])),
      splitTOCHref: (href: string) => href.split('#'),
    },
    renderer: { getContents: () => [], primaryIndex: 0 },
    language: { isCJK: false, canonical: 'en' },
    getCFI: vi.fn().mockReturnValue('epubcfi(/6/2!/4/2)'),
    resolveCFI: vi.fn().mockReturnValue({ anchor: () => null }),
    tts: null,
  } as unknown as FoliateView;
};

const drivePairing = (
  narrators: PairedAudiobookDriveSource['narrators'],
  editionKey = narrators[0]!.editionKey,
): PairedAudiobook => ({
  version: 1,
  narrator: narrators.find((n) => n.editionKey === editionKey)?.narrator,
  files: [],
  chapters: [],
  mappings: [],
  createdAt: 0,
  source: { kind: 'gdrive', folderId: 'F', epubKey: 'E', editionKey, narrators },
});

const appService = {} as AppService;

beforeEach(() => {
  vi.spyOn(console, 'log').mockImplementation(() => {});
  vi.spyOn(console, 'warn').mockImplementation(() => {});
  vi.stubGlobal(
    'Audio',
    class {
      addEventListener() {}
      removeEventListener() {}
      pause() {}
      async play() {}
    },
  );
  drive.loadDriveSync.mockImplementation(async (_folderId: string, editionKey: string) => {
    loadSync(editionKey);
    return true;
  });
});

afterEach(() => {
  clearDriveSyncRegistry();
  vi.clearAllMocks();
});

describe('Drive narration source selection', () => {
  test('a Drive copy with sync narrates through a gdrive source with sentence highlight', async () => {
    const controller = new TTSController(appService, makeView());
    controller.pairedAudiobook = drivePairing([{ editionKey: 'A', narrator: 'Ann', synced: true }]);
    const attachSource = vi.spyOn(controller.ttsMediaOverlayClient, 'attachSource');
    await controller.init();

    expect(drive.loadDriveSync).toHaveBeenCalledWith('F', 'A');
    expect(controller.narrationAvailable).toBe(true);
    expect(controller.narrationActive).toBe(true);
    const source = attachSource.mock.calls.at(-1)?.[0];
    expect(source).toMatchObject({ narrator: 'Ann', textHighlight: true });
    await expect(source!.loadBlob('x')).rejects.toThrow('Drive audio streams only');
    expect(await source!.resolveUrl!('Story [A].m4b')).toBe('http://127.0.0.1:1/proxy/audio');
    expect(await source!.resolvePath!('Story [A].m4b')).toBe('http://127.0.0.1:1/proxy/audio');
    expect(drive.driveNarrationUrl).toHaveBeenCalledWith('F', 'A', 'Story [A].m4b');
    expect(drive.startNarrationRegrantTimer).toHaveBeenCalled();
    expect(controller.ttsMediaOverlayClient.getCapabilities().textHighlight).toBe(true);
  });

  test('a Drive copy without sync stays on TTS', async () => {
    const controller = new TTSController(appService, makeView());
    controller.pairedAudiobook = drivePairing([
      { editionKey: 'A', narrator: 'Ann', synced: false },
    ]);
    await controller.init();

    expect(drive.loadDriveSync).not.toHaveBeenCalled();
    expect(controller.narrationAvailable).toBe(false);
    expect(controller.ttsClient).toBe(controller.ttsEdgeClient);
  });

  test('a sync load failure leaves the controller on TTS', async () => {
    drive.loadDriveSync.mockResolvedValue(false);
    const controller = new TTSController(appService, makeView());
    controller.pairedAudiobook = drivePairing([{ editionKey: 'A', narrator: 'Ann', synced: true }]);
    await controller.init();

    expect(controller.narrationAvailable).toBe(false);
    expect(controller.ttsClient).toBe(controller.ttsEdgeClient);
  });

  test('an EPUB with media overlays and no pairing attaches the book', async () => {
    const controller = new TTSController(appService, makeView(true));
    const attachBook = vi.spyOn(controller.ttsMediaOverlayClient, 'attachBook');
    await controller.init();

    expect(attachBook).toHaveBeenCalled();
    expect(controller.narrationAvailable).toBe(true);
  });

  test('nothing to narrate keeps the controller on TTS', async () => {
    const controller = new TTSController(appService, makeView());
    await controller.init();

    expect(controller.narrationAvailable).toBe(false);
    expect(controller.narrationActive).toBe(false);
    expect(controller.ttsClient).toBe(controller.ttsEdgeClient);
  });
});

describe('Drive narrator voices', () => {
  const narrators = [
    { editionKey: 'A', narrator: 'Ann', synced: true },
    { editionKey: 'B', narrator: 'Bob꞉ Reader', synced: true },
  ];

  test('one voice per narrator, the current one selected', async () => {
    const controller = new TTSController(appService, makeView());
    controller.pairedAudiobook = drivePairing(narrators);
    await controller.init();

    const groups = await controller.getVoices('en');
    expect(groups[0]!.voices.map((voice) => [voice.id, voice.name])).toEqual([
      [`${MEDIA_OVERLAY_VOICE_ID}:A`, 'Ann'],
      [`${MEDIA_OVERLAY_VOICE_ID}:B`, 'Bob: Reader'],
    ]);
    expect(controller.ttsMediaOverlayClient.getVoiceId()).toBe(`${MEDIA_OVERLAY_VOICE_ID}:A`);
  });

  test('picking another narrator switches the edition and keeps narrating', async () => {
    const controller = new TTSController(appService, makeView());
    controller.pairedAudiobook = drivePairing(narrators);
    await controller.init();
    await controller.initViewTTS(1);

    await controller.setVoice(`${MEDIA_OVERLAY_VOICE_ID}:B`, 'en');

    expect(drive.loadDriveSync).toHaveBeenLastCalledWith('F', 'B');
    expect(controller.pairedAudiobook?.source).toMatchObject({ kind: 'gdrive', editionKey: 'B' });
    expect(controller.pairedAudiobook?.narrator).toBe('Bob꞉ Reader');
    expect(controller.narrationActive).toBe(true);
    expect(controller.ttsMediaOverlayClient.getVoiceId()).toBe(`${MEDIA_OVERLAY_VOICE_ID}:B`);
  });

  test('a session opted out of narration loads the sync data when a narrator is picked', async () => {
    const controller = new TTSController(appService, makeView());
    controller.pairedAudiobook = drivePairing(narrators);
    controller.useNarration = false;
    await controller.init();
    await controller.initViewTTS(1);
    expect(drive.loadDriveSync).not.toHaveBeenCalled();

    await controller.setVoice(`${MEDIA_OVERLAY_VOICE_ID}:A`, 'en');

    expect(drive.loadDriveSync).toHaveBeenCalledWith('F', 'A');
    expect(controller.narrationActive).toBe(true);
    expect(controller.view.tts?.start()).toContain('<mark name="0"/>');
  });

  test('picking a synthetic voice turns narration off', async () => {
    const controller = new TTSController(appService, makeView());
    controller.pairedAudiobook = drivePairing(narrators);
    await controller.init();
    await controller.setVoice('edge-voice', 'en');

    expect(controller.narrationActive).toBe(false);
    expect(controller.useNarration).toBe(false);
  });
});
