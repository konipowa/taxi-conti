// Taxi Map: tiene in memoria la mappa già vista, così funziona anche con segnale scarso.
const CACHE = 'taxi-map-v2';
const TILES = 'taxi-map-tessere-v1';
const FONT = './fonts/Noto%20Sans%20Medium/';
// caratteri più usati (lettere italiane, slovene, croate, simboli): così i nomi si vedono anche senza internet
const SHELL = ['./', './index.html', './lib/maplibre-gl.js', './lib/maplibre-gl.css', './lib/pmtiles.js',
  FONT + '0-255.pbf', FONT + '256-511.pbf', FONT + '512-767.pbf', FONT + '768-1023.pbf', FONT + '8192-8447.pbf'];

self.addEventListener('install', e => {
  e.waitUntil(caches.open(CACHE).then(c => c.addAll(SHELL)).then(() => self.skipWaiting()));
});
self.addEventListener('activate', e => {
  e.waitUntil(caches.keys().then(ks => Promise.all(
    ks.filter(k => k !== CACHE && k !== TILES).map(k => caches.delete(k)))).then(() => self.clients.claim()));
});
self.addEventListener('fetch', e => {
  const req = e.request;
  if (req.method !== 'GET' || req.headers.has('range')) return;   // i file .pmtiles si leggono a pezzi: niente cache
  const url = new URL(req.url);

  // Tessere della mappa online: prima la memoria, poi internet
  if (url.hostname === 'tiles.openfreemap.org' && url.pathname.endsWith('.pbf')) {
    e.respondWith(caches.open(TILES).then(async c => {
      const hit = await c.match(req);
      if (hit) return hit;
      const res = await fetch(req);
      if (res.ok) c.put(req, res.clone());
      return res;
    }));
    return;
  }
  if (url.origin !== location.origin) return;

  // Pagina: prima internet (aggiornamenti), se manca usa la copia salvata
  if (req.mode === 'navigate' || url.pathname.endsWith('/index.html')) {
    e.respondWith(fetch(req).then(res => {
      const copy = res.clone(); caches.open(CACHE).then(c => c.put(req, copy)); return res;
    }).catch(() => caches.match(req, {ignoreSearch: true}).then(r => r || caches.match('./index.html'))));
    return;
  }
  // Librerie e caratteri: prima la memoria
  e.respondWith(caches.match(req).then(hit => hit || fetch(req).then(res => {
    if (res.ok) { const copy = res.clone(); caches.open(CACHE).then(c => c.put(req, copy)); }
    return res;
  })));
});
