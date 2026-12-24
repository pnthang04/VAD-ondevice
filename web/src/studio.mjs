import {timeline} from './dsp.mjs';
import {draw} from './plot.mjs';
import {encodeWav, pcmBlock, subtitles} from './exports.mjs';

import {openWav} from './wav.mjs';

const $ = id => document.getElementById(id);
const decimal = (value, digits = 2) => value.toLocaleString('vi', {minimumFractionDigits: digits, maximumFractionDigits: digits});
const seconds = value => decimal(value) + ' s';
const milliseconds = value => decimal(value) + ' ms';
const FRAME_MS = 32;
const settings = () => ({
  start: Number($('start').value),
  end: Number($('end').value),
  holdMs: Number($('hold').value),
  paddingMs: Number($('pad').value)
});
const Audio = window.AudioContext || window.webkitAudioContext;
const player = $('player');
let worker;
let requestId = 0;
const requests = new Map();
let job;
let mode = 'live';
let frames = [];
let source;
let origin;
let rate = 16000;
let result;
let metrics;
let url;
let segmentsKey;
let segmentPage = 0;
let paintPending = false;
let lastPaint = 0;

function terminate(error) {
  worker?.terminate();
  worker = null;
  metrics = null;
  for (const {reject, timer} of requests.values()) {
    clearTimeout(timer);
    reject(error);
  }
  requests.clear();
}
function ask(type, data = {}, transfer = []) {
  if (!worker) {
    const active = new Worker(new URL('./inference.mjs', import.meta.url), {type: 'module'});
    worker = active;
    active.onmessage = ({data: reply}) => {
      const request = requests.get(reply.id);
      if (!request) return;
      requests.delete(reply.id);
      clearTimeout(request.timer);
      if (reply.error) request.reject(new Error(reply.error));
      else request.resolve(reply);
    };
    active.onerror = () => {
      if (worker === active) terminate(new Error('Không khởi tạo được bộ suy luận.'));
    };
    active.onmessageerror = () => {
      if (worker === active) terminate(new Error('Không đọc được phản hồi từ bộ suy luận.'));
    };
  }
  const id = ++requestId;
  return new Promise((resolve, reject) => {
    const timeout = {init: 15000, samples: 10000, finish: 5000}[type];
    const timer = setTimeout(() => terminate(new Error('Bộ suy luận không phản hồi đúng hạn.')), timeout);
    requests.set(id, {resolve, reject, timer});
    try {
      worker.postMessage({id, type, ...data}, transfer);
    } catch (error) {
      terminate(error);
    }
  });
}
function notice(message) {
  $('notice').textContent = message;
}
function clearPlayer() {
  player.pause();
  player.removeAttribute('src');
  player.load();
  player.hidden = true;
  if (url) URL.revokeObjectURL(url);
  url = null;
}
function begin(kind) {
  if (job) return null;
  clearPlayer();
  segmentPage = 0;
  frames = [];
  source = null;
  origin = null;
  job = {kind, chunks: [], waiting: 0, samples: 0};
  notice('Đang chuẩn bị…');
  render();
  return job;
}
async function initialize(current, sampleRate) {
  if (job !== current) return false;
  rate = sampleRate;
  const reply = await ask('init', {rate});
  if (job !== current) return false;
  metrics = reply.metrics || metrics;
  return true;
}
function append(reply) {
  for (const frame of reply.frames) frames.push(frame);
  if (mode === 'live' || performance.now() - lastPaint >= 125) schedulePaint();
}
function schedulePaint() {
  if (paintPending) return;
  paintPending = true;
  requestAnimationFrame(() => {
    paintPending = false;
    render();
  });
}
function cleanup(current) {
  current.abort?.abort();
  current.removeRoute?.();
  clearTimeout(current.timer);
  clearInterval(current.watchdog);
  current.stream?.getTracks().forEach(track => track.stop());
  current.node?.disconnect();
  current.context?.close().catch(() => {});
}
function fail(current, error) {
  if (job !== current) return;
  job = null;
  cleanup(current);
  terminate(error);
  source = null;
  frames = [];
  notice(error.message);
  render();
}
function complete(current, pcm) {
  if (job !== current) return;
  cleanup(current);
  job = null;
  source = pcm;
  origin = current.origin;
  mode = current.kind === 'record' ? 'file' : mode;
  notice('Đã phân tích xong.');
  render();
}
async function analyze(input, sampleName) {
  const current = begin('file');
  if (!current) return;
  current.origin = sampleName || input.name;
  const controller = new AbortController();
  current.abort = controller;
  current.timer = setTimeout(() => fail(current, new Error('Không mở được âm thanh đúng hạn.')), 15000);
  try {
    const file = sampleName ? await input(controller.signal) : input;
    if (job !== current) return;
    const audio = await openWav(file);
    if (job !== current) return;
    clearTimeout(current.timer);
    if (!(await initialize(current, audio.rate))) return;
    for (let offset = 0; offset < audio.length && job === current; offset += 8192) {
      const size = Math.min(8192, audio.length - offset);
      current.timer = setTimeout(() => fail(current, new Error('Không đọc được dữ liệu âm thanh đúng hạn.')), 15000);
      const block = await audio.block(offset, size);
      if (job !== current) return;
      clearTimeout(current.timer);
      const reply = await ask('samples', {samples: block}, [block.buffer]);
      if (job !== current) return;
      append(reply);
      notice('Đang phân tích… ' + Math.round(100 * (offset + size) / audio.length) + '%');
      if (sampleName && mode === 'live') await new Promise(resolve => setTimeout(resolve, size / rate * 1000));
    }
    if (job !== current) return;
    const reply = await ask('finish');
    if (job !== current) return;
    append(reply);
    complete(current, audio);
  } catch (error) {
    fail(current, error);
  }
}
function stopMic(current) {
  if (job !== current || current.stopping) return;
  if (!current.node) {
    fail(current, new Error('Đã hủy mở mic.'));
    return;
  }
  current.stopping = true;
  clearTimeout(current.timer);
  current.stream.getTracks().forEach(track => track.stop());
  current.timer = setTimeout(() => fail(current, new Error('Không nhận được dữ liệu cuối từ mic.')), 2000);
  try {
    current.node.port.postMessage('finish');
  } catch (error) {
    fail(current, error);
    return;
  }
  notice('Đang xử lý phần âm thanh cuối…');
}
async function capture(kind) {
  const current = begin(kind);
  if (!current) return;
  current.origin = kind === 'record' ? 'Bản ghi mic' : 'Mic trực tiếp';
  current.timer = setTimeout(() => fail(current, new Error('Mở mic hoặc khởi tạo bộ suy luận quá thời hạn.')), 20000);
  try {
    if (!navigator.mediaDevices?.getUserMedia || !Audio) throw new Error('Mic cần trình duyệt hỗ trợ và kết nối HTTPS.');
    const context = new Audio();
    current.context = context;
    await context.resume();
    if (job !== current) return;
    const stream = await navigator.mediaDevices.getUserMedia({
      audio: {channelCount: 1, echoCancellation: false, noiseSuppression: false, autoGainControl: false}
    });
    if (job !== current) {
      stream.getTracks().forEach(track => track.stop());
      return;
    }
    current.stream = stream;
    const interrupted = () => {
      if (job === current && !current.stopping) fail(current, new Error('Mic bị gián đoạn. Hãy kiểm tra thiết bị và thử lại.'));
    };
    for (const track of stream.getTracks()) {
      track.addEventListener('ended', interrupted);
      track.addEventListener('mute', interrupted);
    }
    async function routeChanged() {
      const id = stream.getAudioTracks()[0]?.getSettings().deviceId;
      if (!id) return;
      const devices = await navigator.mediaDevices.enumerateDevices().catch(() => null);
      if (devices?.some(device => device.kind === 'audioinput' && device.deviceId) &&
          !devices.some(device => device.deviceId === id)) interrupted();
    }
    navigator.mediaDevices.addEventListener('devicechange', routeChanged);
    current.removeRoute = () => navigator.mediaDevices.removeEventListener('devicechange', routeChanged);
    await context.audioWorklet.addModule(new URL('./capture.js', import.meta.url));
    if (!(await initialize(current, context.sampleRate))) return;
    const node = new AudioWorkletNode(context, 'studio-capture');
    current.node = node;
    const limit = (kind === 'record' ? 10 : 600) * rate;
    current.lastBlock = performance.now();
    current.watchdog = setInterval(() => {
      if (!current.stopping && performance.now() - current.lastBlock > 2000) interrupted();
    }, 250);
    node.onprocessorerror = interrupted;
    node.port.onmessage = async ({data}) => {
      if (job !== current) return;
      try {
        if (data === null) {
          if (current.finishing) return;
          current.finishing = true;
          clearTimeout(current.timer);
          const reply = await ask('finish');
          if (job !== current) return;
          append(reply);
          complete(current, {pcm: new Blob(current.chunks), rate, channels: 1, length: current.samples});
          return;
        }
        current.lastBlock = performance.now();
        if (current.waiting >= 24) throw new Error('Máy xử lý chậm hơn mic. Phiên thu đã dừng.');
        const block = data.subarray(0, Math.min(data.length, limit - current.samples));
        if (!block.length) return;
        current.samples += block.length;
        current.chunks.push(pcmBlock(block));
        current.waiting++;
        const outgoing = block.slice();
        const reply = ask('samples', {samples: outgoing}, [outgoing.buffer]);
        if (current.samples === limit) stopMic(current);
        const batch = await reply;
        if (job !== current) return;
        append(batch);
        current.waiting--;
      } catch (error) {
        fail(current, error);
      }
    };
    context.createMediaStreamSource(stream).connect(node).connect(context.destination);
    clearTimeout(current.timer);
    notice(kind === 'record' ? 'Đang ghi tối đa 10 giây…' : 'Đang nghe mic…');
    render();
  } catch (error) {
    fail(current, error.name === 'NotAllowedError' || error.name === 'SecurityError'
      ? new Error('Quyền mic bị từ chối. Bạn có thể chọn tệp hoặc dùng mẫu.')
      : error);
  }
}

function render() {
  lastPaint = performance.now();
  const {start, end, holdMs, paddingMs} = settings();
  $('start-value').value = decimal(start);
  $('end-value').value = decimal(end);
  $('hold-value').value = holdMs + ' ms';
  $('pad-value').value = paddingMs + ' ms';
  result = timeline(frames, start, end, {hold: holdMs / FRAME_MS, pad: paddingMs / FRAME_MS});
  const {duration, speaking, segments} = result;
  const last = frames.at(-1);
  const total = segments.reduce((sum, [a, b]) => sum + b - a, 0);
  $('state').textContent = source ? 'ĐÃ PHÂN TÍCH' : speaking && job ? 'ĐANG NÓI' : 'IM LẶNG';
  $('state').dataset.speaking = String(Boolean(speaking && job));
  $('probability').hidden = Boolean(source);
  $('probability').value = last ? (100 * last.p).toFixed(0) + '%' : '—';
  $('origin').textContent = job?.origin || origin || '';
  $('origin').hidden = !$('origin').textContent;
  $('duration').textContent = seconds(duration);
  $('speech').textContent = seconds(total);
  $('frame').textContent = last ? milliseconds(last.ms) : '—';
  $('load').textContent = metrics ? milliseconds(metrics.load) : '—';
  $('bytes').textContent = metrics ? decimal(metrics.bytes / 1048576) + ' MiB' : '—';
  const timings = frames.map(frame => frame.ms).sort((a, b) => a - b);
  const quantile = p => timings[Math.ceil(timings.length * p) - 1];
  $('percentiles').textContent = last ? milliseconds(quantile(.5)) + ' / ' + milliseconds(quantile(.95)) : '—';
  $('rtf').textContent = last ? decimal(timings.reduce((a, b) => a + b, 0) / (duration * 1000), 3) + '×' : '—';
  $('saved').textContent = source ? 'Tiết kiệm ' + seconds(duration - total) + ' trong ' + seconds(duration) : 'Phân tích âm thanh để nghe thử và xuất kết quả.';
  const ready = Boolean(source);
  $('original').disabled = !ready;
  $('json').disabled = $('srt').disabled = !ready;
  for (const id of ['cut', 'wav']) $(id).disabled = !ready || !segments.length;
  $('live').setAttribute('aria-pressed', String(mode === 'live'));
  $('file').setAttribute('aria-pressed', String(mode === 'file'));
  $('live-tools').hidden = mode !== 'live';
  $('file-tools').hidden = mode !== 'file';
  $('live').disabled = $('file').disabled = $('pick-button').disabled = Boolean(job);
  $('mic').disabled = Boolean(job && job.kind !== 'live');
  $('record').disabled = Boolean(job && job.kind !== 'record');
  $('mic').textContent = job?.kind === 'live' ? 'Dừng mic' : 'Bật mic';
  $('record').textContent = job?.kind === 'record' ? 'Dừng ghi' : 'Ghi 10 giây';
  $('cancel').hidden = job?.kind !== 'file';
  for (const button of document.querySelectorAll('[data-sample]')) button.disabled = Boolean(job);
  $('empty').hidden = Boolean(segments.length);
  $('empty').textContent = ready ? 'Không phát hiện đoạn nói với ngưỡng hiện tại.' : 'Các đoạn nói sẽ hiện ở đây.';
  const pageSize = 25;
  const pageCount = Math.max(1, Math.ceil(segments.length / pageSize));
  segmentPage = Math.min(segmentPage, pageCount - 1);
  $('segment-pages').hidden = pageCount === 1;
  $('segment-prev').disabled = segmentPage === 0;
  $('segment-next').disabled = segmentPage + 1 === pageCount;
  $('segment-page').textContent = (segmentPage + 1) + ' / ' + pageCount;
  const shown = segments.slice(segmentPage * pageSize, (segmentPage + 1) * pageSize);
  const key = JSON.stringify([ready, shown]);
  if (segmentsKey !== key) {
    segmentsKey = key;
    $('segments').replaceChildren(...shown.map(([a, b]) => {
      const button = document.createElement('button');
      button.textContent = seconds(a) + ' – ' + seconds(b);
      button.disabled = !ready;
      button.onclick = () => play([[a, b]]);
      return button;
    }));
  }
  draw($('plot'), frames, result, start, end, !ready && mode === 'live');
}

function wave(ranges) {
  return encodeWav(source, ranges);
}
function play(ranges) {
  clearPlayer();
  url = URL.createObjectURL(ranges ? wave(ranges) : source.original || wave());
  player.src = url;
  player.hidden = false;
  player.scrollIntoView({block: 'nearest'});
  player.play().catch(() => notice('Nhấn nút phát trên trình nghe.'));
}
function download(blob, name) {
  const link = document.createElement('a');
  link.href = URL.createObjectURL(blob);
  link.download = name;
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 30000);
}
$('original').onclick = () => play();
$('cut').onclick = () => play(result.segments);
$('wav').onclick = () => download(wave(result.segments), 'studio-cut.wav');
$('json').onclick = () => download(new Blob([JSON.stringify({
  thresholds: settings(),
  durationSeconds: result.duration,
  segments: result.segments.map(([start, end]) => ({start, end}))
}, null, 2)], {type: 'application/json'}), 'studio-segments.json');
$('srt').onclick = () => download(new Blob([subtitles(result.segments)], {type: 'text/plain'}), 'studio-segments.srt');
$('live').onclick = () => { mode = 'live'; render(); };
$('file').onclick = () => { mode = 'file'; render(); };
$('mic').onclick = () => job ? stopMic(job) : capture('live');
$('record').onclick = () => job ? stopMic(job) : capture('record');
$('cancel').onclick = () => {
  if (job?.kind === 'file') fail(job, new Error('Đã hủy phân tích.'));
};
$('segment-prev').onclick = () => { segmentPage--; render(); };
$('segment-next').onclick = () => { segmentPage++; render(); };
function select(file) {
  if (!file || job) return;
  analyze(file);
}
$('pick-button').onclick = () => $('pick').click();
$('pick').onchange = event => {
  select(event.target.files[0]);
  event.target.value = '';
};
$('drop').ondragover = event => {
  event.preventDefault();
  $('drop').dataset.drag = 'true';
};
$('drop').ondragleave = () => delete $('drop').dataset.drag;
$('drop').ondrop = event => {
  event.preventDefault();
  delete $('drop').dataset.drag;
  if (job) return;
  const file = event.dataTransfer.files[0];
  if (file?.size > 60 * 1048576) notice('Tệp vượt quá 60 MiB.');
  else select(file);
};
for (const button of document.querySelectorAll('[data-sample]')) {
  button.onclick = () => analyze(signal => fetch(new URL('./sample-' + button.dataset.sample + '.wav', import.meta.url), {signal}).then(response => {
    if (!response.ok) throw new Error('Không tải được clip mẫu.');
    return response.blob();
  }), button.dataset.sample === 'studio' ? 'Mẫu · Studio' : 'Mẫu · Buổi sáng');
}
$('preset').onchange = () => {
  // start, end, silence before a segment ends, padding. The first three match the SDK presets.
  const values = {default: [.5, .35, 320, 96], sensitive: [.25, .15, 480, 96], precise: [.8, .65, 128, 192]};
  const value = values[$('preset').value];
  if (value) [$('start').value, $('end').value, $('hold').value, $('pad').value] = value;
  render();
};
for (const id of ['start', 'end', 'hold', 'pad']) {
  $(id).oninput = () => {
    if (id === 'start') $('end').value = Math.min(Number($('end').value), Number($('start').value));
    if (id === 'end') $('start').value = Math.max(Number($('start').value), Number($('end').value));
    $('preset').value = 'custom';
    schedulePaint();
  };
}
document.addEventListener('visibilitychange', () => {
  if (document.hidden && job && job.kind !== 'file') fail(job, new Error('Mic đã dừng vì Studio chạy nền.'));
});
window.addEventListener('pagehide', () => {
  if (job) fail(job, new Error('Phiên đã dừng.'));
});
window.addEventListener('resize', schedulePaint);
let savedTheme;
try { savedTheme = localStorage.getItem('studio-theme'); } catch {}
if (['dark', 'light'].includes(savedTheme)) document.documentElement.dataset.theme = savedTheme;
$('theme').onclick = () => {
  const root = document.documentElement;
  const current = root.dataset.theme || (matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light');
  root.dataset.theme = current === 'dark' ? 'light' : 'dark';
  try { localStorage.setItem('studio-theme', root.dataset.theme); } catch {}
};
window.addEventListener('beforeinstallprompt', event => {
  event.preventDefault();
  $('install').hidden = false;
  $('install').onclick = async () => {
    $('install').hidden = true;
    await event.prompt();
  };
});
if ('serviceWorker' in navigator) {
  navigator.serviceWorker.register('./sw.js').then(registration => {
    const offer = () => { $('update').hidden = !registration.waiting; };
    const watch = () => registration.installing?.addEventListener('statechange', offer);
    offer();
    watch();
    registration.addEventListener('updatefound', watch);
  }).catch(() => { if (!job) notice('Chưa thể lưu Studio để chạy offline.'); });
}
render();
