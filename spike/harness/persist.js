// Persistent game files (worlds, options) in IndexedDB, used by the page and the server worker (Java side: web.shim.Persist).
// One object store, key -> bytes. Keys are 'vfs:<abs path>' (TeaVM's in-memory file system: level.dat, playerdata, options)
// and 'chan:<abs path>' (FileChannel-backed memory files: region files). Writes are fire-and-forget; readwrite transactions
// on the same store run in creation order, also across the page and the worker, so the last write wins.
globalThis.mcwebPersist = (() => {
  let dbp = null;
  const db = () => dbp || (dbp = new Promise((resolve, reject) => {
    const r = indexedDB.open('mcweb', 1);
    r.onupgradeneeded = () => r.result.createObjectStore('files');
    r.onsuccess = () => resolve(r.result);
    r.onerror = () => reject(r.error);
  }));
  const run = (mode, fn) => db().then(d => new Promise((resolve, reject) => {
    const t = d.transaction('files', mode), req = fn(t.objectStore('files'));
    t.oncomplete = () => resolve(req && req.result);
    t.onerror = t.onabort = () => reject(t.error);
  }));
  let pending = 0, failures = 0, bytesWritten = 0;
  const track = (p) => { pending++;
    return p.catch(e => { failures++; console.warn('[persist] write failed:', e && (e.message || e)); }).finally(() => pending--); };
  const range = (prefix) => IDBKeyRange.bound(prefix, prefix + '￿');
  // Diagnostics (?regioncheck on the page): checks a region file's header against its sectors, each chunk's start
  // (length, compression type, zlib/gzip magic). Returns null when fine, else a short description.
  const checkRegion = (b) => {
    const u = new Uint8Array(b.buffer, b.byteOffset, b.byteLength), be = (o) => ((u[o] << 24) | (u[o + 1] << 16) | (u[o + 2] << 8) | u[o + 3]) >>> 0;
    if (u.length === 0) return null;
    if (u.length < 8192) return 'short file ' + u.length;
    const bad = []; let n = 0;
    for (let i = 0; i < 1024; i++) {
      const e = be(i * 4), sec = e >>> 8, cnt = e & 255;
      if (e === 0) continue; n++;
      let why = null;
      if (cnt === 0) why = 'count 0';
      else if (sec < 2) why = 'in header';
      else if (sec * 4096 + 5 > u.length) why = 'past end'; // the last chunk is padded only on close
      else {
        const o = sec * 4096, len = be(o), type = u[o + 4];
        if (len === 0 || len > cnt * 4096) why = 'len ' + len;
        else if ((type & 127) === 2 && !(type & 128) && u[o + 5] !== 0x78) why = 'no zlib magic';
        else if (![1, 2, 3, 4].includes(type & 127)) why = 'type ' + type;
      }
      if (why) bad.push(i + ':' + why + ' e=' + e.toString(16));
    }
    return bad.length ? bad.length + '/' + n + ' bad (' + bad.slice(0, 4).join(', ') + ')' : null;
  };
  const checking = () => !!globalThis.mcwebRegionCheck;
  const check = (where, key, b) => {
    if (!checking() || !/\.mca$/.test(key)) return;
    const r = checkRegion(b), name = key.replace(/^chan:\/game\/saves\//, '');
    console.log('[regioncheck]', where, name, b.length, r || 'ok');
    if (!r) inflateAll(b).then(s => console.log('[regioncheck] inflate', where, name, s));
  };
  // Inflates every zlib chunk (DecompressionStream); returns "n ok" or the failing chunk indices.
  const inflateAll = async (b) => {
    const u = new Uint8Array(b.buffer, b.byteOffset, b.byteLength).slice(), be = (o) => ((u[o] << 24) | (u[o + 1] << 16) | (u[o + 2] << 8) | u[o + 3]) >>> 0;
    const bad = []; let n = 0;
    for (let i = 0; i < 1024; i++) {
      const e = be(i * 4), sec = e >>> 8;
      if (!e) continue;
      const o = sec * 4096, len = be(o);
      if (u[o + 4] !== 2) continue;
      n++;
      try {
        const s = new Blob([u.subarray(o + 5, o + 4 + len)]).stream().pipeThrough(new DecompressionStream('deflate'));
        await new Response(s).arrayBuffer();
      } catch (err) { bad.push(i + '@' + sec + '+' + len); }
    }
    return bad.length ? bad.length + '/' + n + ' FAIL (' + bad.slice(0, 6).join(', ') + ')' : n + ' ok';
  };
  const api = {
    checkRegion,
    // Copy now: the caller may transfer the same buffer to another thread right after this call.
    put(key, bytes) { const copy = new Int8Array(bytes); bytesWritten += copy.length; check('put', key, copy); track(run('readwrite', s => s.put(copy, key))); },
    del(key) { track(run('readwrite', s => s.delete(key))); },
    delPrefix(prefix) { track(run('readwrite', s => s.delete(range(prefix)))); },
    /** All entries whose key starts with prefix, as [{k, b: Int8Array}]. */
    async load(prefix) {
      // One transaction for both reads: a write committed between two separate ones would pair keys with the wrong values.
      let keysReq;
      const vals = await run('readonly', s => { keysReq = s.getAllKeys(range(prefix)); return s.getAll(range(prefix)); });
      const keys = keysReq.result;
      const out = keys.map((k, i) => ({ k, b: vals[i] instanceof Int8Array ? vals[i] : new Int8Array(vals[i].buffer || vals[i]) }));
      for (const e of out) check('load', e.k, e.b);
      return out;
    },
    /** Keys starting with prefix (no values). */
    keys(prefix) { return run('readonly', s => s.getAllKeys(range(prefix))); },
    /** Resolves once every write issued so far has completed or failed. */
    async settled() { while (pending > 0) await new Promise(r => setTimeout(r, 20)); },
    /** Entries loaded before the game starts (page: every 'vfs:' file), consumed once by Persist.restore(). */
    preloaded: [],
    takePreloaded() { const p = api.preloaded; api.preloaded = []; return p; },
    stats() { return { pending, failures, bytesWritten }; },
  };
  // Ask the browser not to evict the worlds under storage pressure (best effort; may be refused).
  if (globalThis.navigator && navigator.storage && navigator.storage.persist) navigator.storage.persist().catch(() => {});
  return api;
})();
