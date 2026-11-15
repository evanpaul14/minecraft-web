// Compares two game versions and reports what the port depends on that changed.
// Usage: node tools/update/diff-game.cjs <old-version> <new-version> [out.md]
//   MC_DIR=<.minecraft>   (default ~/Library/Application Support/minecraft)
//   JAVAP=<javap of JDK 25>  (default /opt/homebrew/opt/openjdk@25/.../javap): adds signature-level diffs; without it only byte hashes.
// Reads: both jars + version JSONs, spike/classpath.txt, and every spike source file that names net.minecraft.* / com.mojang.* classes
// (src/plugin, src/webshim, src/shims*, harness, tools, build.gradle.kts, clinit-sync-deny.txt, teavm-patch/src).
// Exit code 0 = nothing the port touches changed, 1 = review needed.
const fs = require('fs'), os = require('os'), path = require('path'), crypto = require('crypto'), { execFileSync } = require('child_process');
const [oldV, newV, outFile] = process.argv.slice(2);
if (!oldV || !newV) { console.error('usage: diff-game.cjs <old> <new> [out.md]'); process.exit(2); }
const root = path.join(__dirname, '../..');
const mc = process.env.MC_DIR || path.join(os.homedir(), 'Library/Application Support/minecraft');
const javap = process.env.JAVAP || '/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home/bin/javap';
const haveJavap = fs.existsSync(javap);
const scratch = fs.mkdtempSync(path.join(os.tmpdir(), 'mcdiff-'));
process.on('exit', () => fs.rmSync(scratch, { recursive: true, force: true }));

function extract(v) {
  const dir = path.join(scratch, (extract.n = (extract.n || 0) + 1) + '-' + v), jar = path.join(mc, 'versions', v, v + '.jar');
  if (!fs.existsSync(jar)) { console.error('missing ' + jar + ' (launch ' + v + ' once in the launcher)'); process.exit(2); }
  fs.mkdirSync(dir); execFileSync('unzip', ['-q', '-o', jar, '-d', dir]);
  const files = new Map();
  (function walk(d) { for (const e of fs.readdirSync(d, { withFileTypes: true })) {
    const f = path.join(d, e.name);
    if (e.isDirectory()) walk(f);
    else files.set(path.relative(dir, f).split(path.sep).join('/'), crypto.createHash('sha1').update(fs.readFileSync(f)).digest('hex')); } })(dir);
  return { dir, files };
}
const A = extract(oldV), B = extract(newV);
const classes = m => [...m.files.keys()].filter(k => k.endsWith('.class'));
const oldC = new Set(classes(A)), newC = new Set(classes(B));
const added = [...newC].filter(c => !oldC.has(c)), removed = [...oldC].filter(c => !newC.has(c));
const changed = [...oldC].filter(c => newC.has(c) && A.files.get(c) !== B.files.get(c));

// Signature of a class (javap -p, no code): lets us tell "body changed" from "API changed".
const sigCache = new Map();
function sig(v, cls) {
  const k = v.dir + cls; if (sigCache.has(k)) return sigCache.get(k);
  let s; try { s = execFileSync(javap, ['-p', '-cp', v.dir, cls.replace(/\.class$/, '').replace(/\//g, '.')], { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }); } catch { s = null; }
  sigCache.set(k, s); return s;
}
function sigDiff(cls) {
  if (!haveJavap) return null;
  const a = sig(A, cls), b = sig(B, cls); if (a == null || b == null) return null;
  const la = new Set(a.split('\n').map(x => x.trim()).filter(Boolean)), lb = new Set(b.split('\n').map(x => x.trim()).filter(Boolean));
  const gone = [...la].filter(x => !lb.has(x)), came = [...lb].filter(x => !la.has(x));
  return gone.length || came.length ? { gone, came } : { gone: [], came: [] };
}

// Classes the port names in its own sources.
const scanRoots = ['src/plugin', 'src/webshim', 'src/shims', 'src/shims-desktop', 'src/shims-jfr', 'src/shims-management', 'src/shims-sql', 'src/shims-unsupported',
  'harness', 'tools', 'teavm-patch/src', 'build.gradle.kts', 'clinit-sync-deny.txt'].map(p => path.join(root, p)).filter(fs.existsSync);
const refs = new Map(); // class file -> Set(source files)
const re = /\b((?:net\.minecraft|com\.mojang)(?:[./][A-Za-z0-9_$]+)+)/g;
function scan(f) {
  let t; try { t = fs.readFileSync(f, 'utf8'); } catch { return; }
  for (const m of t.matchAll(re)) {
    const parts = m[1].replace(/\./g, '/').split('/');
    for (let n = parts.length; n >= 2; n--) { // longest prefix that is a class of the old jar (drops member/field names)
      const c = parts.slice(0, n).join('/') + '.class';
      if (oldC.has(c)) { (refs.get(c) || refs.set(c, new Set()).get(c)).add(path.relative(root, f)); break; }
    }
  }
}
for (const r of scanRoots) (function walk(p) { const st = fs.statSync(p);
  if (st.isDirectory()) { for (const e of fs.readdirSync(p)) if (!['node_modules', 'build', '.git'].includes(e)) walk(path.join(p, e)); }
  else if (/\.(java|js|cjs|kts|txt|sh|html|rs)$/.test(p)) scan(p); })(r);

const touched = [...refs.keys()].sort();
const touchedGone = touched.filter(c => !newC.has(c));
const touchedChanged = touched.filter(c => newC.has(c) && A.files.get(c) !== B.files.get(c));
const touchedApi = [], touchedBody = [];
for (const c of touchedChanged) { const d = sigDiff(c); (d && (d.gone.length || d.came.length) ? touchedApi : touchedBody).push([c, d]); }

// GPU abstraction the WebGPU backend implements.
const gpu = changed.filter(c => c.startsWith('com/mojang/renderpearl/') && !/\/backend\/(opengl|vulkan)\//.test(c));
const gpuApi = gpu.map(c => [c, sigDiff(c)]).filter(([, d]) => d && (d.gone.length || d.came.length));
const newBackends = [...new Set(added.concat(removed).filter(c => c.startsWith('com/mojang/renderpearl/backend/')).map(c => c.split('/').slice(0, 5).join('/')))];

// Shaders and other resources.
const res = m => [...m.files.keys()].filter(k => !k.endsWith('.class'));
const shAdded = res(B).filter(k => k.startsWith('assets/minecraft/shaders/') && !A.files.has(k));
const shRemoved = res(A).filter(k => k.startsWith('assets/minecraft/shaders/') && !B.files.has(k));
const shChanged = res(A).filter(k => k.startsWith('assets/minecraft/shaders/') && B.files.has(k) && A.files.get(k) !== B.files.get(k));
const resChanged = res(A).filter(k => B.files.has(k) && A.files.get(k) !== B.files.get(k)).length, resAdded = res(B).filter(k => !A.files.has(k)).length, resRemoved = res(A).filter(k => !B.files.has(k)).length;

// Libraries.
const libs = v => { const j = JSON.parse(fs.readFileSync(path.join(mc, 'versions', v, v + '.json'), 'utf8')), o = new Map();
  for (const l of j.libraries) { const [g, a, ver, cl] = l.name.split(':'); o.set(g + ':' + a + (cl ? ':' + cl : ''), { ver, path: l.downloads && l.downloads.artifact && l.downloads.artifact.path }); } return { j, o }; };
const LA = libs(oldV), LB = libs(newV);
const cpText = fs.readFileSync(path.join(root, 'classpath.txt'), 'utf8');
const inCp = p => p && cpText.includes('/' + p);
const libAdded = [...LB.o].filter(([k]) => !LA.o.has(k)), libRemoved = [...LA.o].filter(([k]) => !LB.o.has(k));
const libBumped = [...LB.o].filter(([k, v]) => LA.o.has(k) && LA.o.get(k).ver !== v.ver).map(([k, v]) => [k, LA.o.get(k).ver, v.ver, inCp(LA.o.get(k).path)]);
const mainClassChanged = LA.j.mainClass !== LB.j.mainClass, javaChanged = (LA.j.javaVersion || {}).majorVersion !== (LB.j.javaVersion || {}).majorVersion;

const L = [], p = s => L.push(s);
const list = (a, n = 40) => { a.slice(0, n).forEach(x => p('- `' + x + '`')); if (a.length > n) p('- ... ' + (a.length - n) + ' more'); };
p(`# Game update ${oldV} -> ${newV}`); p('');
p(`Classes: ${oldC.size} -> ${newC.size} (+${added.length} / -${removed.length} / ${changed.length} changed). Resources: +${resAdded} / -${resRemoved} / ${resChanged} changed.${haveJavap ? '' : ' (no JDK 25 javap: signature diffs skipped, byte hashes only)'}`); p('');
p('## Blocking: the port names classes that are gone');
touchedGone.length ? touchedGone.forEach(c => p('- `' + c + '` (used by ' + [...refs.get(c)].join(', ') + ')')) : p('none'); p('');
p('## Review: referenced classes whose API changed');
touchedApi.length ? touchedApi.forEach(([c, d]) => { p('- `' + c + '` (used by ' + [...refs.get(c)].join(', ') + ')'); d.gone.slice(0, 12).forEach(x => p('  - removed: `' + x + '`')); d.came.slice(0, 12).forEach(x => p('  - added: `' + x + '`')); }) : p('none'); p('');
p('## Review: referenced classes whose body changed (same API)');
touchedBody.length ? touchedBody.forEach(([c]) => p('- `' + c + '` (used by ' + [...refs.get(c)].join(', ') + ')')) : p('none'); p('');
p(`## GPU abstraction (renderpearl, WebGPU backend)`);
p(newBackends.length ? 'Backend packages added/removed: ' + newBackends.map(x => '`' + x + '`').join(', ') : 'No backend package added or removed.');
gpuApi.length ? gpuApi.forEach(([c, d]) => { p('- `' + c + '` API changed'); d.gone.slice(0, 12).forEach(x => p('  - removed: `' + x + '`')); d.came.slice(0, 12).forEach(x => p('  - added: `' + x + '`')); }) : p('No API change in the shared renderpearl classes.'); p('');
p('## Shaders (GLSL -> WGSL translation)');
p(`${shAdded.length} added, ${shRemoved.length} removed, ${shChanged.length} changed. Run \`node tools/shaderxlat/sweep.cjs <jar-extract>/assets/minecraft/shaders\` on the new jar.`);
list([...shAdded.map(x => '+ ' + x), ...shRemoved.map(x => '- ' + x), ...shChanged.map(x => '~ ' + x)]); p('');
p('## Libraries');
p(`main class: ${mainClassChanged ? LA.j.mainClass + ' -> ' + LB.j.mainClass + '  **CHANGED**' : 'unchanged'}; Java: ${(LA.j.javaVersion || {}).majorVersion} -> ${(LB.j.javaVersion || {}).majorVersion}${javaChanged ? '  **CHANGED**' : ''}`);
libAdded.forEach(([k, v]) => p('- added `' + k + ':' + v.ver + '` (decide: portable? add to classpath.txt, or shim)'));
libRemoved.forEach(([k, v]) => p('- removed `' + k + ':' + v.ver + '`' + (inCp(v.path) ? ' **in classpath.txt**' : '')));
libBumped.forEach(([k, a, b, c]) => p('- `' + k + '` ' + a + ' -> ' + b + (c ? ' (in classpath.txt: rewritten by the update)' : '')));
if (!libAdded.length && !libRemoved.length && !libBumped.length) p('no library changes'); p('');
p(`## Other changed classes (${changed.length - touchedChanged.length - gpu.length} not referenced by the port)`);
p('See `build/update/changed-classes.txt`.');
const md = L.join('\n') + '\n';
if (outFile) { fs.mkdirSync(path.dirname(outFile), { recursive: true }); fs.writeFileSync(outFile, md); fs.writeFileSync(path.join(path.dirname(outFile), 'changed-classes.txt'), [...added.map(c => '+ ' + c), ...removed.map(c => '- ' + c), ...changed.map(c => '~ ' + c)].join('\n') + '\n'); }
console.log(md);
process.exit(touchedGone.length || touchedApi.length || gpuApi.length || newBackends.length || mainClassChanged || javaChanged || libAdded.length || libRemoved.length ? 1 : 0);
