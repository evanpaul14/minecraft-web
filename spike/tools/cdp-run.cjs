// Headless-Chrome driver over CDP (no extension needed). Usage: node tools/cdp-run.cjs [seconds=60] [out-prefix=build/cdp]
// Needs the dev server on :8099. Writes <prefix>.log (console + exceptions) and <prefix>.png (canvas screenshot).
const { spawn } = require('child_process'), fs = require('fs'), os = require('os'), path = require('path'), http = require('http');
const secs = +process.argv[2] || 60, prefix = process.argv[3] || 'build/cdp', port = 9333;
const chrome = '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome';
try { require('child_process').execSync('pkill -f remote-debugging-port=9333'); } catch {} // a stale Chrome on the port would silently host the run
// Each run gets a throwaway Chrome profile (100+ MB). Sweep leftovers from crashed runs first, and always remove ours on exit,
// otherwise they pile up in $TMPDIR until the disk is full.
for (const d of fs.readdirSync(os.tmpdir())) if (d.startsWith('mcweb-')) fs.rmSync(path.join(os.tmpdir(), d), { recursive: true, force: true });
const profileDir = fs.mkdtempSync(path.join(os.tmpdir(), 'mcweb-'));
const cleanup = () => { try { require('child_process').execSync('pkill -f remote-debugging-port=9333'); } catch {} try { fs.rmSync(profileDir, { recursive: true, force: true }); } catch {} };
process.on('exit', cleanup);
for (const sig of ['SIGINT', 'SIGTERM', 'SIGHUP']) process.on(sig, () => process.exit(1));
process.on('uncaughtException', e => { console.error(e); process.exit(1); });
const proc = spawn(chrome, ['--headless=new', '--enable-unsafe-webgpu', '--use-angle=metal', '--remote-debugging-port=' + port,
  '--user-data-dir=' + profileDir, '--window-size=1280,720', 'about:blank'], { stdio: 'ignore' });
const get = (u) => new Promise((res, rej) => http.get(u, r => { let d = ''; r.on('data', c => d += c); r.on('end', () => res(JSON.parse(d))); }).on('error', rej));
const sleep = ms => new Promise(r => setTimeout(r, ms));
(async () => {
  let targets; for (let i = 0; i < 50; i++) { try { targets = await get(`http://127.0.0.1:${port}/json`); break; } catch { await sleep(200); } }
  const ws = new WebSocket(targets.find(t => t.type === 'page').webSocketDebuggerUrl);
  await new Promise(r => ws.onopen = r);
  let sampling = false, excOn = false, excCount = 0; let id = 0; const pending = new Map(), lines = [];
  const send = (method, params = {}) => new Promise(r => { pending.set(++id, r); ws.send(JSON.stringify({ id, method, params })); });
  ws.onmessage = ev => { const m = JSON.parse(ev.data);
    if (m.id && pending.has(m.id)) { pending.get(m.id)(m.result); pending.delete(m.id); }
    else if (m.method === 'Runtime.consoleAPICalled') lines.push(m.params.type + ': ' + m.params.args.map(a => a.value ?? a.description ?? '').join(' '));
    else if (m.method === 'Runtime.exceptionThrown') lines.push('EXCEPTION: ' + (m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text));
    else if (m.method === 'Debugger.paused' && m.params.reason === 'exception' && excOn) { const top = (m.params.callFrames[0] || {}).functionName || ''; if (process.env.EXC_ALL || !/readAttributes|SystemReport|oshi|Narrator|XMLHttpRequest|rethrowJs|throwException|Request::|RealmsClient|XHRURL/.test(top + (m.params.callFrames[1] || {}).functionName) && excCount++ < (+process.env.EXC_MAX || 6)) lines.push('EXC-PAUSE ' + JSON.stringify(m.params.data && (m.params.data.description || m.params.data.value) || '').slice(0, 300) + '\n' + m.params.callFrames.slice(0, +process.env.EXC_DEPTH || 30).map(f => '  ' + f.functionName + ' ' + (f.url||'').split('/').pop() + ':' + f.location.lineNumber).join('\n')); ws.send(JSON.stringify({ id: ++id, method: 'Debugger.resume' })); }
    else if (m.method === 'Debugger.paused' && sampling) { lines.push('SAMPLE ' + m.params.callFrames.slice(0, 14).map(f => f.functionName.replace(/^\$/, '')).join(' < ')); ws.send(JSON.stringify({ id: ++id, method: 'Debugger.resume' })); }
    else if (m.method === 'Debugger.paused') lines.push('PAUSED STACK:\n' + m.params.callFrames.slice(0, 40).map(f => '  ' + f.functionName + ' ' + (f.url||'').split('/').pop() + ':' + f.location.lineNumber + ':' + f.location.columnNumber).join('\n'));
    else if (m.method === 'Log.entryAdded') lines.push('log.' + m.params.entry.level + ': ' + m.params.entry.text); };
  await send('Runtime.enable'); await send('Log.enable'); await send('Page.enable'); await send('Debugger.enable');
  if (process.env.WAIT_FOR && !/mcwebDiagnostics/.test(process.env.PRE || '')) process.env.PRE = (process.env.PRE || '') + ';globalThis.mcwebDiagnostics=1';
  if (process.env.PRE) await send('Page.addScriptToEvaluateOnNewDocument', { source: process.env.PRE }); // e.g. PRE='globalThis.mcwebDiagnostics=1'
  if (process.env.VP) { const [w, h] = process.env.VP.split(',').map(Number); await send('Emulation.setDeviceMetricsOverride', { width: w, height: h, deviceScaleFactor: 1, mobile: false }); } // VP=1280,720 pins the viewport (canvas is 60vh)
  if (process.env.PAUSE_EXC === 'boot') { excOn = true; await send('Debugger.setPauseOnExceptions', { state: 'all' }); } // PAUSE_EXC=boot: log exception stacks from the very start of boot
  await send('Page.navigate', { url: 'http://localhost:8099/harness/index.html' });
  const flush = () => fs.writeFileSync(prefix + '.log', lines.join('\n') + '\n');
  // WAIT_FOR="re1;re2;..." makes the waits event-driven: boot ends when the log shows BOOT_FOR (default the onboarding screen) instead of after
  // `secs`, and the wait after click i ends as soon as a console line matching re_i appears (CLICK_WAIT / secs stay the timeouts).
  // The screen name comes from the [diag] lines, so WAIT_FOR switches diagnostics on. Example: WAIT_FOR="TitleScreen;CreateWorldScreen;Preparing spawn area".
  const waitFor = (process.env.WAIT_FOR || '').split(';').filter(Boolean);
  const waitLog = async (re, timeoutSecs, from) => { const rx = new RegExp(re); for (let t = 0; t < timeoutSecs; t += 2) { if (lines.slice(from).some(l => rx.test(l))) return true; await sleep(2000); if (t % 20 === 0) flush(); } return false; }; // flushes every 20 s so long waits can be followed in <prefix>.log
  if (waitFor.length) { if (!await waitLog(process.env.BOOT_FOR || 'AccessibilityOnboardingScreen', secs, 0)) lines.push('WAIT timeout: boot'); await sleep(2000); flush(); }
  else for (let t = 0; t < secs; t += 5) { await sleep(5000); flush(); }
  // CLICK="x,y[;x,y...]" clicks page coords (CSS px) in turn, CLICK_WAIT secs (default 20) after each, before the screenshot.
  let clickIdx = 0;
  for (const c of (process.env.CLICK || '').split(';').filter(Boolean)) {
    const [x, y] = c.split(',').map(Number);
    if (process.env.PAUSE_EXC && process.env.PAUSE_EXC !== 'late' && c === process.env.CLICK.split(';').filter(Boolean).pop()) { excOn = true; await send('Debugger.setPauseOnExceptions', { state: 'all' }); } // PAUSE_EXC=1: log stacks of exceptions thrown after the last click
    await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y }); await sleep(500);
    await send('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button: 'left', buttons: 1, clickCount: 1 }); await sleep(100);
    await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x, y, button: 'left', clickCount: 1 });
    lines.push('CLICKED ' + x + ',' + y); const from = lines.length, ci = clickIdx++, to = +process.env.CLICK_WAIT || 20;
    if (waitFor[ci]) { if (!await waitLog(waitFor[ci], to, from)) lines.push('WAIT timeout: ' + waitFor[ci]); } else await sleep(to * 1000);
    if (process.env.PAUSE_EXC === 'late' && c === process.env.CLICK.split(';').filter(Boolean).pop()) { excOn = true; await send('Debugger.setPauseOnExceptions', { state: 'all' }); } // PAUSE_EXC=late: start pausing only after the last click's wait (WAIT_FOR) ended
    flush();
  }
  const shot = await Promise.race([send('Page.captureScreenshot', { format: 'png' }), sleep(15000).then(() => null)]);
  if (shot) fs.writeFileSync(prefix + '.png', Buffer.from(shot.data, 'base64')); else lines.push('NOTE: screenshot timed out (main thread busy)');
  if (process.env.EVAL) {
    const r = await Promise.race([send('Runtime.evaluate', { expression: process.env.EVAL, awaitPromise: true, returnByValue: true }), sleep(20000).then(() => null)]);
    lines.push('EVAL: ' + (r ? JSON.stringify(r.result && (r.result.value ?? r.result.description) ) : 'timed out'));
  }
  if (process.env.DUMP) {
    const r = await Promise.race([send('Runtime.evaluate', { expression: `mcwebDumpTex(${JSON.stringify(process.env.DUMP)}, ${+process.env.DUMP_MIP || 0})`, awaitPromise: true, returnByValue: true }), sleep(20000).then(() => null)]);
    for (const t of (r && r.result && r.result.value) || []) { const f = `${prefix}-tex${t.id}-${t.label.replace(/\W+/g, '_')}-${t.w}x${t.h}.png`; fs.writeFileSync(f, Buffer.from(t.png.split(',')[1], 'base64')); lines.push('DUMPED ' + f); }
    if (!r) lines.push('NOTE: texture dump timed out');
  }
  if (waitFor.length > clickIdx) { const re = waitFor[clickIdx]; if (!await waitLog(re, +process.env.FINAL_WAIT || +process.env.CLICK_WAIT || 20, 0)) lines.push('WAIT timeout: ' + re); } // extra entry: wait for the end state (searches the whole log)
  if (waitFor.length > clickIdx) { const end = await Promise.race([send('Page.captureScreenshot', { format: 'png' }), sleep(15000).then(() => null)]); if (end) fs.writeFileSync(prefix + '-end.png', Buffer.from(end.data, 'base64')); } // end-state screenshot
  if (+process.env.SAMPLE) { sampling = true; for (let i = 0; i < +process.env.SAMPLE; i++) { await send('Debugger.pause'); await sleep(700 + (i * 137) % 500); } sampling = false; await sleep(500); } // SAMPLE=n: n stack samples at varying intervals ('SAMPLE' lines), to see which fibers are running
  ws.send(JSON.stringify({ id: ++id, method: 'Debugger.pause' })); await sleep(3000);
  fs.writeFileSync(prefix + '.log', lines.join('\n') + '\n');
  console.log(lines.length, 'console lines ->', prefix + '.log');
  proc.kill(); try { require('child_process').execSync('pkill -f remote-debugging-port=9333'); } catch {} process.exit(0);
})();
