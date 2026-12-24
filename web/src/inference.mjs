import * as ort from './vendor/ort.wasm.min.mjs';
import {Assembler} from './dsp.mjs';

ort.env.wasm.numThreads = 1;
ort.env.wasm.proxy = false;
ort.env.wasm.wasmPaths = new URL('./vendor/', import.meta.url).href;
let model;
let assembler;
let state;
let audio;
let pending = [];

async function processFrames() {
  const results = [];
  for (const [frame, valid] of pending) {
    const started = performance.now();
    audio.set(frame, 64);
    const input = new ort.Tensor('float32', audio, [1, 576]);
    const recurrent = new ort.Tensor('float32', state, [2, 1, 128]);
    const {output, stateN} = await model.run({input, state: recurrent});
    const p = output.data[0];
    state.set(stateN.data);
    output.dispose();
    stateN.dispose();
    input.dispose();
    recurrent.dispose();
    if (!Number.isFinite(p) || p < 0 || p > 1) throw new Error('Xác suất không hợp lệ.');
    audio.set(frame.subarray(448), 0);
    let min = 0;
    let max = 0;
    for (let i = 0; i < valid; i++) {
      min = Math.min(min, frame[i]);
      max = Math.max(max, frame[i]);
    }
    results.push({p, valid, min, max, ms: performance.now() - started});
  }
  pending = [];
  return results;
}

let queue = Promise.resolve();
self.onmessage = ({data}) => {
  queue = queue.then(async () => {
    const {type, rate, samples, id} = data;
    if (type === 'init') {
      let metrics;
      if (!model) {
        const start = performance.now();
        const response = await fetch(new URL('./silero.onnx', import.meta.url));
        if (!response.ok) throw new Error('Không tải được mô hình.');
        const bytes = await response.arrayBuffer();
        model = await ort.InferenceSession.create(bytes, {executionProviders: ['wasm']});
        metrics = {load: performance.now() - start, bytes: bytes.byteLength};
      }
      state = new Float32Array(256);
      audio = new Float32Array(576);
      pending = [];
      assembler = new Assembler(rate, (frame, valid) => pending.push([frame, valid]));
      self.postMessage({id, metrics});
      return;
    }
    if (type === 'samples') assembler.accept(samples);
    if (type === 'finish') assembler.finish();
    self.postMessage({id, frames: await processFrames()});
  }).catch(error => {
    console.warn(error);
    self.postMessage({id: data.id, error: error.constructor === Error ? error.message
      : 'Không chạy được mô hình. Hãy kiểm tra mạng rồi tải lại trang.'});
  });
};

