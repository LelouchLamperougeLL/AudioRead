import type { GnpClip, MarkedSection, SentenceRun, StalignTimeline } from './types';

/** A pause in narration up to this long still belongs to the previous sentence. */
const GAP_TOLERANCE_SEC = 2.5;

/**
 * Builds a per-audio-file timeline of sentence runs from `.gnp` clips, with
 * paragraph starts taken from the marked sections (keyed by href).
 */
export function buildTimeline(
  clips: GnpClip[],
  sections: Map<string, MarkedSection>,
): StalignTimeline {
  const blockLookup = new Map<string, Map<string, number>>();
  for (const [href, section] of sections) {
    blockLookup.set(href, new Map(section.sentences.map((s) => [s.id, s.block])));
  }

  // Clips grouped by audio file, in first-appearance order, sorted by begin.
  const byAudio = new Map<string, GnpClip[]>();
  for (const clip of clips) {
    const list = byAudio.get(clip.audio);
    if (list) list.push(clip);
    else byAudio.set(clip.audio, [clip]);
  }

  const runsByAudio = new Map<string, SentenceRun[]>();
  const runsByHref = new Map<string, SentenceRun[]>();
  for (const [audio, list] of byAudio) {
    const sorted = [...list].sort((a, b) => a.begin - b.begin);
    const runs: SentenceRun[] = [];
    for (const clip of sorted) {
      const prev = runs[runs.length - 1];
      if (prev && prev.href === clip.href && prev.id === clip.id) {
        prev.end = Math.max(prev.end, clip.end);
        if (clip.matched) {
          if (prev.matched) {
            prev.textBegin = Math.min(prev.textBegin, clip.begin);
            prev.textEnd = Math.max(prev.textEnd, clip.end);
          } else {
            prev.matched = true;
            prev.textBegin = clip.begin;
            prev.textEnd = clip.end;
          }
        } else if (!prev.matched) {
          // No matched clip: the whole span stands in for the text.
          prev.textEnd = prev.end;
        }
        continue;
      }
      const block = blockLookup.get(clip.href)?.get(clip.id) ?? -1;
      runs.push({
        id: clip.id,
        href: clip.href,
        audio,
        begin: clip.begin,
        end: clip.end,
        matched: clip.matched,
        textBegin: clip.begin,
        textEnd: clip.end,
        block,
        paragraphBegin: clip.begin,
      });
    }

    // Runs never overlap within one audio file.
    for (let i = 0; i + 1 < runs.length; i++) {
      const run = runs[i]!;
      const next = runs[i + 1]!;
      if (run.end > next.begin) {
        run.end = next.begin;
        run.textBegin = Math.min(run.textBegin, run.end);
        run.textEnd = Math.min(run.textEnd, run.end);
      }
    }

    // A paragraph is a stretch of consecutive runs of one href and block; it
    // starts where the text of its first run starts.
    for (let i = 0; i < runs.length; i++) {
      const run = runs[i]!;
      const prev = i > 0 ? runs[i - 1]! : null;
      run.paragraphBegin =
        prev && run.block >= 0 && prev.block === run.block && prev.href === run.href
          ? prev.paragraphBegin
          : run.textBegin;
    }

    runsByAudio.set(audio, runs);
    for (const run of runs) {
      const list = runsByHref.get(run.href);
      if (list) list.push(run);
      else runsByHref.set(run.href, [run]);
    }
  }

  const sentenceAt = (audio: string, t: number): SentenceRun | null => {
    const runs = runsByAudio.get(audio);
    if (!runs?.length || !Number.isFinite(t)) return null;
    // Last run with begin <= t.
    let lo = 0;
    let hi = runs.length - 1;
    let found = -1;
    while (lo <= hi) {
      const mid = (lo + hi) >> 1;
      if (runs[mid]!.begin <= t) {
        found = mid;
        lo = mid + 1;
      } else {
        hi = mid - 1;
      }
    }
    if (found < 0) return null;
    const run = runs[found]!;
    return t < run.end || t - run.end <= GAP_TOLERANCE_SEC ? run : null;
  };

  return {
    sentenceAt,
    sentenceStart: (audio, t) => sentenceAt(audio, t)?.textBegin ?? null,
    paragraphStart: (audio, t) => sentenceAt(audio, t)?.paragraphBegin ?? null,
    runs: (href) => runsByHref.get(href) ?? [],
  };
}
