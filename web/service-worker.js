const prefix = 'vad-studio:' + self.registration.scope + ':';
const cacheName = prefix + '__VERSION__';
const index = new URL('index.html', self.registration.scope).href;
const assets = new Map(Object.entries(__ASSETS__).map(([path, integrity]) =>
  [new URL(path, self.registration.scope).href, integrity]));

self.addEventListener('install', event => {
  event.waitUntil(caches.open(cacheName).then(cache =>
    cache.addAll([...assets].map(([url, integrity]) => new Request(url, {cache: 'reload', integrity})))
  ));
});

self.addEventListener('activate', event => {
  event.waitUntil((async () => {
    for (const key of await caches.keys()) {
      if (key.startsWith(prefix) && key !== cacheName) await caches.delete(key);
    }
    await self.clients.claim();
  })());
});

// Sent when the user chooses to update. Otherwise a new version waits until every tab closes.
self.addEventListener('message', event => {
  if (event.data === 'activate') self.skipWaiting();
});

self.addEventListener('fetch', event => {
  const {request} = event;
  if (request.method !== 'GET' || !request.url.startsWith(self.registration.scope)) return;
  const url = new URL(request.url);
  const navigation = request.mode === 'navigate' && (url.pathname.endsWith('/index.html') ||
    url.pathname === new URL(self.registration.scope).pathname);
  const licenseIndex = url.href === new URL('licenses/', self.registration.scope).href;
  if (!navigation && !licenseIndex && !assets.has(request.url)) return;
  const key = navigation ? index : licenseIndex ? url.href + 'index.html' : request.url;
  event.respondWith(caches.open(cacheName).then(async cache => {
    const cached = await cache.match(key);
    if (!cached) return fetch(new Request(key, {
      integrity: assets.get(key)
    }));
    const range = request.headers.get('range');
    if (!range) return cached;
    const bytes = await cached.arrayBuffer();
    const match = /^bytes=(\d+)-(\d*)$/.exec(range);
    const start = match ? Number(match[1]) : bytes.byteLength;
    const end = match?.[2] ? Math.min(Number(match[2]), bytes.byteLength - 1) : bytes.byteLength - 1;
    if (start > end) return new Response(null, {status: 416, headers: {'Content-Range': 'bytes */' + bytes.byteLength}});
    return new Response(bytes.slice(start, end + 1), {status: 206, headers: {
      'Content-Range': 'bytes ' + start + '-' + end + '/' + bytes.byteLength,
      'Content-Length': String(end - start + 1),
      'Content-Type': cached.headers.get('Content-Type') || 'application/octet-stream'
    }});
  }));
});

