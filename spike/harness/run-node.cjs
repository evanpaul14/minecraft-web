Error.stackTraceLimit = 200;
require('./teavm-runtime.js');
require('./web-host.js'); // headless window/input host (globalThis.mcwebHost)
const path = require('path');
const fs = require('fs');
// Game-jar resources: extract 26.3.jar into build/jar-extract first (unzip -o ... -d build/jar-extract).
const jarRoot = path.join(__dirname, '../build/jar-extract');
globalThis.mcwebResource = (p) => {
  if (process.env.MCWEB_TRACE_RES) console.log('[res]', p);
  const f = path.join(jarRoot, p);
  if (!f.startsWith(jarRoot) || !fs.existsSync(f) || !fs.statSync(f).isFile()) return null;
  const b = fs.readFileSync(f);
  return new Int8Array(b.buffer, b.byteOffset, b.length);
};

const { Worker, isMainThread } = require('worker_threads');
if (process.env.MCWEB_PAUSE_MS) {
  const w = new Worker(`
    const inspector = require('inspector'); const s = new inspector.Session(); s.connectToMainThread();
    s.on('Debugger.paused', m => { const fr = m.params.callFrames.slice(0, 40).map(f => f.functionName + ' ' + f.url.split('/').pop() + ':' + f.location.lineNumber);
      require('fs').writeFileSync(process.env.MCWEB_PAUSE_OUT, fr.join('\\n')); process.exit(0); });
    s.post('Debugger.enable', () => setTimeout(() => s.post('Debugger.pause'), +process.env.MCWEB_PAUSE_MS));
  `, { eval: true }); w.on('error', e => console.log('WORKER ERR', e));
}
(async () => {
  const t0 = performance.now();
  const teavm = await TeaVM.wasmGC.load(path.join(__dirname, '../build/web/wasm-gc/mcweb-spike.wasm'), {
    stackDeobfuscator: { enabled: true, infoLocation: 'external' },
    // JS WeakRef rejects null; java.lang.ref.WeakReference allows a null referent.
    installImports(imp) {
      const orig = imp.teavm.createWeakRef;
      imp.teavm.createWeakRef = (v, r, q) => v == null ? { deref() { return undefined; } } : orig(v, r, q);
    }
  });
  console.log('loaded in', ((performance.now() - t0) / 1000).toFixed(1), 's; exports:', Object.keys(teavm.exports).join(','));
  try { await teavm.exports.main(['--version','26.3','--accessToken','0','--gameDir','/game','--assetsDir','/game/assets']); console.log('main returned'); }
  catch (e) { console.log('main threw:', e && (e.message || e)); console.log(e && e.stack); }
})();
