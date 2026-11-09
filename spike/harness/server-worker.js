// The server worker: runs the same wasm module as the page with --mcweb-server (web.shim.ServerWorker), so world generation and
// server ticks happen on their own thread. The page sends {t:'boot', module, bundle} once, then packets, files and control
// messages through mcwebNet. Console output is forwarded to the page, which prints it with a [server] prefix.
importScripts('teavm-runtime.js', 'res-bundle.js', 'persist.js');
Error.stackTraceLimit = 400;
for (const k of ['log', 'warn', 'error']) {
  console[k] = (...a) => postMessage({ t: 'log', k, s: a.map(v => (v && v.stack) || String(v)).join(' ') });
}
// No network for the game, as on the page: fail cross-origin XHR at once instead of waiting on blocked synchronous requests.
(() => { const open = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function (m, u, ...r) {
    if (new URL(u, location.href).origin !== location.origin) throw new Error('network disabled: ' + u);
    return open.call(this, m, u, ...r); }; })();
self.addEventListener('error', e => console.error('worker error:', e.message));
self.addEventListener('unhandledrejection', e => console.error('worker unhandled rejection:', e.reason && (e.reason.stack || e.reason)));
globalThis.mcwebNet = mcwebMakeNet(self);
// A world opens with a 'begin' control message, then the page's copies of its files, then 'start'. The world's saved files
// (region files above all) come from IndexedDB: everything after 'begin' waits until they are loaded, and they are queued
// before the page's files, which win where both exist.
let gate = null;
const deliver = (m) => {
  if (m.t === 'ctl' && /"type":"begin"/.test(m.j)) {
    const root = JSON.parse(m.j).root.replace(/\/$/, '') + '/', held = [];
    mcwebNet.accept(m);
    const t0 = performance.now();
    gate = held;
    Promise.all([mcwebPersist.load('chan:' + root), mcwebPersist.load('vfs:' + root)])
      .then(([chan, vfs]) => {
        let bytes = 0;
        for (const e of chan.concat(vfs)) { bytes += e.b.length; mcwebNet.accept({ t: 'file', p: e.k, b: e.b }); }
        console.log('[persist] loaded', chan.length + vfs.length, 'saved files of', root, '(' + (bytes >> 10), 'KB) in',
          Math.round(performance.now() - t0), 'ms');
      })
      .catch(err => console.warn('[persist] cannot load', root, err && (err.message || err)))
      .finally(() => { gate = null; for (const h of held) deliver(h); });
    return;
  }
  if (gate) gate.push(m); else mcwebNet.accept(m);
};
self.onmessage = (e) => {
  const m = e.data;
  if (m.t === 'boot') boot(m); else deliver(m);
};
async function boot({ module, bundle, diagnostics }) {
  const t0 = performance.now();
  globalThis.mcwebDiagnostics = diagnostics;
  console.log('resource bundle:', mcwebInstallBundle(bundle), 'files');
  const teavm = await TeaVM.wasmGC.load(module, {
    installImports(imp) { // JS WeakRef rejects null; java.lang.ref.WeakReference allows a null referent.
      const orig = imp.teavm.createWeakRef;
      imp.teavm.createWeakRef = (v, r, q) => v == null ? { deref() { return undefined; } } : orig(v, r, q);
    }
  });
  console.log('instantiated in', ((performance.now() - t0) / 1000).toFixed(1), 's');
  try {
    await teavm.exports.main(['--mcweb-server']);
    console.log('server main returned');
  } catch (e) {
    console.error('server main threw:', e && (e.message || e), '\n', e && e.stack);
  }
}
