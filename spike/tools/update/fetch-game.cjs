// Downloads what a game version needs from Mojang when the launcher has not (what the launcher itself does, sha1-checked):
// the client jar, the libraries the port's classpath uses, the asset index and any missing asset objects.
// Usage: node tools/update/fetch-game.cjs <version> [--no-assets]   (MC_DIR as elsewhere). Needs <MC_DIR>/versions/<v>/<v>.json
// (the launcher writes it when the version is installed; otherwise get it from https://piston-meta.mojang.com/mc/game/version_manifest_v2.json).
const fs = require('fs'), os = require('os'), path = require('path'), crypto = require('crypto');
const v = process.argv[2], skipAssets = process.argv.includes('--no-assets');
const mc = process.env.MC_DIR || path.join(os.homedir(), 'Library/Application Support/minecraft');
const root = path.join(__dirname, '../..');
// group:artifact[:classifier], the version-free identity of a library jar
const key = n => { const p = n.split(':'); return p[0] + ':' + p[1] + (p[3] ? ':' + p[3] : ''); };
async function get(url, dest, sha1) {
  if (fs.existsSync(dest) && (!sha1 || crypto.createHash('sha1').update(fs.readFileSync(dest)).digest('hex') === sha1)) return false;
  const r = await fetch(url); if (!r.ok) throw new Error(url + ' -> ' + r.status);
  const b = Buffer.from(await r.arrayBuffer());
  if (sha1 && crypto.createHash('sha1').update(b).digest('hex') !== sha1) throw new Error('sha1 mismatch: ' + url);
  fs.mkdirSync(path.dirname(dest), { recursive: true }); fs.writeFileSync(dest, b); return true;
}
(async () => {
  const jf = path.join(mc, 'versions', v, v + '.json');
  if (!fs.existsSync(jf)) { console.error('missing ' + jf + ': install ' + v + ' in the launcher (or drop its version JSON there)'); process.exit(2); }
  const j = JSON.parse(fs.readFileSync(jf, 'utf8'));
  const c = j.downloads.client; if (await get(c.url, path.join(mc, 'versions', v, v + '.jar'), c.sha1)) console.log('fetched client jar');
  // Libraries: only those the port's classpath lists (by group:artifact, from classpath-artifacts.txt).
  const want = new Set(fs.readFileSync(path.join(root, 'classpath-artifacts.txt'), 'utf8').split('\n').map(s => s.trim()).filter(s => s && !s.startsWith('#')));
  let n = 0;
  for (const l of j.libraries) { const art = l.downloads && l.downloads.artifact;
    if (art && want.has(key(l.name)) && await get(art.url, path.join(mc, 'libraries', art.path), art.sha1)) n++; }
  console.log('fetched ' + n + ' libraries');
  const ai = j.assetIndex, idxFile = path.join(mc, 'assets/indexes', ai.id + '.json');
  if (await get(ai.url, idxFile, ai.sha1)) console.log('fetched asset index ' + ai.id);
  if (skipAssets) return;
  const objs = JSON.parse(fs.readFileSync(idxFile, 'utf8')).objects; let m = 0;
  const todo = Object.values(objs).filter(o => !fs.existsSync(path.join(mc, 'assets/objects', o.hash.slice(0, 2), o.hash)));
  for (let i = 0; i < todo.length; i += 16) await Promise.all(todo.slice(i, i + 16).map(async o => {
    if (await get('https://resources.download.minecraft.net/' + o.hash.slice(0, 2) + '/' + o.hash, path.join(mc, 'assets/objects', o.hash.slice(0, 2), o.hash), o.hash)) m++; }));
  console.log('fetched ' + m + ' of ' + todo.length + ' missing asset objects');
})().catch(e => { console.error(e.message); process.exit(1); });
