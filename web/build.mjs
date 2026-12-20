import {createHash} from 'node:crypto';
import {execFileSync} from 'node:child_process';
import {cp, mkdir, readFile, readdir, rename, rm, writeFile} from 'node:fs/promises';
import {resolve} from 'node:path';
import {fileURLToPath} from 'node:url';

const root = fileURLToPath(new URL('../', import.meta.url));
const dist = resolve(root, 'web/dist');
const scratch = resolve(root, 'web/.tools');
const digest = (algorithm, bytes, encoding = 'hex') => createHash(algorithm).update(bytes).digest(encoding);
await mkdir(scratch, {recursive: true});
await rm(dist, {recursive: true, force: true});
await cp(resolve(root, 'web/src'), dist, {recursive: true});
await mkdir(resolve(dist, 'vendor'));
await mkdir(resolve(dist, 'licenses'));

async function verified(url, algorithm, expected, encoding) {
  const response = await fetch(url);
  if (!response.ok) throw new Error('Download failed: ' + url);
  const bytes = Buffer.from(await response.arrayBuffer());
  if (digest(algorithm, bytes, encoding) !== expected) throw new Error('Integrity check failed: ' + url);
  return bytes;
}

async function unpack(name, version, integrity) {
  const archive = resolve(scratch, name + '.tgz');
  const output = resolve(scratch, name);
  const url = 'https://registry.npmjs.org/' + name + '/-/' + name + '-' + version + '.tgz';
  await writeFile(archive, await verified(url, 'sha512', integrity, 'base64'));
  await rm(output, {recursive: true, force: true});
  await mkdir(output);
  execFileSync('tar', ['-xzf', archive, '-C', output, '--strip-components=1']);
  return output;
}

const ort = await unpack('onnxruntime-web', '1.22.0',
  'Ud/+EBo6mhuaQWt/OjaOk0iNWjXqJoeeMFr6xQEERZdIZH2OWpGzuujz7lfuOBjUa6TEE/sc4nb7Da5dNL34fg==');
for (const name of ['ort.wasm.min.mjs', 'ort-wasm-simd-threaded.mjs', 'ort-wasm-simd-threaded.wasm']) {
  await cp(resolve(ort, 'dist', name), resolve(dist, 'vendor', name));
}
const upstream = 'https://raw.githubusercontent.com/microsoft/onnxruntime/v1.22.0/';
for (const [name, hash] of [
  ['LICENSE', '2f07c72751aed99790b8a4869cf2311df85a860b22ded05fa22803587a48922c'],
  ['ThirdPartyNotices.txt', 'e9e90971a8e75a9a8ac0c6412e29c1202d079998389915aa485f46c816c3b4cc']
]) {
  await writeFile(resolve(dist, 'licenses', 'ONNX-' + (name.endsWith('.txt') ? name : name + '.txt')), await verified(upstream + name, 'sha256', hash));
}
await cp(resolve(root, 'android/vad/src/main/assets/licenses/Silero-VAD-LICENSE.txt'), resolve(dist, 'licenses/Silero-VAD.txt'));
await writeFile(resolve(dist, 'licenses/index.html'), '<!doctype html><html lang="vi"><meta charset="utf-8"><title>Giấy phép</title><h1>Giấy phép</h1><ul><li><a href="Silero-VAD.txt">Silero VAD</a></li><li><a href="ONNX-LICENSE.txt">ONNX Runtime</a></li><li><a href="ONNX-ThirdPartyNotices.txt">Thông báo bên thứ ba</a></li><li><a href="../credits.txt">Clip mẫu</a></li></ul></html>');
const model = await readFile(resolve(root, 'models/optimized/silero_vad_16k.onnx'));
if (digest('sha256', model) !== '4e3a3358bba74ff7cd2c9a34ad22104ffd74638d2e2d6802b5d8f38f3d88e39c') {
  throw new Error('Silero model hash mismatch');
}
await writeFile(resolve(dist, 'silero.onnx'), model);
execFileSync('python3', [resolve(root, 'web/generate.py'), dist], {stdio: 'inherit'});

const files = (await readdir(dist, {recursive: true, withFileTypes: true}))
  .filter(entry => entry.isFile())
  .map(entry => resolve(entry.parentPath, entry.name).slice(dist.length + 1).replaceAll('\\', '/'))
  .sort();
const version = createHash('sha256');
const template = await readFile(resolve(root, 'web/service-worker.js'), 'utf8');
version.update(template);
for (const asset of files) {
  version.update(asset);
  version.update(await readFile(resolve(dist, asset)));
}
const id = version.digest('hex');
const release = 'release-' + id;
await mkdir(resolve(dist, release));
const runtime = files.filter(path => /\.(mjs|js|css|wav|onnx)$/.test(path) || path.startsWith('vendor/'));
await mkdir(resolve(dist, release, 'vendor'));
for (const path of runtime) await rename(resolve(dist, path), resolve(dist, release, path));
const indexPath = resolve(dist, 'index.html');
const html = await readFile(indexPath, 'utf8');
await writeFile(indexPath, html.replaceAll(/(["'])\.\/(studio\.(?:css|mjs))\1/g, '$1./' + release + '/$2$1'));
const integrity = {};
for (const path of files) {
  const asset = runtime.includes(path) ? release + '/' + path : path;
  integrity[asset] = 'sha256-' + digest('sha256', await readFile(resolve(dist, asset)), 'base64');
}
await writeFile(resolve(dist, 'sw.js'), template.replace('__VERSION__', id).replace('__ASSETS__', JSON.stringify(integrity)));
await writeFile(resolve(dist, '.nojekyll'), '');
if (process.argv.includes('--test')) {
  await unpack('playwright-core', '1.52.0',
    'l2osTgLXSMeuLZOML9qYODUQoPPnUsKsb5/P6LJ2e6uPKXUdPK5WYhN4z03G+YNbWmGDY4YENauNu4ZKczreHg==');
}

