// Headless-Chrome driver over CDP (no extension needed). Usage: node tools/cdp-run.cjs [seconds=60] [out-prefix=build/cdp]
// Needs the dev server on :8099 (BASE=http://host:port/ for another). Writes <prefix>.log (console + exceptions) and <prefix>.png (canvas screenshot).
const { spawn } = require('child_process'), fs = require('fs'), os = require('os'), path = require('path'), http = require('http');
const secs = +process.argv[2] || 60, prefix = process.argv[3] || 'build/cdp', port = 9333;
const chrome = '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome';
try { require('child_process').execSync('pkill -f remote-debugging-port=9333'); } catch {} // a stale Chrome on the port would silently host the run
// Each run gets a throwaway Chrome profile (100+ MB). Sweep leftovers from crashed runs first, and always remove ours on exit,
// otherwise they pile up in $TMPDIR until the disk is full.
// PROFILE=dir keeps a named profile instead (IndexedDB worlds survive between runs; delete the dir yourself when done).
for (const d of fs.readdirSync(os.tmpdir())) if (d.startsWith('mcweb-')) fs.rmSync(path.join(os.tmpdir(), d), { recursive: true, force: true });
const keepProfile = !!process.env.PROFILE;
const profileDir = keepProfile ? path.resolve(process.env.PROFILE) : fs.mkdtempSync(path.join(os.tmpdir(), 'mcweb-'));
if (keepProfile) fs.mkdirSync(profileDir, { recursive: true });
const cleanup = () => { try { require('child_process').execSync('pkill -f remote-debugging-port=9333'); } catch {} if (!keepProfile) try { fs.rmSync(profileDir, { recursive: true, force: true }); } catch {} };
process.on('exit', cleanup);
for (const sig of ['SIGINT', 'SIGTERM', 'SIGHUP']) process.on(sig, () => process.exit(1));
process.on('uncaughtException', e => { console.error(e); process.exit(1); });
// JSFLAGS="..." passes V8 flags (--js-flags), e.g. for JSPI builds: "--stack-size=4000 --experimental-wasm-growable-stacks".
// HEADED=1 opens a real Chrome window instead of headless (for what headless refuses: fullscreen, pointer lock). CDP input
// events count as user activation there.
// CHROME_LOG=file keeps Chrome's stdout/stderr (V8 output such as JSFLAGS=--trace-gc lands there).
// Runs are muted (--mute-audio: WebAudio still runs, nothing reaches the speakers); AUDIO=1 unmutes, for audio tests.
const proc = spawn(chrome, [...(process.env.HEADED ? ['--no-first-run', '--no-default-browser-check'] : ['--headless=new']), '--enable-unsafe-webgpu', '--autoplay-policy=no-user-gesture-required', '--use-angle=metal', '--remote-debugging-port=' + port,
  ...(process.env.AUDIO ? [] : ['--mute-audio']), '--user-data-dir=' + profileDir, '--window-size=1280,720', ...(process.env.JSFLAGS ? ['--js-flags=' + process.env.JSFLAGS] : []), 'about:blank'], { stdio: process.env.CHROME_LOG ? ['ignore', fs.openSync(process.env.CHROME_LOG, 'w'), fs.openSync(process.env.CHROME_LOG, 'a')] : 'ignore' });
const get = (u) => new Promise((res, rej) => http.get(u, r => { let d = ''; r.on('data', c => d += c); r.on('end', () => res(JSON.parse(d))); }).on('error', rej));
const sleep = ms => new Promise(r => setTimeout(r, ms));
(async () => {
  let targets; for (let i = 0; i < 50; i++) { try { targets = await get(`http://127.0.0.1:${port}/json`); break; } catch { await sleep(200); } }
  const ws = new WebSocket(targets.find(t => t.type === 'page').webSocketDebuggerUrl);
  await new Promise(r => ws.onopen = r);
  let sampling = false, excOn = false, excCount = 0; let id = 0; const pending = new Map(), lines = [];
  const send = (method, params = {}, sessionId) => new Promise(r => { pending.set(++id, r); ws.send(JSON.stringify(sessionId ? { id, method, params, sessionId } : { id, method, params })); });
  let workerSession = null;
  // THROTTLE=n: CPU throttling (Emulation.setCPUThrottlingRate) on the page and the server worker, n times slower: a rough
  // stand-in for weak devices (THROTTLE=4 for a 4-core Chromebook on an M-series Mac). Add ?lowend=1 to the page for its defaults.
  const throttle = +process.env.THROTTLE || 0;
  let snapSink = null; // chunk consumer while a heapsnap step runs
  ws.onmessage = ev => { const m = JSON.parse(ev.data);
    if (m.method === 'HeapProfiler.addHeapSnapshotChunk') { if (snapSink) snapSink(m.params.chunk); return; }
    if (m.id && pending.has(m.id)) { pending.get(m.id)(m.result || (m.error && { error: m.error })); pending.delete(m.id); }
    else if (m.method === 'Target.attachedToTarget') { if (m.params.targetInfo.type === 'worker' && !workerSession) { workerSession = m.params.sessionId; lines.push('WORKER attached ' + m.params.targetInfo.url);
        if (throttle) send('Emulation.setCPUThrottlingRate', { rate: throttle }, workerSession).then(r => lines.push('WORKER throttle x' + throttle + (r && r.error ? ' failed: ' + r.error.message : ''))); }
      if (m.params.waitingForDebugger) ws.send(JSON.stringify({ id: ++id, method: 'Runtime.runIfWaitingForDebugger', sessionId: m.params.sessionId })); }
    else if (m.sessionId) {} // other events from the worker session (its console is forwarded through the page anyway)
    else if (m.method === 'Runtime.consoleAPICalled') lines.push(m.params.type + ': ' + m.params.args.map(a => a.value ?? a.description ?? '').join(' '));
    else if (m.method === 'Runtime.exceptionThrown') lines.push('EXCEPTION: ' + (m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text));
    else if (m.method === 'Debugger.paused' && m.params.reason === 'exception' && excOn) { const top = (m.params.callFrames[0] || {}).functionName || ''; if (process.env.EXC_ALL || !/readAttributes|SystemReport|oshi|Narrator|XMLHttpRequest|rethrowJs|throwException|Request::|RealmsClient|XHRURL/.test(top + (m.params.callFrames[1] || {}).functionName) && excCount++ < (+process.env.EXC_MAX || 6)) lines.push('EXC-PAUSE ' + JSON.stringify(m.params.data && (m.params.data.description || m.params.data.value) || '').slice(0, 300) + '\n' + m.params.callFrames.slice(0, +process.env.EXC_DEPTH || 30).map(f => '  ' + f.functionName + ' ' + (f.url||'').split('/').pop() + ':' + f.location.lineNumber).join('\n')); ws.send(JSON.stringify({ id: ++id, method: 'Debugger.resume' })); }
    else if (m.method === 'Debugger.paused' && sampling) { lines.push('SAMPLE ' + m.params.callFrames.slice(0, 14).map(f => f.functionName.replace(/^\$/, '')).join(' < ')); ws.send(JSON.stringify({ id: ++id, method: 'Debugger.resume' })); }
    else if (m.method === 'Debugger.paused') lines.push('PAUSED STACK:\n' + m.params.callFrames.slice(0, 40).map(f => '  ' + f.functionName + ' ' + (f.url||'').split('/').pop() + ':' + f.location.lineNumber + ':' + f.location.columnNumber).join('\n'));
    else if (m.method === 'Log.entryAdded') lines.push('log.' + m.params.entry.level + ': ' + m.params.entry.text); };
  await send('Runtime.enable'); await send('Log.enable'); await send('Page.enable'); await send('Debugger.enable');
  // WPROF="re0;re1;...": CPU-profile the server worker from the first log line matching re0 to the one matching re1, then re1..re2, and so on.
  // Each segment writes <prefix>-wprof<i>.txt (top functions by self and total time) and <prefix>-wprof<i>.cpuprofile (open in DevTools).
  const wprof = (process.env.WPROF || '').split(';').filter(Boolean);
  if (throttle) { const r = await send('Emulation.setCPUThrottlingRate', { rate: throttle }); lines.push('page throttle x' + throttle + (r && r.error ? ' failed: ' + r.error.message : '')); }
  if (wprof.length || process.env.WORKER || throttle) await send('Target.setAutoAttach', { autoAttach: true, waitForDebuggerOnStart: false, flatten: true });
  const summarize = (p, label) => {
    const byId = new Map(p.nodes.map(n => [n.id, n])), self = new Map(), total = new Map(), dt = new Map();
    const name = n => (n.callFrame.functionName || '(anon)').replace(/^\$/, '');
    for (let i = 0; i < p.samples.length; i++) dt.set(p.samples[i], (dt.get(p.samples[i]) || 0) + (p.timeDeltas[i + 1] ?? 0));
    const walk = (n, onPath) => { const nm = name(n), t = dt.get(n.id) || 0; self.set(nm, (self.get(nm) || 0) + t);
      const added = !onPath.has(nm); if (added) onPath.add(nm);
      let sub = t; for (const c of n.children || []) sub += walk(byId.get(c), onPath);
      if (added) { onPath.delete(nm); total.set(nm, (total.get(nm) || 0) + sub); } return sub; };
    const all = walk(byId.get(p.nodes[0].id), new Set());
    const fmt = m => [...m].sort((a, b) => b[1] - a[1]).slice(0, 120).map(([k, v]) => (v / 1000).toFixed(0).padStart(8) + ' ms ' + (100 * v / all).toFixed(1).padStart(5) + '%  ' + k).join('\n');
    return `${label}\ntotal ${(all / 1000).toFixed(0)} ms\n\n== self ==\n${fmt(self)}\n\n== total (inclusive) ==\n${fmt(total)}\n`;
  };
  if (wprof.length) (async () => {
    for (let i = 0; i < wprof.length; i++) {
      const rx = new RegExp(wprof[i]); while (!lines.some(l => rx.test(l))) await sleep(500);
      if (i > 0) { const r = await send('Profiler.stop', {}, workerSession); if (r && r.profile) {
        fs.writeFileSync(`${prefix}-wprof${i}.cpuprofile`, JSON.stringify(r.profile)); fs.writeFileSync(`${prefix}-wprof${i}.txt`, summarize(r.profile, wprof[i - 1] + ' -> ' + wprof[i]));
        lines.push(`WPROF segment ${i} written (${wprof[i - 1]} -> ${wprof[i]})`); } else lines.push('WPROF stop failed ' + JSON.stringify(r)); }
      if (i < wprof.length - 1) { if (!workerSession) { lines.push('WPROF: no worker attached'); return; }
        await send('Profiler.enable', {}, workerSession); await send('Profiler.setSamplingInterval', { interval: 2000 }, workerSession);
        const r = await send('Profiler.start', {}, workerSession); lines.push('WPROF segment ' + (i + 1) + ' started at ' + wprof[i] + (r && r.error ? ' ERROR ' + JSON.stringify(r.error) : '')); }
    }
  })();
  // PPROF="re0;re1;...": the same for the page (main thread): <prefix>-pprof<i>.txt / .cpuprofile.
  const pprof = (process.env.PPROF || '').split(';').filter(Boolean);
  if (pprof.length) (async () => {
    await send('Profiler.enable'); await send('Profiler.setSamplingInterval', { interval: 1000 });
    for (let i = 0; i < pprof.length; i++) {
      const rx = new RegExp(pprof[i]); while (!lines.some(l => !l.startsWith('POST ') && rx.test(l))) await sleep(500);
      if (i > 0) { const r = await send('Profiler.stop'); if (r && r.profile) {
        fs.writeFileSync(`${prefix}-pprof${i}.cpuprofile`, JSON.stringify(r.profile)); fs.writeFileSync(`${prefix}-pprof${i}.txt`, summarize(r.profile, pprof[i - 1] + ' -> ' + pprof[i]));
        lines.push(`PPROF segment ${i} written (${pprof[i - 1]} -> ${pprof[i]})`); } else lines.push('PPROF stop failed ' + JSON.stringify(r)); }
      if (i < pprof.length - 1) { await send('Profiler.start'); lines.push('PPROF segment ' + (i + 1) + ' started at ' + pprof[i]); }
    }
  })();
  if (process.env.WAIT_FOR && !/mcwebDiagnostics/.test(process.env.PRE || '')) process.env.PRE = (process.env.PRE || '') + ';globalThis.mcwebDiagnostics=1';
  if (process.env.PRE) await send('Page.addScriptToEvaluateOnNewDocument', { source: process.env.PRE }); // e.g. PRE='globalThis.mcwebDiagnostics=1'
  if (process.env.VP) { const [w, h] = process.env.VP.split(',').map(Number); await send('Emulation.setDeviceMetricsOverride', { width: w, height: h, deviceScaleFactor: 1, mobile: false }); } // VP=1280,720 pins the viewport (canvas is 60vh)
  if (process.env.PAUSE_EXC === 'boot') { excOn = true; await send('Debugger.setPauseOnExceptions', { state: 'all' }); } // PAUSE_EXC=boot: log exception stacks from the very start of boot
  // The game page runs in its debug layout (layout=debug: canvas at 60vh under a title, tools and log below), which every
  // script's click coordinates assume; PAGE with its own layout= overrides it.
  const page = process.env.PAGE || 'harness/index.html';
  const pageUrl = /^harness\/index\.html/.test(page) && !/[?&]layout=/.test(page) ? page + (page.includes('?') ? '&' : '?') + 'layout=debug' : page;
  await send('Page.navigate', { url: (process.env.BASE || 'http://localhost:8099/') + pageUrl }); // PAGE=harness/audio-test.html runs another page
  const flush = () => fs.writeFileSync(prefix + '.log', lines.join('\n') + '\n');
  // WAIT_FOR="re1;re2;..." makes the waits event-driven: boot ends when the log shows BOOT_FOR (default the onboarding screen) instead of after
  // `secs`, and the wait after click i ends as soon as a console line matching re_i appears (CLICK_WAIT / secs stay the timeouts).
  // The screen name comes from the [diag] lines, so WAIT_FOR switches diagnostics on. Example: WAIT_FOR="TitleScreen;CreateWorldScreen;Preparing spawn area".
  const waitFor = (process.env.WAIT_FOR || '').split(';').filter(Boolean);
  const waitLog = async (re, timeoutSecs, from) => { const rx = new RegExp(re); for (let t = 0; t < timeoutSecs; t += 2) { if (lines.slice(from).some(l => !l.startsWith('POST ') && rx.test(l))) return true; /* never match the tool's own step echo */ await sleep(2000); if (t % 20 === 0) flush(); } return false; }; // flushes every 20 s so long waits can be followed in <prefix>.log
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
  // POST="key=Escape;wait=re;sleep=5;..." steps after the end state: key presses (CDP key events), waits for a log line (up to
  // CLICK_WAIT secs, searching only lines logged after the step starts) and plain sleeps. Each step is logged as 'POST ...'.
  // Also: click=x,y (mouse click), shot=name (screenshot <prefix>-<name>.png), eval=expr (logged as 'EVAL: <json>'),
  // cdp=Method [json params] (raw CDP call on the page, logged as 'CDP: <result>').
  // wcdp=Method [json params]: the same on the server worker.
  // Steps are separated by ';', so an eval expression cannot contain one.
  // A wait also sees lines logged since the previous step started (a reply to a key press can arrive before the wait begins).
  const keyCodes = { Escape: 27, Enter: 13, Tab: 9, Space: 32, ' ': 32 }; // 'key= ' types a space (key=Space types nothing)
  for (let i = 1; i <= 12; i++) keyCodes['F' + i] = 111 + i; // key=F11
  let prevFrom = lines.length;
  // REPL=file: after the POST steps, keep the session open and run steps appended to that file (one per line, same syntax;
  // 'end' finishes the run). Lets a person or agent steer one live session instead of rebooting the game per attempt.
  async function* steps() {
    for (const s of (process.env.POST || '').split(';').filter(Boolean)) yield s;
    if (!process.env.REPL) return;
    let done = 0; fs.writeFileSync(process.env.REPL, ''); lines.push('REPL ready: ' + process.env.REPL); flush();
    for (;;) {
      const all = fs.readFileSync(process.env.REPL, 'utf8').split('\n'), complete = all.slice(0, -1); // only newline-terminated lines
      while (done < complete.length) { const s = complete[done++].trim(); if (s === 'end') return; if (s) yield s; }
      await sleep(300);
    }
  }
  for await (const step of steps()) {
    const [k, v] = [step.slice(0, step.indexOf('=')), step.slice(step.indexOf('=') + 1)];
    const stepFrom = lines.length;
    lines.push('POST ' + step);
    if (k === 'wait') { if (!await waitLog(v, +process.env.CLICK_WAIT || 20, prevFrom)) lines.push('WAIT timeout: ' + v); flush(); prevFrom = lines.length; continue; }
    prevFrom = stepFrom;
    if (k === 'key') { const code = keyCodes[v] || v.toUpperCase().charCodeAt(0);
      for (const type of ['keyDown', 'keyUp']) { await send('Input.dispatchKeyEvent', { type, key: v, code: v.length !== 1 ? v : /[0-9]/.test(v) ? 'Digit' + v
        : ({ '.': 'Period', ':': 'Semicolon', ';': 'Semicolon', '/': 'Slash', '-': 'Minus', '_': 'Minus', ',': 'Comma', '[': 'BracketLeft',
          ']': 'BracketRight', '=': 'Equal', '@': 'Digit2', ' ': 'Space' })[v] || 'Key' + v.toUpperCase(), windowsVirtualKeyCode: code, nativeVirtualKeyCode: code }); await sleep(80); } }
    else if (k === 'sleep') await sleep(+v * 1000);
    else if (k === 'type') { // type=text: one key press per character (letters, digits, space and the punctuation key= knows)
      for (const ch of v) { const lower = ch.toLowerCase(), code = /[a-z]/.test(lower) ? 'Key' + lower.toUpperCase() : /[0-9]/.test(ch) ? 'Digit' + ch
        : ({ '.': 'Period', ':': 'Semicolon', '/': 'Slash', '-': 'Minus', '_': 'Minus', ',': 'Comma', '[': 'BracketLeft', ']': 'BracketRight', '=': 'Equal', '@': 'Digit2', ' ': 'Space' })[ch] || 'Unidentified';
        const vk = ch === ' ' ? 32 : ch.toUpperCase().charCodeAt(0);
        for (const type of ['keyDown', 'keyUp']) { await send('Input.dispatchKeyEvent', { type, key: ch, text: type === 'keyDown' ? ch : undefined, code, windowsVirtualKeyCode: vk, nativeVirtualKeyCode: vk }); await sleep(60); } } }
    else if (k === 'rclick' || k === 'move') { const [x, y] = v.split(',').map(Number); // rclick=x,y right click; move=x,y mouse move only
      await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y }); await sleep(200);
      if (k === 'rclick') { await send('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button: 'right', buttons: 2, clickCount: 1 }); await sleep(100);
        await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x, y, button: 'right', clickCount: 1 }); } }
    else if (k === 'exc') { excOn = v === 'on'; await send('Debugger.setPauseOnExceptions', { state: excOn ? 'all' : 'none' }); } // exc=on|off: log exception stacks (EXC-PAUSE) from here on
    else if (k === 'hold') { // hold=w,30: key down for 30 s (walking); hold=w+Space,30 holds both (swims instead of sinking)
      const [keys, s] = v.split(','), evs = keys.split('+').map(key => key === 'Space'
        ? { key: ' ', code: 'Space', windowsVirtualKeyCode: 32, nativeVirtualKeyCode: 32 }
        : { key, code: 'Key' + key.toUpperCase(), windowsVirtualKeyCode: key.toUpperCase().charCodeAt(0), nativeVirtualKeyCode: key.toUpperCase().charCodeAt(0) });
      for (const ev of evs) await send('Input.dispatchKeyEvent', { type: 'keyDown', ...ev });
      await sleep(+s * 1000);
      for (const ev of evs) await send('Input.dispatchKeyEvent', { type: 'keyUp', ...ev }); }
    else if (k === 'click') { const [x, y] = v.split(',').map(Number);
      await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y }); await sleep(300);
      await send('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button: 'left', buttons: 1, clickCount: 1 }); await sleep(100);
      await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x, y, button: 'left', clickCount: 1 }); }
    else if (k === 'shot') { const r = await Promise.race([send('Page.captureScreenshot', { format: 'png' }), sleep(15000).then(() => null)]);
      if (r) fs.writeFileSync(`${prefix}-${v}.png`, Buffer.from(r.data, 'base64')); else lines.push('NOTE: screenshot timed out'); }
    else if (k === 'cdp' || k === 'wcdp') { const [method, json] = [v.split(' ')[0], v.slice(v.indexOf(' ') + 1)]; // cdp=Page.bringToFront or cdp=Domain.method {"json":"params"}
      // wcdp=...: the same on the server worker (needs WORKER=1, WPROF or THROTTLE so the worker is attached).
      lines.push((k === 'wcdp' ? 'WCDP: ' : 'CDP: ') + JSON.stringify(await send(method, v.includes(' ') ? JSON.parse(json) : {}, k === 'wcdp' ? workerSession : undefined))); }
    else if (k === 'heapsnap' || k === 'wheapsnap') { // heapsnap=name: page heap snapshot (after a full GC), summarised while it streams
      // (tools/heap-summary.cjs) into <prefix>-<name>.heapsummary.txt; HEAPSNAP_FILE=1 also writes the raw .heapsnapshot (5+ GB for the game).
      // wheapsnap=name: the same for the server worker (needs WORKER=1 or WPROF so the worker is attached).
      const sid = k === 'wheapsnap' ? workerSession : undefined, t0 = Date.now();
      if (k === 'wheapsnap' && !sid) { lines.push('HEAPSNAP: no worker attached'); flush(); continue; }
      const sum = require('./heap-summary.cjs').summarizer(), fd = process.env.HEAPSNAP_FILE ? fs.openSync(`${prefix}-${v}.heapsnapshot`, 'w') : null; let bytes = 0;
      snapSink = c => { bytes += c.length; sum.feed(c); if (fd !== null) fs.writeSync(fd, c); };
      await send('HeapProfiler.enable', {}, sid); await send('HeapProfiler.collectGarbage', {}, sid);
      const r = await send('HeapProfiler.takeHeapSnapshot', { reportProgress: false, captureNumericValue: false }, sid);
      snapSink = null; if (fd !== null) fs.closeSync(fd);
      fs.writeFileSync(`${prefix}-${v}.heapsummary.txt`, sum.report(+process.env.HEAPSNAP_TOP || 150));
      lines.push(`HEAPSNAP ${v}: ${(bytes / 1e6).toFixed(0)} MB of JSON in ${((Date.now() - t0) / 1000).toFixed(0)} s -> ${prefix}-${v}.heapsummary.txt` + (r && r.error ? ' ERROR ' + JSON.stringify(r.error) : '')); }
    else if (k === 'eval') { const r = await Promise.race([send('Runtime.evaluate', { expression: v, awaitPromise: true, returnByValue: true }), sleep(20000).then(() => null)]);
      lines.push('EVAL: ' + (r ? JSON.stringify(r.result && (r.result.value ?? r.result.description)) : 'timed out')); }
    flush();
  }
  if (+process.env.SAMPLE) { sampling = true; for (let i = 0; i < +process.env.SAMPLE; i++) { await send('Debugger.pause'); await sleep(700 + (i * 137) % 500); } sampling = false; await sleep(500); } // SAMPLE=n: n stack samples at varying intervals ('SAMPLE' lines), to see which fibers are running
  ws.send(JSON.stringify({ id: ++id, method: 'Debugger.pause' })); await sleep(3000);
  fs.writeFileSync(prefix + '.log', lines.join('\n') + '\n');
  console.log(lines.length, 'console lines ->', prefix + '.log');
  proc.kill(); try { require('child_process').execSync('pkill -f remote-debugging-port=9333'); } catch {} process.exit(0);
})();
