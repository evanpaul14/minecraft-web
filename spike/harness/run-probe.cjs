Error.stackTraceLimit = 200;
require('./teavm-runtime.js');
(async () => {
  const teavm = await TeaVM.wasmGC.load(process.env.WASM || '/Users/evanpaul/VSCodeProjects/minecraft-web/spike/build/probe/wasm-gc/mcweb-spike.wasm', { stackDeobfuscator: { enabled: true, infoLocation: 'external' } });
  try { await teavm.exports.main(['--version',require('fs').readFileSync(require('path').join(__dirname,'../game-version'),'utf8').trim(),'--accessToken','0','--gameDir','/game','--assetsDir','/game/assets']); } catch (e) { console.log('threw', e && (e.message||e)); console.log(e && e.stack); }
})();
