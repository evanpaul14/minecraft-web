// The server worker: runs the same wasm module as the page with --mcweb-server (web.shim.ServerWorker), so world generation and
// server ticks happen on their own thread. The page sends {t:'boot', module, bundle} once, then packets, files and control
// messages through mcwebNet. Console output is forwarded to the page, which prints it with a [server] prefix.
importScripts('teavm-runtime.js', 'res-bundle.js');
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
self.onmessage = (e) => {
  const m = e.data;
  if (m.t === 'boot') boot(m); else mcwebNet.accept(m);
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
