// Headless-Chrome driver over CDP (no extension needed). Usage: node tools/cdp-run.cjs [seconds=60] [out-prefix=build/cdp]
// Needs the dev server on :8099. Writes <prefix>.log (console + exceptions) and <prefix>.png (canvas screenshot).
const { spawn } = require('child_process'), fs = require('fs'), os = require('os'), path = require('path'), http = require('http');
const secs = +process.argv[2] || 60, prefix = process.argv[3] || 'build/cdp', port = 9333;
const chrome = '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome';
try { require('child_process').execSync('pkill -f remote-debugging-port=9333'); } catch {} // a stale Chrome on the port would silently host the run
const proc = spawn(chrome, ['--headless=new', '--enable-unsafe-webgpu', '--use-angle=metal', '--remote-debugging-port=' + port,
  '--user-data-dir=' + fs.mkdtempSync(path.join(os.tmpdir(), 'mcweb-')), '--window-size=1280,720', 'about:blank'], { stdio: 'ignore' });
const get = (u) => new Promise((res, rej) => http.get(u, r => { let d = ''; r.on('data', c => d += c); r.on('end', () => res(JSON.parse(d))); }).on('error', rej));
const sleep = ms => new Promise(r => setTimeout(r, ms));
(async () => {
  let targets; for (let i = 0; i < 50; i++) { try { targets = await get(`http://127.0.0.1:${port}/json`); break; } catch { await sleep(200); } }
  const ws = new WebSocket(targets.find(t => t.type === 'page').webSocketDebuggerUrl);
  await new Promise(r => ws.onopen = r);
  let excOn = false, excCount = 0; let id = 0; const pending = new Map(), lines = [];
  const send = (method, params = {}) => new Promise(r => { pending.set(++id, r); ws.send(JSON.stringify({ id, method, params })); });
  ws.onmessage = ev => { const m = JSON.parse(ev.data);
    if (m.id && pending.has(m.id)) { pending.get(m.id)(m.result); pending.delete(m.id); }
    else if (m.method === 'Runtime.consoleAPICalled') lines.push(m.params.type + ': ' + m.params.args.map(a => a.value ?? a.description ?? '').join(' '));
    else if (m.method === 'Runtime.exceptionThrown') lines.push('EXCEPTION: ' + (m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text));
    else if (m.method === 'Debugger.paused' && m.params.reason === 'exception' && excOn) { const top = (m.params.callFrames[0] || {}).functionName || ''; if (!/readAttributes|SystemReport|oshi|Narrator|XMLHttpRequest|rethrowJs|throwException|Request::|RealmsClient|XHRURL/.test(top + (m.params.callFrames[1] || {}).functionName) && excCount++ < (+process.env.EXC_MAX || 6)) lines.push('EXC-PAUSE ' + JSON.stringify(m.params.data && (m.params.data.description || m.params.data.value) || '').slice(0, 300) + '\n' + m.params.callFrames.slice(0, 30).map(f => '  ' + f.functionName + ' ' + (f.url||'').split('/').pop() + ':' + f.location.lineNumber).join('\n')); ws.send(JSON.stringify({ id: ++id, method: 'Debugger.resume' })); }
    else if (m.method === 'Debugger.paused') lines.push('PAUSED STACK:\n' + m.params.callFrames.slice(0, 40).map(f => '  ' + f.functionName + ' ' + (f.url||'').split('/').pop() + ':' + f.location.lineNumber + ':' + f.location.columnNumber).join('\n'));
    else if (m.method === 'Log.entryAdded') lines.push('log.' + m.params.entry.level + ': ' + m.params.entry.text); };
  await send('Runtime.enable'); await send('Log.enable'); await send('Page.enable'); await send('Debugger.enable');
  if (process.env.PRE) await send('Page.addScriptToEvaluateOnNewDocument', { source: process.env.PRE }); // e.g. PRE='globalThis.mcwebDiagnostics=1'
  if (process.env.VP) { const [w, h] = process.env.VP.split(',').map(Number); await send('Emulation.setDeviceMetricsOverride', { width: w, height: h, deviceScaleFactor: 1, mobile: false }); } // VP=1280,720 pins the viewport (canvas is 60vh)
  await send('Page.navigate', { url: 'http://localhost:8099/harness/index.html' });
  const flush = () => fs.writeFileSync(prefix + '.log', lines.join('\n') + '\n');
  for (let t = 0; t < secs; t += 5) { await sleep(5000); flush(); }
  // CLICK="x,y[;x,y...]" clicks page coords (CSS px) in turn, CLICK_WAIT secs (default 20) after each, before the screenshot.
  for (const c of (process.env.CLICK || '').split(';').filter(Boolean)) {
    const [x, y] = c.split(',').map(Number);
    if (process.env.PAUSE_EXC && c === process.env.CLICK.split(';').filter(Boolean).pop()) { excOn = true; await send('Debugger.setPauseOnExceptions', { state: 'all' }); } // PAUSE_EXC=1: log stacks of exceptions thrown after the last click
    await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y }); await sleep(500);
    await send('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button: 'left', buttons: 1, clickCount: 1 }); await sleep(100);
    await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x, y, button: 'left', clickCount: 1 });
    lines.push('CLICKED ' + x + ',' + y); await sleep((+process.env.CLICK_WAIT || 20) * 1000); flush();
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
  ws.send(JSON.stringify({ id: ++id, method: 'Debugger.pause' })); await sleep(3000);
  fs.writeFileSync(prefix + '.log', lines.join('\n') + '\n');
  console.log(lines.length, 'console lines ->', prefix + '.log');
  proc.kill(); try { require('child_process').execSync('pkill -f remote-debugging-port=9333'); } catch {} process.exit(0);
})();
