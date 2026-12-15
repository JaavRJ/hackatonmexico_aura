// Service worker de AURA Negocio: guarda la cascara para abrir sin red; la API siempre va a la red.
const CACHE = "aura-negocio-v5";
const SHELL = ["./", "qr.js", "/static/aura/aura.css", "/static/aura/aura.js", "/static/aura/fonts/fraunces-500.woff2", "/static/aura/fonts/fraunces-600.woff2", "/static/aura/fonts/fraunces-500-italic.woff2", "/static/aura/fonts/atkinson-400.woff2", "/static/aura/fonts/atkinson-700.woff2", "manifest.webmanifest", "icon-192.png", "icon-512.png", "apple-touch-icon.png"];
self.addEventListener("install", e => { e.waitUntil(caches.open(CACHE).then(c => c.addAll(SHELL)).then(() => self.skipWaiting())); });
self.addEventListener("activate", e => {
  e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim()));
});
self.addEventListener("fetch", e => {
  const u = new URL(e.request.url);
  if (e.request.method !== "GET" || u.origin !== location.origin || u.pathname.startsWith("/api/") || u.pathname.startsWith("/negocios")) return;
  e.respondWith(fetch(e.request).then(r => {
    if (r.ok) { const copy = r.clone(); caches.open(CACHE).then(c => c.put(e.request, copy)); }
    return r;
  }).catch(() => caches.match(e.request).then(m => m || caches.match("./"))));
});
