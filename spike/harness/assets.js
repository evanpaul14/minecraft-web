// Game assets that are not in the client jar (sounds.json, sounds, fonts, a few textures), from the local install via the dev
// server (/mc-assets, see serve.cjs). Java side: web.shim.WebAssets. The game reads them as a plain directory tree under
// /game/assets/<index key> (no --assetIndex, so no LinkFileSystem).
//  - small objects are fetched before boot and written into the file system (takePreloaded);
//  - sounds (377 MB) get empty placeholder files so reload-time existence checks pass, and their bytes are fetched on demand
//    (request -> takeReady, polled by Java once per client tick) before the game's own decoder opens them;
//  - lang files (142 files, 91 MB; en_us is in the jar) are fetched on demand too, but get no placeholders: a language the game
//    has not fetched is simply missing (English shows). The selected one is preloaded at boot (preloadLang), others are fetched
//    when picked (Java: LanguageManager.setSelected, the reload waits for it). The language list is the root pack.mcmeta.
//  - every fetched object is kept in the Cache API (content-addressed by hash, never stale), so later sessions read sounds,
//    fonts and lang files from the browser instead of the dev server; the index is cached too, as a fallback when offline.
globalThis.mcwebAssets = (() => {
  const LAZY = /^minecraft\/sounds\//, LANG = /^minecraft\/lang\//, CACHE = 'mcweb-assets-v1';
  const hashes = new Map(), lazy = [], ready = [], inflight = new Map();
  let preloaded = [];
  const stats = { preloaded: 0, preloadBytes: 0, requested: 0, fetched: 0, fetchedBytes: 0, failed: 0, fetchMs: 0, cacheHits: 0, cacheStores: 0 };
  let cachep = null;
  const cache = () => cachep || (cachep = (globalThis.caches ? caches.open(CACHE) : Promise.reject(new Error('no Cache API')))
    .catch(e => { console.warn('[assets] cache unavailable: ' + (e && e.message)); return null; }));

  async function fetchObject(hash) {
    const url = new URL('../mc-assets/o/' + hash, location.href).href, c = await cache();
    let r = c && await c.match(url).catch(() => undefined);
    if (r) stats.cacheHits++;
    else {
      r = await fetch(url);
      if (!r.ok) throw new Error('HTTP ' + r.status);
      if (c) { const copy = r.clone(); c.put(url, copy).then(() => stats.cacheStores++, e => console.warn('[assets] cannot cache ' + hash + ': ' + (e && e.message))); }
    }
    return new Int8Array(await r.arrayBuffer());
  }

  async function fetchIndex() {
    const url = new URL('../mc-assets/index', location.href).href, c = await cache();
    try {
      const r = await fetch(url);
      if (!r.ok) throw new Error('asset index: HTTP ' + r.status);
      if (c) await c.put(url, r.clone()).catch(() => {});
      return await r.json();
    } catch (e) {
      const r = c && await c.match(url);
      if (!r) throw e;
      console.warn('[assets] ' + e.message + '; using the cached index');
      return await r.json();
    }
  }

  async function boot() {
    const objects = (await fetchIndex()).objects;
    const eager = [];
    for (const [key, o] of Object.entries(objects)) {
      if ((!key.includes('/') && key !== 'pack.mcmeta') || key.startsWith('icons/')) continue;
      hashes.set(key, o.hash);
      if (LANG.test(key)) continue;
      if (LAZY.test(key)) lazy.push(key); else eager.push(key);
    }
    let next = 0;
    const worker = async () => {
      while (next < eager.length) {
        const key = eager[next++];
        try {
          const b = await fetchObject(hashes.get(key));
          preloaded.push({ k: key, b });
          stats.preloaded++; stats.preloadBytes += b.length;
        } catch (e) { console.warn('[assets] cannot preload ' + key + ': ' + e.message); }
      }
    };
    await Promise.all(Array.from({ length: 8 }, worker));
    return stats;
  }

  return {
    boot,
    stats: () => Object.assign({ inflight: inflight.size, queued: ready.length }, stats),
    /** [{k: index key, b: bytes}], once. */
    takePreloaded() { const p = preloaded; preloaded = []; return p; },
    /** Before the game starts: fetches the lang file of the language in the saved options (none for en_us, it is in the jar). */
    async preloadLang(code) {
      const key = 'minecraft/lang/' + code + '.json', hash = hashes.get(key);
      if (!hash || code === 'en_us') return false;
      try { const b = await fetchObject(hash); preloaded.push({ k: key, b }); stats.preloaded++; stats.preloadBytes += b.length; return true; }
      catch (e) { console.warn('[assets] cannot preload ' + key + ': ' + e.message); return false; }
    },
    /** Drops the cached objects (the next session fetches everything from the dev server again). */
    clearCache: () => globalThis.caches ? caches.delete(CACHE) : Promise.resolve(false),
    /** Index keys fetched on demand, '\n'-separated. */
    lazyKeys: () => lazy.join('\n'),
    /** Starts fetching an on-demand key; false if the key is not one. */
    request(key) {
      const hash = hashes.get(key);
      if (!hash || !(LAZY.test(key) || LANG.test(key))) return false;
      if (inflight.has(key)) return true;
      stats.requested++;
      const t0 = performance.now();
      inflight.set(key, fetchObject(hash).then(
        b => { stats.fetched++; stats.fetchedBytes += b.length; stats.fetchMs += performance.now() - t0; ready.push({ k: key, b }); },
        e => { stats.failed++; console.warn('[assets] cannot fetch ' + key + ': ' + e.message); ready.push({ k: key, b: null }); })
        .finally(() => inflight.delete(key)));
      return true;
    },
    /** Finished requests since the last call: [{k, b}] (b null on failure). */
    takeReady() { return ready.splice(0, ready.length); },
  };
})();
