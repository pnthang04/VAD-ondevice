import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {createServer} from 'node:http';
import {mkdir, readFile, writeFile} from 'node:fs/promises';
import {resolve, extname, relative, isAbsolute, sep} from 'node:path';
import {setTimeout as delay} from 'node:timers/promises';

let stage = 'load Playwright';
let failureReported = false;
function reportFailure(error) {
  if (failureReported) return;
  failureReported = true;
  const details = [`Browser check failed at: ${stage}`, error?.message ?? String(error)];
  for (const current of [error, error?.cause]) {
    if (!current) continue;
    if (current !== error) details.push('Cause: ' + (current.message ?? String(current)));
    details.push(...(current.stack ?? '').split('\n').filter(line => /^\s+at\s/.test(line)).slice(0, 4));
  }
  const annotation = details.join('\n').replaceAll('%', '%25').replaceAll('\r', '%0D').replaceAll('\n', '%0A');
  console.error('::error::' + annotation);
}
// Also report failures during fixture setup and cleanup, preserving Node's exit status.
process.on('uncaughtExceptionMonitor', reportFailure);
const {chromium} = await import('../.tools/playwright-core/index.mjs');
stage = 'load Studio test modules';
const {timeline} = await import('../src/dsp.mjs');
const {encodeWav} = await import('../src/exports.mjs');
stage = 'prepare browser fixtures';
const dist = resolve('web/dist');
const index = await readFile(resolve(dist, 'index.html'), 'utf8');
const release = /release-[a-f0-9]{64}/.exec(index)[0];
const replacement = 'release-' + 'f'.repeat(64);
const nextIndex = index.replaceAll(release, replacement);
const sri = text => 'sha256-' + createHash('sha256').update(text).digest('base64');
const nextWorker = (await readFile(resolve(dist, 'sw.js'), 'utf8'))
  .replaceAll(release.slice(8), replacement.slice(8))
  .replace(sri(index), sri(nextIndex));
let published = false;
const artifacts = resolve('web/artifacts');
await mkdir(artifacts, {recursive: true});
const types = {'.html': 'text/html; charset=utf-8', '.mjs': 'text/javascript', '.js': 'text/javascript',
  '.css': 'text/css', '.wasm': 'application/wasm', '.webmanifest': 'application/manifest+json',
  '.png': 'image/png', '.svg': 'image/svg+xml', '.wav': 'audio/wav'};
const server = createServer(async (request, response) => {
  try {
    const path = new URL(request.url, 'http://localhost').pathname;
    if (path === '/update-observer') {
      response.setHeader('Content-Type', 'text/html');
      return response.end('<!doctype html><title>Update observer</title>');
    }
    assert.ok(path.startsWith('/studio/'));
    const denied = path === '/studio/denied.html';
    const asset = denied || path === '/studio/' ? 'index.html' : path.slice(8);
    if (published && asset.startsWith(release + '/')) throw new Error('Previous release removed');
    const file = resolve(dist, published ? asset.replace(replacement + '/', release + '/') : asset);
    const local = relative(dist, file);
    assert.ok(local && !isAbsolute(local) && local !== '..' && !local.startsWith('..' + sep));
    response.setHeader('Content-Type', types[extname(file)] || 'application/octet-stream');
    if (denied) response.setHeader('Permissions-Policy', 'microphone=()');
    if (published && asset === 'sw.js') return response.end(nextWorker);
    if (published && asset === 'index.html') return response.end(nextIndex);
    response.end(await readFile(file));
  } catch {
    response.writeHead(404).end();
  }
});
await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
const url = 'http://127.0.0.1:' + server.address().port + '/studio/';
const fakeMic = ['--use-fake-device-for-media-stream', '--use-file-for-fake-audio-capture=' + resolve(dist, release, 'sample-studio.wav')];
const unexpected = [];
let browser;
function checkpoint(name) {
  stage = name;
  console.log('Browser check: ' + name);
}
function observe(page) {
  page.on('pageerror', error => unexpected.push(error.message));
  page.on('console', message => {
    if (message.type() === 'error') console.error(page.url(), message.text());
  });
  page.on('request', request => {
    if (!request.url().startsWith(url) && !request.url().startsWith('blob:')) unexpected.push(request.url());
  });
}
async function waitForText(page, selector, text) {
  // Locator polling works under the production CSP without evaluating strings.
  const target = page.locator(selector);
  try {
    await target.and(page.getByText(text, {exact: true})).waitFor({timeout: 30000});
  } catch (error) {
    const actual = await target.textContent({timeout: 1000}).catch(() => null);
    throw new Error(`${selector}: expected "${text}", found ${JSON.stringify(actual)}`, {cause: error});
  }
}
async function waitForCondition(check, description) {
  // Poll from Node. Playwright's waitForFunction evaluates a string in
  // the browser, which Studio's production CSP deliberately blocks.
  const deadline = performance.now() + 30000;
  do {
    if (await check()) return;
    await delay(50);
  } while (performance.now() < deadline);
  throw new Error('Timed out waiting for ' + description);
}
async function finished(page) {
  await waitForText(page, '#notice', 'Đã phân tích xong.');
}
async function hasSpeech(page) {
  await page.waitForSelector('#segments button:not([disabled])');
  assert.equal(await page.locator('#wav').isEnabled(), true);
}
async function scrollToTop(page) {
  await page.evaluate(() => {
    window.scrollTo(0, 0);
    return new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)));
  });
}
async function checkDesktopLayout(page) {
  const cards = await page.locator('.layout .panel').evaluateAll(panels =>
    Object.fromEntries(panels.map(panel => [
      [...panel.classList].find(name => name !== 'panel'),
      panel.getBoundingClientRect().toJSON()
    ])));
  assert.deepEqual(Object.keys(cards).sort(), ['exports', 'monitor', 'performance', 'results', 'sensitivity']);
  const {monitor, sensitivity, performance, results, exports} = cards;
  const near = (actual, expected, label) => assert.ok(Math.abs(actual - expected) <= 1,
    label + ': expected ' + expected + ', got ' + actual);
  for (const card of [sensitivity, performance, exports]) {
    near(card.left - monitor.right, 14, 'Column gap');
    near(card.right, sensitivity.right, 'Right column alignment');
  }
  near(monitor.top, exports.top, 'Top row alignment');
  near(sensitivity.top - exports.bottom, 14, 'Gap below exports');
  near(performance.top - sensitivity.bottom, 14, 'Gap below sensitivity');
  near(results.top - monitor.bottom, 14, 'Gap below monitor');
  near(results.left, monitor.left, 'Left column alignment');
  const grid = await page.locator('.layout').boundingBox();
  near(grid.y + grid.height, Math.max(results.bottom, performance.bottom), 'Grid ends at last row');
}
async function frameDemo(page, mode) {
  await scrollToTop(page);
  const {width, height} = page.viewportSize();
  const selectors = ['header', 'h1', '.privacy', '.tabs', '.monitor-head', '#plot', '.legend', '.stats',
    '#notice', '.results h2',
    '#segments button:first-child', mode === 'live' ? '#live-tools' : '#file-tools'];
  if (width > 720) selectors.push('#original', '#cut', '#wav', '#json', '#srt');
  assert.equal(await page.evaluate(() => window.scrollY), 0);
  const boxes = Object.fromEntries(await Promise.all(selectors.map(async selector =>
    [selector, await page.locator(selector).boundingBox()])));
  for (const selector of selectors) {
    const box = boxes[selector];
    assert.ok(box && box.x >= 0 && box.y >= 0 && box.x + box.width <= width && box.y + box.height <= height,
      selector + ' must fit fully in the screenshot: ' + JSON.stringify({viewport: {width, height}, boxes}));
  }
}
async function checkMobileLayout(page) {
  const {width} = page.viewportSize();
  const layout = await page.evaluate(() => ({
    viewport: window.innerWidth,
    content: document.documentElement.scrollWidth
  }));
  assert.equal(layout.viewport, width, 'Mobile layout viewport widened beyond the device');
  assert.ok(layout.content <= width, 'Mobile content overflows: ' + JSON.stringify(layout));
  const plot = await page.locator('#plot').boundingBox();
  const controls = ['#pick-button', '#record', '#file-tools [data-sample=studio]', '#file-tools [data-sample=morning]'];
  const boxes = await Promise.all(controls.map(selector => page.locator(selector).boundingBox()));
  for (const [index, box] of boxes.entries()) {
    assert.ok(box && box.height >= 44 && box.width >= 44 && box.x >= 0 && box.x + box.width <= width,
      controls[index] + ' must be a fully accessible touch target: ' + JSON.stringify(box));
    assert.ok(box.y + box.height <= plot.y, controls[index] + ' must appear above the plot on mobile');
  }
  for (const box of boxes.slice(2)) {
    assert.ok(Math.abs(box.y - boxes[1].y) <= 1, 'Record and both sample controls must share a row');
  }
}
async function waitForOfflineCache(page) {
  await page.evaluate(() => new Promise((resolve, reject) => {
    const workers = navigator.serviceWorker;
    if (workers.controller) return resolve();
    const onControl = () => {
      clearTimeout(timer);
      resolve();
    };
    const timer = setTimeout(() => {
      workers.removeEventListener('controllerchange', onControl);
      reject(new Error('Service worker did not take control within 30 seconds'));
    }, 30000);
    workers.addEventListener('controllerchange', onControl, {once: true});
  }));
}
try {
  checkpoint('launch Chromium');
  browser = await chromium.launch({args: [...fakeMic, '--use-fake-ui-for-media-stream']});
  checkpoint('desktop and service worker');
  const desktop = await browser.newContext({viewport: {width: 1440, height: 900}, permissions: ['microphone'],
    recordVideo: {dir: artifacts, size: {width: 1440, height: 900}}});
  const page = await desktop.newPage();
  await page.addInitScript(() => {
    const get = navigator.mediaDevices.getUserMedia.bind(navigator.mediaDevices);
    navigator.mediaDevices.getUserMedia = async constraints => {
      const stream = await get(constraints);
      window.lastTestMic = stream.getAudioTracks()[0];
      return stream;
    };
  });
  observe(page);
  await page.goto(url);
  await waitForOfflineCache(page);
  for (const name of ['synthetic_low', 'synthetic_high']) {
    checkpoint('reference parity: ' + name);
    const wav = await readFile('testvectors/' + name + '.wav');
    let offset = 12;
    while (wav.toString('ascii', offset, offset + 4) !== 'data') {
      const size = wav.readUInt32LE(offset + 4);
      offset += 8 + size + size % 2;
    }
    const count = wav.readUInt32LE(offset + 4) / 2;
    const samples = Array.from({length: count}, (_, i) => wav.readInt16LE(offset + 8 + 2 * i) / 32768);
    const vector = JSON.parse(await readFile('testvectors/' + name + '.json'));
    const frames = await page.evaluate(async input => {
      const entry = document.querySelector('script[type=module]').src;
      const model = new Worker(new URL('./inference.mjs', entry), {type: 'module'});
      let id = 0;
      const ask = (type, data) => new Promise((resolve, reject) => {
        model.onmessage = ({data: reply}) => reply.error ? reject(new Error(reply.error)) : resolve(reply);
        model.onerror = event => reject(new Error(event.message || 'Inference worker could not load'));
        model.postMessage({type, id: id++, ...data});
      });
      try {
        await ask('init', {rate: 16000});
        const first = await ask('samples', {samples: Float32Array.from(input)});
        const last = await ask('finish');
        return first.frames.concat(last.frames);
      } finally {
        model.terminate();
      }
    }, samples);
    assert.equal(frames.length, vector.probabilities.length);
    frames.forEach((frame, index) => assert.ok(Math.abs(frame.p - vector.probabilities[index]) < .001, name + ': frame ' + index));
    assert.deepEqual(timeline(frames, vector.parameters.start_threshold, vector.parameters.end_threshold).events, vector.events);
  }
  checkpoint('fake microphone and track release');
  await page.locator('#mic').click();
  await waitForText(page, '#state', 'ĐANG NÓI');
  await page.waitForTimeout(2600);
  await page.locator('#mic').click();
  await finished(page);
  await hasSpeech(page);
  assert.equal(await page.evaluate(() => window.lastTestMic.readyState), 'ended');
  checkpoint('desktop live demo framing (1440×900)');
  await scrollToTop(page);
  await checkDesktopLayout(page);
  await frameDemo(page, 'live');
  assert.equal(await page.locator('#probability').isHidden(), true);
  await page.screenshot({path: artifacts + '/web-live.png'});
  checkpoint('sample file analysis');
  await page.locator('#file').click();
  await page.locator('#file-tools [data-sample=studio]').click();
  await finished(page);
  await hasSpeech(page);
  checkpoint('desktop file demo framing (1440×900)');
  await scrollToTop(page);
  await checkDesktopLayout(page);
  await frameDemo(page, 'file');
  assert.equal(await page.locator('#probability').isHidden(), true);
  await page.screenshot({path: artifacts + '/web-file.png'});
  checkpoint('threshold recalculation and exports');
  const measured = await page.locator('#duration').textContent();
  await page.locator('#end').evaluate(range => {
    range.value = 1;
    range.dispatchEvent(new Event('input'));
  });
  await waitForText(page, '#start-value', '1,00');
  await waitForText(page, '#end-value', '1,00');
  await page.locator('#preset').selectOption('default');
  await page.locator('#start').evaluate(range => {
    range.value = 1;
    range.dispatchEvent(new Event('input'));
  });
  await waitForText(page, '#empty', 'Không phát hiện đoạn nói với ngưỡng hiện tại.');
  assert.equal(await page.locator('#duration').textContent(), measured);
  assert.equal(await page.locator('#wav').isEnabled(), false);
  const [emptyDownload] = await Promise.all([page.waitForEvent('download'), page.locator('#json').click()]);
  const empty = JSON.parse(await readFile(await emptyDownload.path(), 'utf8'));
  assert.deepEqual(empty.segments, []);
  assert.equal(empty.thresholds.start, 1);
  assert.ok(empty.durationSeconds > 0);
  await page.locator('#preset').selectOption('default');
  await hasSpeech(page);
  const segmentCount = () => page.locator('#segments button').count();
  const spokenTime = async () => Number((await page.locator('#speech').textContent()).replace(',', '.').replace(' s', ''));
  const [before, padded] = [await segmentCount(), await spokenTime()];
  await page.locator('#pad').evaluate(range => {
    range.value = 0;
    range.dispatchEvent(new Event('input'));
  });
  await waitForText(page, '#pad-value', '0 ms');
  assert.ok(await spokenTime() < padded, 'Padding must add audio around each segment');
  await page.locator('#hold').evaluate(range => {
    range.value = 1920;
    range.dispatchEvent(new Event('input'));
  });
  await waitForText(page, '#hold-value', '1920 ms');
  assert.ok(await segmentCount() < before, 'A longer silence must merge segments');
  assert.equal(await page.locator('#preset').inputValue(), 'custom');
  await page.locator('#preset').selectOption('precise');
  await waitForText(page, '#start-value', '0,80');
  await waitForText(page, '#hold-value', '128 ms');
  const [preciseDownload] = await Promise.all([page.waitForEvent('download'), page.locator('#json').click()]);
  assert.deepEqual(JSON.parse(await readFile(await preciseDownload.path(), 'utf8')).thresholds,
    {start: .8, end: .65, holdMs: 128, paddingMs: 192});
  await page.locator('#preset').selectOption('default');
  await hasSpeech(page);
  for (const id of ['wav', 'json', 'srt']) {
    const [download] = await Promise.all([page.waitForEvent('download'), page.locator('#' + id).click()]);
    assert.ok((await readFile(await download.path())).length > 0);
  }
  checkpoint('desktop demo video final framing');
  await frameDemo(page, 'file');
  await page.waitForTimeout(1400);
  const video = page.video();
  await desktop.close();
  await video.saveAs(artifacts + '/web-demo.webm');
  await video.delete();

  checkpoint('microphone deadlines and file cancellation when inference stalls');
  const stalled = await browser.newContext({permissions: ['microphone']});
  const stalledPage = await stalled.newPage();
  await stalledPage.addInitScript(() => {
    const get = navigator.mediaDevices.getUserMedia.bind(navigator.mediaDevices);
    navigator.mediaDevices.getUserMedia = async constraints => {
      const stream = await get(constraints);
      window.stalledTrack = stream.getAudioTracks()[0];
      return stream;
    };
    window.stallType = 'init';
    window.Worker = class extends Worker {
      postMessage(message, transfer) {
        if (message.type === window.stallType) {
          window.stalled = message.type;
          return;
        }
        super.postMessage(message, transfer);
      }
    };
  });
  observe(stalledPage);
  await stalledPage.goto(url);
  await stalledPage.locator('#mic').click();
  const waitForStall = type => waitForCondition(
    () => stalledPage.evaluate(expected => window.stalled === expected, type),
    'stalled worker message: ' + type);
  await waitForStall('init');
  await waitForText(stalledPage, '#notice', 'Bộ suy luận không phản hồi đúng hạn.');
  assert.equal(await stalledPage.evaluate(() => window.stalledTrack.readyState), 'ended');
  await stalledPage.evaluate(() => { window.stallType = 'finish'; });
  await stalledPage.locator('#mic').click();
  await waitForText(stalledPage, '#notice', 'Đang nghe mic…');
  await stalledPage.locator('#mic').click();
  await waitForStall('finish');
  assert.equal(await stalledPage.evaluate(() => window.stalledTrack.readyState), 'ended');
  await waitForText(stalledPage, '#notice', 'Bộ suy luận không phản hồi đúng hạn.');
  assert.equal(await stalledPage.locator('#mic').textContent(), 'Bật mic');
  await stalledPage.locator('#file').click();
  const stalledSample = stalledPage.locator('#file-tools [data-sample=studio]');
  for (const type of ['init', 'samples', 'finish']) {
    await stalledPage.evaluate(type => {
      window.stallType = type;
      window.stalled = null;
    }, type);
    await stalledSample.click();
    await waitForStall(type);
    await stalledPage.locator('#cancel').click();
    await waitForText(stalledPage, '#notice', 'Đã hủy phân tích.');
    assert.equal(await stalledPage.locator('#pick-button').isEnabled(), true);
  }
  await stalledPage.evaluate(() => { window.stallType = 'samples'; });
  await stalledSample.click();
  await waitForText(stalledPage, '#notice', 'Bộ suy luận không phản hồi đúng hạn.');
  await stalledPage.evaluate(() => { window.stallType = null; });
  await stalledSample.click();
  await finished(stalledPage);
  await hasSpeech(stalledPage);
  checkpoint('silence-only file and empty SRT export');
  const silence = encodeWav({pcm: new Blob([new Int16Array(16000)]), rate: 16000, channels: 1, length: 16000});
  await stalledPage.locator('#pick').setInputFiles({
    name: 'silence.wav', mimeType: 'audio/wav', buffer: Buffer.from(await silence.arrayBuffer())
  });
  await finished(stalledPage);
  await waitForText(stalledPage, '#empty', 'Không phát hiện đoạn nói với ngưỡng hiện tại.');
  assert.equal(await stalledPage.locator('#json').isEnabled(), true);
  const [emptySrt] = await Promise.all([
    stalledPage.waitForEvent('download'), stalledPage.locator('#srt').click()
  ]);
  assert.equal(emptySrt.suggestedFilename(), 'studio-segments.srt');
  assert.equal(await readFile(await emptySrt.path(), 'utf8'), '');
  await stalledPage.locator('#live').click();
  await waitForText(stalledPage, '#origin', 'silence.wav');
  await stalled.close();

  checkpoint('offline sample and 360×640 layout');
  const mobile = await browser.newContext({viewport: {width: 360, height: 640}, isMobile: true, hasTouch: true});
  const phone = await mobile.newPage();
  observe(phone);
  await phone.goto(url);
  await waitForOfflineCache(phone);
  await mobile.setOffline(true);
  await phone.reload();
  await phone.locator('#file').click();
  await phone.locator('#file-tools [data-sample=morning]').click();
  await finished(phone);
  await hasSpeech(phone);
  await scrollToTop(phone);
  await checkMobileLayout(phone);
  checkpoint('mobile demo framing (390×844)');
  await phone.setViewportSize({width: 390, height: 844});
  await scrollToTop(phone);
  await checkMobileLayout(phone);
  await frameDemo(phone, 'file');
  await phone.screenshot({path: artifacts + '/web-mobile.png'});
  checkpoint('mobile demo framing with install action');
  // Chromium may offer installation at a different time in each run.
  // Exercise the extra header action even if the prompt has not arrived.
  await phone.locator('#install').evaluate(button => { button.hidden = false; });
  await checkMobileLayout(phone);
  await frameDemo(phone, 'file');
  await phone.locator('#live').click();
  await frameDemo(phone, 'live');
  await phone.setViewportSize({width: 360, height: 640});
  await phone.locator('#file').click();
  await scrollToTop(phone);
  await checkMobileLayout(phone);
  await mobile.close();

  // Document policy blocks getUserMedia even when Chromium auto-accepts
  // fake-device prompts. Verify the policy and the actual Studio response.
  checkpoint('browser-enforced permission denial and file fallback');
  const denied = await browser.newContext();
  const deniedPage = await denied.newPage();
  observe(deniedPage);
  await deniedPage.goto(url + 'denied.html');
  assert.equal(await deniedPage.evaluate(() =>
    document.featurePolicy.allowsFeature('microphone')), false);
  await deniedPage.locator('#mic').click();
  await waitForText(deniedPage, '#notice', 'Quyền mic bị từ chối. Bạn có thể chọn tệp hoặc dùng mẫu.');
  assert.equal(await deniedPage.locator('#mic').textContent(), 'Bật mic');
  await deniedPage.locator('#file').click();
  await deniedPage.locator('#file-tools [data-sample=studio]').click();
  await finished(deniedPage);
  await hasSpeech(deniedPage);
  await denied.close();
  checkpoint('missing, busy and failing microphones');
  const absent = await browser.newContext();
  const absentPage = await absent.newPage();
  await absentPage.addInitScript(() => {
    navigator.mediaDevices.getUserMedia = async () => { throw window.micFailure; };
  });
  observe(absentPage);
  await absentPage.goto(url);
  await waitForText(absentPage, '#state', 'SẴN SÀNG');
  for (const [name, message] of [
    ['NotFoundError', 'Không tìm thấy mic. Hãy cắm mic hoặc tai nghe có mic rồi thử lại. Bạn vẫn có thể chọn tệp hoặc dùng mẫu.'],
    ['NotReadableError', 'Không mở được mic. Hãy đóng ứng dụng khác đang dùng mic rồi thử lại.'],
    ['InvalidStateError', 'Có lỗi ngoài dự kiến. Hãy thử lại hoặc tải lại trang.']
  ]) {
    await absentPage.evaluate(name => { window.micFailure = new DOMException('Requested device not found', name); }, name);
    await absentPage.locator('#mic').click();
    await waitForText(absentPage, '#notice', message);
    assert.equal(await absentPage.locator('#notice').getAttribute('data-failed'), 'true');
    assert.equal(await absentPage.locator('#mic').textContent(), 'Bật mic');
  }
  await absent.close();

  checkpoint('audible sample, quiet recording playback and volume');
  const listening = await browser.newContext({permissions: ['microphone']});
  const listener = await listening.newPage();
  await listener.addInitScript(() => {
    // Measure what the player really sends to the speakers, after gain and limiting.
    const create = AudioContext.prototype.createDynamicsCompressor;
    AudioContext.prototype.createDynamicsCompressor = function() {
      const limiter = create.call(this);
      const analyser = this.createAnalyser();
      analyser.fftSize = 32768;
      limiter.connect(analyser);
      window.outputPeak = () => {
        const samples = new Float32Array(analyser.fftSize);
        analyser.getFloatTimeDomainData(samples);
        return samples.reduce((peak, sample) => Math.max(peak, Math.abs(sample)), 0);
      };
      return limiter;
    };
  });
  observe(listener);
  await listener.goto(url);
  const loudest = async () => {
    let peak = 0;
    for (let i = 0; i < 12; i++) {
      await delay(150);
      peak = Math.max(peak, await listener.evaluate(() => window.outputPeak()));
    }
    return peak;
  };
  await listener.locator('#live-tools [data-sample=studio]').click();
  await listener.locator('#listen').waitFor();
  assert.ok(await loudest() > .3, 'The live sample must be audible');
  await finished(listener);
  const loud = await readFile(resolve(dist, release, 'sample-studio.wav'));
  const quiet = Buffer.from(loud);
  for (let at = 44; at + 1 < quiet.length; at += 2) quiet.writeInt16LE(Math.round(loud.readInt16LE(at) * .03), at);
  await listener.locator('#file').click();
  await listener.locator('#pick').setInputFiles({name: 'quiet.wav', mimeType: 'audio/wav', buffer: quiet});
  await finished(listener);
  await hasSpeech(listener);
  await listener.locator('#cut').click();
  await listener.locator('#boost').waitFor();
  const automatic = await loudest();
  assert.ok(automatic > .3, 'Quiet speech must be raised when played, got ' + automatic);
  await listener.locator('#volume').evaluate(range => {
    range.value = 400;
    range.dispatchEvent(new Event('input'));
  });
  await waitForText(listener, '#volume-value', '400%');
  await listener.locator('#cut').click();
  const raised = await loudest();
  assert.ok(raised > automatic, 'The volume control must add loudness: ' + automatic + ' then ' + raised);

  checkpoint('recording kept when Studio goes to the background');
  await listener.locator('#live').click();
  await listener.locator('#mic').click();
  await waitForText(listener, '#state', 'ĐANG NÓI');
  await listener.evaluate(() => {
    Object.defineProperty(document, 'hidden', {value: true, configurable: true});
    document.dispatchEvent(new Event('visibilitychange'));
    delete document.hidden;
  });
  await waitForText(listener, '#notice', 'Mic đã dừng vì Studio chạy nền. Phần đã thu được giữ lại.');
  await hasSpeech(listener);
  await listening.close();

  checkpoint('101 seekable speech segments and stereo original playback');
  const pagination = await browser.newContext();
  const history = await pagination.newPage();
  await history.addInitScript(() => {
    const createUrl = URL.createObjectURL.bind(URL);
    URL.createObjectURL = blob => {
      window.lastAudioBlob = blob;
      return createUrl(blob);
    };
    // Exercise production rendering with a deterministic long event history.
    window.Worker = class {
      postMessage({id, type}) {
        const frames = [];
        if (type === 'finish') {
          for (let i = 0; i < 101 * 13; i++) {
            frames.push({p: i % 13 < 3 ? .9 : .1, valid: 512, min: 0, max: 0, ms: 1});
          }
        }
        queueMicrotask(() => this.onmessage({data: {id, frames}}));
      }
    };
  });
  const length = 101 * 13 * 512;
  const stereo = new Int16Array(length * 2);
  stereo.set([12000, -12000]);
  const original = encodeWav({pcm: new Blob([stereo]), rate: 16000, channels: 2, length});
  await history.goto(url);
  await history.locator('#file').click();
  await history.locator('#pick').setInputFiles({
    name: 'stereo.wav', mimeType: 'audio/wav', buffer: Buffer.from(await original.arrayBuffer())
  });
  await finished(history);
  const firstSegment = history.locator('#segments button').first();
  assert.match(await firstSegment.textContent(), /^0,00 s/);
  await firstSegment.click();
  assert.ok((await history.locator('#player').getAttribute('src')).startsWith('blob:'));
  for (let i = 0; i < 4; i++) await history.locator('#segment-next').click();
  assert.equal(await history.locator('#segments button').count(), 1);
  await firstSegment.click();
  await history.locator('#original').click();
  assert.deepEqual(await history.evaluate(async () => {
    const bytes = new DataView(await window.lastAudioBlob.arrayBuffer());
    return [bytes.getUint16(22, true), bytes.getInt16(44, true), bytes.getInt16(46, true)];
  }), [2, 12000, -12000]);
  await pagination.close();

  checkpoint('PWA update with a running session and a tab opening its first worker');
  const upgrade = await browser.newContext();
  const active = await upgrade.newPage();
  await active.goto(url);
  await waitForOfflineCache(active);
  const idle = await upgrade.newPage();
  await idle.goto(url);
  await idle.evaluate(() => {
    window.changedController = false;
    navigator.serviceWorker.addEventListener('controllerchange', () => { window.changedController = true; });
  });
  const running = active.locator('#live-tools [data-sample=studio]');
  await running.click();
  await active.locator('#notice').filter({hasText: 'Đang phân tích'}).waitFor();
  published = true;
  await idle.evaluate(async () => (await navigator.serviceWorker.getRegistration()).update());
  await idle.locator('#update').waitFor();
  await idle.locator('#file').click();
  const workers = [];
  idle.on('worker', worker => workers.push(worker.url()));
  await idle.locator('#file-tools [data-sample=morning]').click();
  await finished(idle);
  await finished(active);
  assert.ok(workers.some(workerUrl => workerUrl.includes('/' + release + '/inference.mjs')));
  assert.equal(await idle.evaluate(() => window.changedController), false);
  const observer = await upgrade.newPage();
  await observer.goto(new URL('/update-observer', url).href);
  await active.close();
  await idle.close();
  await waitForCondition(() => observer.evaluate(async old =>
    !(await caches.keys()).some(key => key.endsWith(old)), release.slice(8)), 'previous release cache to be removed');
  const updated = await upgrade.newPage();
  await updated.goto(url);
  await waitForOfflineCache(updated);
  assert.ok((await updated.locator('script[type=module]').getAttribute('src')).includes(replacement));
  await upgrade.setOffline(true);
  await updated.locator('#file').click();
  await updated.locator('#file-tools [data-sample=studio]').click();
  await finished(updated);
  await upgrade.close();
  checkpoint('update from the button without closing the tab');
  published = false;
  const prompt = await browser.newContext();
  const prompted = await prompt.newPage();
  await prompted.goto(url);
  await waitForOfflineCache(prompted);
  published = true;
  await prompted.evaluate(async () => (await navigator.serviceWorker.getRegistration()).update());
  await prompted.locator('#update-now').click();
  await waitForCondition(async () => (await prompted.locator('script[type=module]').getAttribute('src')
    .catch(() => ''))?.includes(replacement), 'the updated page');
  await prompt.close();
  checkpoint('page errors and same-origin requests');
  assert.deepEqual(unexpected, []);
  await writeFile(artifacts + '/browser-results.txt', 'PASS: parity, fake microphone, stalled init/finish recovery, file cancellation and timeout, denied permission, offline, layout, demo framing, exports including empty JSON and SRT\n');
} catch (error) {
  reportFailure(error);
  for (const [index, page] of (browser?.contexts().flatMap(context => context.pages()) ?? []).entries()) {
    await page.screenshot({path: artifacts + '/failure-' + index + '.png', timeout: 3000})
      .catch(screenshotError => console.error(screenshotError.message));
  }
  throw new Error('Chromium failed at: ' + stage, {cause: error});
} finally {
  await browser?.close();
  server.close();
}

