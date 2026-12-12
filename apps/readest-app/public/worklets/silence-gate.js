// Silence detector for Skip Silence. Pass-through is not needed: it reports when the input has been quiet for
// minSilenceSec ('silence') and when sound returns ('sound'). It never writes its outputs, so they stay zero.
// Plain JS with no imports: it runs in the AudioWorkletGlobalScope.

class SilenceGateProcessor extends AudioWorkletProcessor {
  constructor(options) {
    super();
    const p = (options && options.processorOptions) || {};
    this.thresholdDb = typeof p.thresholdDb === 'number' ? p.thresholdDb : -45;
    this.minSilenceSec = typeof p.minSilenceSec === 'number' ? p.minSilenceSec : 0.35;
    this.skipping = false;
    this.quietSec = 0;
    this.port.onmessage = (e) => {
      const m = e && e.data;
      if (!m || typeof m !== 'object') return;
      if (typeof m.thresholdDb === 'number') this.thresholdDb = m.thresholdDb;
      if (typeof m.minSilenceSec === 'number') this.minSilenceSec = m.minSilenceSec;
      if (m.reset) {
        this.skipping = false;
        this.quietSec = 0;
      }
    };
  }

  process(inputs) {
    const ch = inputs[0];
    if (!ch || ch.length === 0) return true;

    let sum = 0;
    let count = 0;
    let frames = 0;
    for (let c = 0; c < ch.length; c++) {
      const data = ch[c];
      frames = data.length;
      for (let i = 0; i < data.length; i++) {
        const v = data[i];
        sum += v * v;
      }
      count += data.length;
    }
    if (count === 0) return true;

    const ms = sum / count;
    const levelDb = ms > 0 ? 10 * Math.log10(ms) : -Infinity;

    if (levelDb >= this.thresholdDb) {
      if (this.skipping) this.port.postMessage({ type: 'sound', time: currentTime });
      this.skipping = false;
      this.quietSec = 0;
    } else {
      this.quietSec += frames / sampleRate;
      if (!this.skipping && this.quietSec >= this.minSilenceSec) {
        this.skipping = true;
        this.port.postMessage({ type: 'silence', time: currentTime });
      }
    }
    return true;
  }
}

registerProcessor('silence-gate', SilenceGateProcessor);
