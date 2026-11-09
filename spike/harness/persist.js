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
  const api = {
    // Copy now: the caller may transfer the same buffer to another thread right after this call.
    put(key, bytes) { const copy = new Int8Array(bytes); bytesWritten += copy.length; track(run('readwrite', s => s.put(copy, key))); },
    del(key) { track(run('readwrite', s => s.delete(key))); },
    delPrefix(prefix) { track(run('readwrite', s => s.delete(range(prefix)))); },
    /** All entries whose key starts with prefix, as [{k, b: Int8Array}]. */
    async load(prefix) {
      const [keys, vals] = await Promise.all([run('readonly', s => s.getAllKeys(range(prefix))), run('readonly', s => s.getAll(range(prefix)))]);
      return keys.map((k, i) => ({ k, b: vals[i] instanceof Int8Array ? vals[i] : new Int8Array(vals[i].buffer || vals[i]) }));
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
