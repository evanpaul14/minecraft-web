Error.stackTraceLimit = 200;
require('./teavm-runtime.js');
require('./web-host.js'); // headless window/input host (globalThis.mcwebHost)
require('./shaderxlat.js'); // GLSL to WGSL (naga wasm); see tools/shaderxlat
mcwebShaderXlatInit(require('fs').readFileSync(require('path').join(__dirname, 'shaderxlat.wasm')));
const path = require('path');
if (process.env.MCWEB_DIAG) globalThis.mcwebDiagnostics = true; // game-state trace every 600 frames (web.shim.ReloadDiagnostics)
if (process.env.MCWEB_HOST_STATS) {
  // Counts calls into globalThis.mcwebHost and prints a table every few seconds of wall time (checked on each call, since the
  // main thread may never yield to timers).
  const counts = {}; let next = Date.now() + 5000;
  for (const k of Object.keys(mcwebHost)) {
    if (typeof mcwebHost[k] !== 'function') continue;
    const orig = mcwebHost[k].bind(mcwebHost);
    mcwebHost[k] = (...a) => {
      counts[k] = (counts[k] || 0) + 1;
      if (Date.now() > next) { next = Date.now() + 5000; console.log('[host-stats]', JSON.stringify(counts)); }
      return orig(...a);
    };
  }
}
const fs = require('fs');
// Game-jar resources: extract 26.3.jar into build/jar-extract first (unzip -o ... -d build/jar-extract).
const jarRoot = path.join(__dirname, '../build/jar-extract');
// Non-class resources of library jars (ICU4J's data files), extracted by hand: unzip <icu4j.jar> 'com/ibm/icu/*' -x '*.class' -d build/lib-extract
const libRoot = path.join(__dirname, '../build/lib-extract');
globalThis.mcwebResource = (p) => {
  if (process.env.MCWEB_TRACE_RES) console.log('[res]', p);
  for (const root of [jarRoot, libRoot]) {
    const f = path.join(root, p);
    if (!f.startsWith(root) || !fs.existsSync(f) || !fs.statSync(f).isFile()) continue;
    const b = fs.readFileSync(f);
    return new Int8Array(b.buffer, b.byteOffset, b.length);
  }
  return null;
};

let jarIndex = null;
globalThis.mcwebResourceIndex = () => {
  if (jarIndex === null) {
    const out = [];
    const walk = (dir, rel) => { for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
      const r = rel ? rel + '/' + e.name : e.name;
      if (e.isDirectory()) walk(path.join(dir, e.name), r); else out.push(r); } };
    walk(jarRoot, '');
    jarIndex = out.join('\n');
  }
  return jarIndex;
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
  const teavm = await TeaVM.wasmGC.load(path.join(__dirname, '../build', process.env.MCWEB_BUILD_DIR || 'web', 'wasm-gc/mcweb-spike.wasm'), {
    stackDeobfuscator: { enabled: true, infoLocation: 'external' },
    // JS WeakRef rejects null; java.lang.ref.WeakReference allows a null referent.
    installImports(imp) {
      const orig = imp.teavm.createWeakRef;
      imp.teavm.createWeakRef = (v, r, q) => v == null ? { deref() { return undefined; } } : orig(v, r, q);
    }
  });
  console.log('loaded in', ((performance.now() - t0) / 1000).toFixed(1), 's; exports:', Object.keys(teavm.exports).join(','));
  try { await teavm.exports.main(['--version',require('fs').readFileSync(require('path').join(__dirname,'../game-version'),'utf8').trim(),'--accessToken','0','--gameDir','/game','--assetsDir','/game/assets']); console.log('main returned'); }
  catch (e) { console.log('main threw:', e && (e.message || e)); console.log(e && e.stack); }
})();
