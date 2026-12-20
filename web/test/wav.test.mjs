import assert from 'node:assert/strict';
import {test} from 'node:test';
import {encodeWav} from '../src/exports.mjs';
import {openWav} from '../src/wav.mjs';

test('analysis mixes stereo in bounded blocks while playback and cuts retain channels', async () => {
  const interleaved = new Int16Array([12000, -12000, 8000, -8000, 3000, -3000]);
  const input = encodeWav({pcm: new Blob([interleaved]), rate: 16000, channels: 2, length: 3});
  const audio = await openWav(input);
  assert.deepEqual(await audio.block(1, 2), new Float32Array(2));
  assert.deepEqual(await audio.original.arrayBuffer(), await input.arrayBuffer());
  const cut = await openWav(encodeWav(audio, [[1 / 16000, 3 / 16000]]));
  assert.equal(cut.channels, 2);
  assert.deepEqual(new Int16Array(await cut.pcm.arrayBuffer()), interleaved.slice(2));
});

test('rejects oversized input and overlong PCM before reading any sample', async () => {
  const noRead = {size: 60 * 1024 * 1024 + 1, slice() { assert.fail('read oversized input'); }};
  await assert.rejects(openWav(noRead), /60 MiB/);
  const length = 16000 * 900 + 1;
  const raw = encodeWav({pcm: new Blob([new Uint8Array(length * 2)]), rate: 16000, channels: 1, length});
  await assert.rejects(openWav({
    size: raw.size,
    slice(start, end) {
      assert.ok(end <= 44, 'read PCM before checking duration');
      return raw.slice(start, end);
    }
  }), /15 phút/);
  await assert.rejects(openWav(raw.slice(0, 100)), /WAV PCM/);
});
