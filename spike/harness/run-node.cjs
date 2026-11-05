Error.stackTraceLimit = 200;
require('./teavm-runtime.js');
const path = require('path');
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
