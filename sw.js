/* 圣诞树 PWA —— 离线缓存
 * 目标：首次联网加载完成后，断网也能完整打开。
 * 策略：安装时只预缓存"首屏必需"的小文件（快速 active）；
 *      手势模型与音乐等大件改为运行时缓存 —— 用过一次就进缓存，之后断网可用。
 */
'use strict';

var VERSION = 'xmas-v3';
var CORE = './index.html';

// 首屏必需（合计约 1MB）：装完立刻 active，用户几秒内看到树
var ASSETS = [
  './index.html',
  './manifest.webmanifest',
  './icon-192.png',
  './icon-512.png',
  './icon.png',
  './apple-touch-icon.png',
  './assets/hand/hand-worker.js',
  './assets/hand/vision_bundle.mjs'
];

// 大件（约 25MB）：不预缓存，首次实际用到时由 fetch 处理器自动落缓存
// 保留清单便于排查与页面侧预热
var DEFERRED = [
  './assets/hand/gesture_recognizer.task',
  './assets/hand/wasm/vision_wasm_internal.js',
  './assets/hand/wasm/vision_wasm_internal.wasm',
  './assets/hand/wasm/vision_wasm_nosimd_internal.js',
  './assets/hand/wasm/vision_wasm_nosimd_internal.wasm',
  './assets/audio/01_piano.mp3',
  './assets/audio/02_musicbox.mp3',
  './assets/audio/03_jazz.mp3',
  './assets/audio/04_waltz.mp3',
  './assets/audio/05_silentnight.mp3',
  './assets/audio/06_jingle.mp3',
  './assets/audio/07_merry_lawrence.mp3'
];

self.addEventListener('install', function (e) {
  e.waitUntil((async function () {
    var cache = await caches.open(VERSION);
    var failed = [];
    for (var i = 0; i < ASSETS.length; i++) {
      var url = ASSETS[i];
      try {
        var resp = await fetch(url, { cache: 'default' });
        if (!resp || !resp.ok) throw new Error('HTTP ' + (resp ? resp.status : 'none'));
        await cache.put(url, resp);
      } catch (err) {
        failed.push(url + ' :: ' + err.message);
      }
    }
    self.__precacheFailed = failed;
    if (failed.length) console.warn('[sw] 预缓存未完整：', failed);
    await self.skipWaiting();
  })());
});

self.addEventListener('activate', function (e) {
  e.waitUntil((async function () {
    var keys = await caches.keys();
    await Promise.all(keys.map(function (k) {
      if (k !== VERSION) return caches.delete(k);
    }));
    await self.clients.claim();
  })());
});

self.addEventListener('fetch', function (e) {
  var req = e.request;
  if (req.method !== 'GET') return;

  var url;
  try { url = new URL(req.url); } catch (err) { return; }
  if (url.origin !== self.location.origin) return;   // 跨域一律直通

  // 页面导航：优先缓存里的 index.html —— 这样断网时也能起来
  if (req.mode === 'navigate') {
    e.respondWith((async function () {
      var cache = await caches.open(VERSION);
      var hit = await cache.match(CORE);
      if (hit) return hit;
      try { return await fetch(req); } catch (err) { return new Response('离线且无缓存', { status: 503 }); }
    })());
    return;
  }

  e.respondWith((async function () {
    var cache = await caches.open(VERSION);
    var hit = await cache.match(req, { ignoreSearch: true });
    if (hit) return hit;
    try {
      var resp = await fetch(req);
      if (resp && resp.ok && resp.type === 'basic') cache.put(req, resp.clone());
      return resp;
    } catch (err) {
      return new Response('', { status: 504 });
    }
  })());
});

// 页面可以发消息让 SW 汇报预缓存失败项（排查用）
self.addEventListener('message', function (e) {
  if (e.data === 'precache-status' && e.source) {
    e.source.postMessage({ type: 'precache-status', failed: self.__precacheFailed || [] });
  }
});
