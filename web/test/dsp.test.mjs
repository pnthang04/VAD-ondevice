import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {test} from 'node:test';
import {Assembler, timeline} from '../src/dsp.mjs';
import {encodeWav, pcmBlock, subtitles} from '../src/exports.mjs';

test('float32 boundary vector and event positions', () => {
  const vector = JSON.parse(readFileSync(new URL('../../testvectors/hysteresis/float32_boundaries.json', import.meta.url)));
  const frames = vector.probabilities.map(p => ({p, valid: 512}));
  assert.deepEqual(timeline(frames, .5, .35).events, vector.events);
});

test('EOF closes a segment without emitting an end event', () => {
  const frames = [{p: 1, valid: 512}, {p: 1, valid: 512}, {p: 1, valid: 23}];
  const result = timeline(frames, .5, .35);
  assert.deepEqual(result.events, [{frame: 2, event: 'SPEECH_START'}]);
  assert.deepEqual(result.segments, [[0, 1047 / 16000]]);
});

function resample(input, rate, chunk) {
  const output = [];
  const assembler = new Assembler(rate, (frame, valid) => output.push(...frame.subarray(0, valid)));
  for (let offset = 0; offset < input.length; offset += chunk) assembler.accept(input.subarray(offset, offset + chunk));
  assembler.finish();
  return output;
}
for (const rate of [16000, 44100, 48000, 96000]) {
  test('frame timing and partition invariance at ' + rate, () => {
    const input = Float32Array.from({length: 10117}, (_, i) => Math.sin(i / 13) * .8);
    const output = resample(input, rate, 173);
    assert.equal(output.length, Math.ceil(input.length * 16000 / rate));
    assert.deepEqual(output, resample(input, rate, input.length));
    assert.deepEqual(resample(new Float32Array(), rate, 1), []);
  });
}
test('FIR passband and anti-alias rejection', () => {
  function rms(hz) {
    const input = Float32Array.from({length: 48000}, (_, i) => .8 * Math.sin(2 * Math.PI * hz * i / 48000));
    const output = resample(input, 48000, 2048).slice(150, -150);
    return Math.sqrt(output.reduce((sum, value) => sum + value ** 2, 0) / output.length);
  }
  assert.ok(rms(1000) > .55);
  assert.ok(rms(12000) / rms(1000) < .002);
});
test('WAV cut preserves samples and SRT uses millisecond boundaries', async () => {
  const source = {pcm: pcmBlock(new Float32Array([0, .5, -1, 0])), rate: 16000, channels: 1, length: 4};
  const wav = new DataView(await encodeWav(source, [[1 / 16000, 3 / 16000]]).arrayBuffer());
  assert.equal(wav.getUint32(40, true), 4);
  assert.equal(wav.getInt16(44, true), 16384);
  assert.equal(wav.getInt16(46, true), -32768);
  assert.match(subtitles([[.123, 60.5]]), /00:00:00,123 --> 00:01:00,500/);
});

