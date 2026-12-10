/* Material Reader service worker — offline PWA shell.
 * Pre-caches the app shell on install. Every GET is network-first with a
 * cache fallback: fresh content deploys immediately while online, and the
 * whole reader (plus the CDN libraries it needs to import books) keeps
 * working with no internet at all. Cross-origin CDNs are passed through
 * by default and only cached when they respond successfully. */
const CACHE = 'material-reader-v1';
const SHELL = ['./', './index.html', './manifest.json', './icon.png'];
// pinned dependencies the reader needs offline (JSZip, pdf.js, Telegram, Lora)
const CDN_PREFIXES = [
  'https://cdnjs.cloudflare.com/',
  'https://telegram.org/',
  'https://fonts.googleapis.com/',
  'https://fonts.gstatic.com/'
];

self.addEventListener('install', event => {
  event.waitUntil(
    caches.open(CACHE).then(cache =>
      // best-effort per asset: one failing URL must not break the install
      Promise.all(SHELL.map(url =>
        fetch(url, { cache: 'reload' })
          .then(res => { if (res && (res.ok || res.type === 'opaque'))
            return cache.put(url, res); })
          .catch(() => {})
      ))
    ).then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', event => {
  event.waitUntil(
    caches.keys()
      .then(keys => Promise.all(
        keys.filter(k => k !== CACHE).map(k => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});

const mayCache = url =>
  url.origin === self.location.origin ||
  CDN_PREFIXES.some(prefix => url.href.startsWith(prefix));

self.addEventListener('fetch', event => {
  const req = event.request;
  if (req.method !== 'GET') return;                 // never touch POST etc.
  let url;
  try { url = new URL(req.url); } catch(e){ return; }

  event.respondWith(
    fetch(req)
      .then(res => {
        // network-first: serve fresh, refresh the cache for next time
        if (res && (res.ok || res.type === 'opaque') && mayCache(url)){
          const copy = res.clone();
          caches.open(CACHE)
            .then(cache => cache.put(req, copy))
            .catch(() => { /* quota/odd response — keep serving */ });
        }
        return res;
      })
      .catch(() =>
        // offline: cached copy, or the app shell for navigations
        caches.match(req).then(hit =>
          hit || (req.mode === 'navigate' ? caches.match('./index.html') : null))
      )
  );
});
