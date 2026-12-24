export const RATE = 16000;
export const FRAME = 512;

export class Detector {
  constructor(start = .5, end = .35, hold = 10) {
    this.start = Math.fround(start);
    this.end = Math.fround(end);
    this.hold = hold;
    this.speaking = false;
    this.count = 0;
  }
  feed(value) {
    const p = Math.fround(value);
    const qualifies = this.speaking ? p < this.end : p >= this.start;
    this.count = qualifies ? this.count + 1 : 0;
    if (this.count < (this.speaking ? this.hold : 3)) return null;
    this.count = 0;
    this.speaking = !this.speaking;
    return this.speaking ? 'SPEECH_START' : 'SPEECH_END';
  }
}

export class Assembler {
  constructor(rate, emit) {
    if (!Number.isInteger(rate) || rate < RATE) throw new Error('Cần tần số lấy mẫu từ 16 kHz.');
    this.rate = this.remaining = rate;
    this.emit = emit;
    this.frame = new Float32Array(FRAME);
    this.used = 0;
    if (rate === RATE) return;
    const half = Math.ceil(rate * 3 / 2000);
    const taps = 2 * half + 2;
    const cutoff = 7000 / rate;
    this.phases = rate % RATE ? 160 : 1;
    this.coefficients = Array.from({length: this.phases + 1}, (_, phase) => {
      const weights = Float64Array.from({length: taps}, (_, tap) => {
        const x = tap - half - phase / this.phases;
        if (Math.abs(x) > half) return 0;
        const angle = Math.PI * x / half;
        const window = .42 + .5 * Math.cos(angle) + .08 * Math.cos(2 * angle);
        return window * (x === 0 ? 2 * cutoff : Math.sin(2 * Math.PI * cutoff * x) / (Math.PI * x));
      });
      const sum = weights.reduce((a, b) => a + b, 0);
      return weights.map(weight => weight / sum);
    });
    this.size = taps + Math.floor(rate / RATE);
    this.history = new Int16Array(this.size * 2);
    this.head = 0;
  }
  accept(samples) {
    for (const sample of samples) {
      const pcm = Math.max(-32768, Math.min(32767, Math.round(sample * 32768)));
      if (this.history) this.filter(pcm);
      else this.put(pcm / 32768);
    }
  }
  filter(pcm) {
    this.head = (this.head || this.size) - 1;
    this.history[this.head] = this.history[this.head + this.size] = pcm;
    this.remaining -= RATE;
    if (this.remaining > 0) return;
    const carry = -this.remaining;
    const lag = this.rate - RATE + carry;
    this.remaining = this.rate - carry;
    const start = this.head + Math.floor(lag / RATE);
    const scaled = (lag % RATE) * this.phases;
    const phase = Math.floor(scaled / RATE);
    const fraction = (scaled % RATE) / RATE;
    const first = this.convolve(phase, start);
    const value = fraction ? first + (this.convolve(phase + 1, start) - first) * fraction : first;
    this.put(Math.max(-1, Math.min(1, value / 32768)));
  }
  convolve(phase, start) {
    const taps = this.coefficients[phase];
    let sum = 0;
    for (let i = 0; i < taps.length; i++) sum += taps[i] * this.history[start + i];
    return sum;
  }
  put(sample) {
    this.frame[this.used++] = sample;
    if (this.used === FRAME) this.flush();
  }
  flush() {
    this.emit(this.frame, this.used);
    this.frame = new Float32Array(FRAME);
    this.used = 0;
  }
  finish() {
    if (this.remaining !== this.rate) {
      while (this.remaining > RATE) this.filter(0);
      this.filter(0);
    }
    if (this.used) this.flush();
  }
}

// Gain that brings quiet speech to a comfortable listening level. Never attenuates.
export function playbackGain(frames) {
  const peaks = frames.filter(frame => frame.p >= .5)
    .map(frame => Math.max(-frame.min, frame.max)).sort((a, b) => a - b);
  const level = peaks[Math.floor(peaks.length * .9)];
  return level ? Math.max(1, Math.min(30, .7 / level)) : 1;
}

// hold: silent frames that end a segment. pad: frames of audio kept on both sides.
export function timeline(frames, start, end, {hold = 10, pad = 0} = {}) {
  const detector = new Detector(start, end, hold);
  const segments = [];
  const events = [];
  let samples = 0;
  let onset = 0;
  for (const [index, frame] of frames.entries()) {
    const event = detector.feed(frame.p);
    samples += frame.valid;
    if (!event) continue;
    events.push({frame: index, event});
    if (detector.speaking) onset = Math.max(0, (index - 2) * FRAME);
    else segments.push([onset / RATE, (index + 1 - hold) * FRAME / RATE]);
  }
  const duration = samples / RATE;
  if (detector.speaking) segments.push([onset / RATE, duration]);
  return {events, segments: widen(segments, pad * FRAME / RATE, duration), duration, speaking: detector.speaking};
}

function widen(segments, padding, duration) {
  if (!padding) return segments;
  const result = [];
  for (const [a, b] of segments) {
    const start = Math.max(0, a - padding);
    const end = Math.min(duration, b + padding);
    const previous = result.at(-1);
    if (previous && start <= previous[1]) previous[1] = end;
    else result.push([start, end]);
  }
  return result;
}
