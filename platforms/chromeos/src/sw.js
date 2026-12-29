/* Solar ChromeOS 1.0.0 — service worker: offline app-shell cache (same-origin only; live tools stay live) */
const CACHE = 'solar-chromeos-1.0.0-shell-v1';
const SHELL = [
  './',
  './index.html',
  './og-image.png',
  './assets/og-image.png',
  './manifest.webmanifest',
  './styles/app.css',
  './styles/chromeos.css',
  './js/data/icons.js',
  './js/data/poses.js',
  './js/data/ideas.js',
  './js/data/news.js',
  './js/data/prompts.js',
  './js/data/i18n.js',
  './js/prepaint.js',
  './js/util.js',
  './js/store.js',
  './js/ui.js',
  './js/services/ai.js',
  './js/services/weather.js',
  './js/services/markets.js',
  './js/services/news.js',
  './js/services/search.js',
  './js/services/vision.js',
  './js/services/images.js',
  './js/services/tts.js',
  './js/services/coding.js',
  './js/views/cards.js',
  './js/views/chat.js',
  './js/views/explore.js',
  './js/views/headlines.js',
  './js/views/markets.js',
  './js/views/weather.js',
  './js/views/ideas.js',
  './js/views/tasks.js',
  './js/views/coding.js',
  './js/views/history.js',
  './js/views/settings.js',
  './js/views/welcome.js',
  './js/views/studio.js',
  './js/app.js',
  './assets/icons/icon-32.png',
  './assets/icons/icon-180.png',
  './assets/icons/icon-192.png',
  './assets/icons/icon-512.png',
  './assets/icons/maskable-192.png',
  './assets/icons/maskable-512.png',
  './assets/icons/apple-touch-icon.png',
  './assets/icons/favicon-32.png',
  './assets/icons/app_icon.svg',
  './assets/icons/app_icon_anonymous.svg',
  './assets/icons/app_icon_listening.svg',
  './assets/icons/app_icon_device.svg',
  './assets/icons/app_icon_painter.svg',
  './assets/icons/app_icon_reading_page.svg',
  './assets/icons/app_icon_thinking.svg',
  './assets/icons/app_icon_files.svg',
  './assets/icons/app_icon_writing.svg',
  './assets/icons/app_icon_think_pose.svg',
  './assets/poses/solar_pose_acorn.png',
  './assets/poses/solar_pose_back.png',
  './assets/poses/solar_pose_jump.png',
  './assets/poses/solar_pose_sleep.png',
  './assets/poses/solar_pose_think.png',
  './assets/poses/solar_pose_walk.png',
  './assets/poses/solar_pose_wave.png',
  './assets/fonts/bricolage.ttf',
  './assets/fonts/instrument.ttf'
];

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE).then((cache) => Promise.allSettled(SHELL.map((u) => cache.add(new Request(u, { cache: 'reload' })))) )
      .then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then((keys) => Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', (event) => {
  const req = event.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin) return; // live APIs & images always go to the network
  if (req.mode === 'navigate') {
    event.respondWith(
      fetch(req).then((res) => {
        const copy = res.clone();
        caches.open(CACHE).then((c) => c.put('./index.html', copy)).catch(() => {});
        return res;
      }).catch(() => caches.match('./index.html').then((m) => m || caches.match('./')))
    );
    return;
  }
  event.respondWith(
    caches.match(req).then((cached) => {
      const network = fetch(req).then((res) => {
        if (res && res.ok) { const copy = res.clone(); caches.open(CACHE).then((c) => c.put(req, copy)).catch(() => {}); }
        return res;
      }).catch(() => cached);
      return cached || network;
    })
  );
});
