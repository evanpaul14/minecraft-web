// Switches the working tree to another game version: game-version, classpath.txt (same group:artifact set, new versions' paths),
// build/jar-extract (the version's non-jar resources) and build/lib-extract (ICU data). The previous extracts are kept as
// build/jar-extract.<old> / build/lib-extract.<old> so tools/update-game.sh --rollback can restore them.
// Usage: node tools/update/apply-version.cjs <version>
const fs = require('fs'), os = require('os'), path = require('path'), { execFileSync } = require('child_process');
const v = process.argv[2], mc = process.env.MC_DIR || path.join(os.homedir(), 'Library/Application Support/minecraft');
const root = path.join(__dirname, '../..'), rd = f => fs.readFileSync(path.join(root, f), 'utf8');
const old = rd('game-version').trim();
const j = JSON.parse(fs.readFileSync(path.join(mc, 'versions', v, v + '.json'), 'utf8'));
const key = n => { const p = n.split(':'); return p[0] + ':' + p[1] + (p[3] ? ':' + p[3] : ''); }; // group:artifact[:classifier]
const byArtifact = new Map(); for (const l of j.libraries) if (l.downloads.artifact) byArtifact.set(key(l.name), l.downloads.artifact.path);
const jar = path.join(mc, 'versions', v, v + '.jar'); if (!fs.existsSync(jar)) throw new Error('missing ' + jar + ' (run fetch-game.cjs)');
const lines = [jar], missing = [];
for (const a of rd('classpath-artifacts.txt').split('\n').map(s => s.trim()).filter(s => s && !s.startsWith('#'))) {
  const p = byArtifact.get(a); if (!p) { missing.push(a); continue; }
  const f = path.join(mc, 'libraries', p); if (!fs.existsSync(f)) throw new Error('missing ' + f + ' (run fetch-game.cjs)'); lines.push(f); }
if (missing.length) { console.error('libraries gone from ' + v + ': ' + missing.join(', ') + ' (edit classpath-artifacts.txt)'); process.exit(1); }
fs.writeFileSync(path.join(root, 'classpath.txt'), lines.join('\n') + '\n');
fs.writeFileSync(path.join(root, 'game-version'), v + '\n');
const keep = (d) => { const p = path.join(root, 'build', d); if (fs.existsSync(p)) { const o = p + '.' + old; if (!fs.existsSync(o)) fs.renameSync(p, o); else fs.rmSync(p, { recursive: true }); } fs.mkdirSync(p, { recursive: true }); return p; };
const jx = keep('jar-extract'); execFileSync('unzip', ['-q', '-o', jar, '-d', jx]);
const lx = keep('lib-extract'), icu = lines.find(l => /\/icu4j-[^/]*\.jar$/.test(l));
if (icu) execFileSync('unzip', ['-q', '-o', icu, 'com/ibm/icu/*', '-x', '*.class', '-d', lx]);
console.log('now on ' + v + ' (was ' + old + '): classpath.txt ' + lines.length + ' jars, jar-extract and lib-extract refreshed');
