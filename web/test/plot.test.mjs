import assert from 'node:assert/strict';
import {test} from 'node:test';
import {timeline} from '../src/dsp.mjs';
import {draw} from '../src/plot.mjs';

test('a three-frame speech peak stays visible in a 15-minute file', t => {
  globalThis.devicePixelRatio = 1;
  t.after(() => { delete globalThis.devicePixelRatio; });
  const frames = Array.from({length: 28125}, (_, i) => ({
    p: i >= 1001 && i <= 1003 ? .9 : .1, valid: 512, min: 0, max: 0
  }));
  const result = timeline(frames, .5, .35);
  assert.equal(result.duration, 900);
  assert.equal(result.segments.length, 1);
  let points;
  let probability;
  let dash;
  const thresholds = [];
  const ctx = {
    setTransform() {}, clearRect() {}, fillText() {}, moveTo() {},
    save() {}, rect() {}, clip() {}, fillRect() {}, restore() {},
    setLineDash(pattern) { dash = pattern; },
    beginPath() { points = []; },
    lineTo(x, y) { points.push([x, y]); },
    stroke() {
      if (this.strokeStyle === '#83eac4') probability = points;
      if (['#9bc6ff', '#ffc294'].includes(this.strokeStyle)) {
        thresholds.push([dash, this.lineDashOffset, points[0][1]]);
      }
    }
  };
  draw({clientWidth: 350, clientHeight: 200, getContext: () => ctx}, frames, result, .5, .35, false);
  const [start, end] = result.segments[0].map(time => 32 + 304 * time / 900);
  assert.ok(probability.some(([x, y]) => x >= start && x < end && y < 95),
    'The trace must cross the start threshold inside the highlighted speech segment');
  thresholds.length = 0;
  draw({clientWidth: 350, clientHeight: 200, getContext: () => ctx}, frames, result, 1, 1, false);
  assert.deepEqual(thresholds, [[[6, 6], 0, 16], [[6, 6], 6, 16]]);
});
