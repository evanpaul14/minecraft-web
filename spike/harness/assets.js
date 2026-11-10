// Game assets that are not in the client jar (sounds.json, sounds, fonts, a few textures), from the local install via the dev
// server (/mc-assets, see serve.cjs). Java side: web.shim.WebAssets. The game reads them as a plain directory tree under
// /game/assets/<index key> (no --assetIndex, so no LinkFileSystem).
//  - small objects are fetched before boot and written into the file system (takePreloaded);
//  - sounds (377 MB) get empty placeholder files so reload-time existence checks pass, and their bytes are fetched on demand
//    (request -> takeReady, polled by Java once per client tick) before the game's own decoder opens them;
//  - lang files (91 MB, only en_us is used by default and it is in the jar) are left out.
globalThis.mcwebAssets = (() => {
  const LAZY = /^minecraft\/sounds\//, SKIP = /^minecraft\/lang\//;
  const hashes = new Map(), lazy = [], ready = [], inflight = new Map();
  let preloaded = [];
  const stats = { preloaded: 0, preloadBytes: 0, requested: 0, fetched: 0, fetchedBytes: 0, failed: 0, fetchMs: 0 };

  async function fetchObject(hash) {
    const r = await fetch('/mc-assets/o/' + hash);
    if (!r.ok) throw new Error('HTTP ' + r.status);
    return new Int8Array(await r.arrayBuffer());
  }

  async function boot() {
    const r = await fetch('/mc-assets/index');
    if (!r.ok) throw new Error('asset index: HTTP ' + r.status);
    const objects = (await r.json()).objects;
    const eager = [];
    for (const [key, o] of Object.entries(objects)) {
      if (!key.includes('/') || key.startsWith('icons/') || SKIP.test(key)) continue;
      hashes.set(key, o.hash);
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
    /** Index keys fetched on demand, '\n'-separated. */
    lazyKeys: () => lazy.join('\n'),
    /** Starts fetching an on-demand key; false if the key is not one. */
    request(key) {
      const hash = hashes.get(key);
      if (!hash || !LAZY.test(key)) return false;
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
