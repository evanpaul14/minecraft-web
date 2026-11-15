// Dev server for the browser harness: static files from spike/ plus /res-bundle, one blob holding every non-class file of
// build/jar-extract (the vanilla pack index) and build/lib-extract (ICU data), so the page can serve mcwebResource() synchronously.
// Layout: u32 LE header length, JSON header [{p, o, n, lib}], then the bytes. Usage: node harness/serve.cjs [port]
// Deployed (tools/deploy-do.sh): RES_BUNDLE=<file> serves a bundle written by `serve.cjs --write-bundle <file>` instead of
// building one in memory, and any file with a <file>.br sibling is sent brotli-encoded to browsers that accept it.
const http = require('http'), fs = require('fs'), path = require('path');
const root = path.join(__dirname, '..');
const jarRoot = path.join(root, 'build/jar-extract'), libRoot = path.join(root, 'build/lib-extract');
const mcRoot = process.env.MC_DIR || path.join(require('os').homedir(), 'Library/Application Support/minecraft'), mcVersion = fs.readFileSync(path.join(root, 'game-version'), 'utf8').trim(); // spike/game-version, set by tools/update-game.sh
let bundle = null;
function build() {
  const entries = [], chunks = []; let off = 0;
  const walk = (base, dir, lib) => { for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, e.name);
    if (e.isDirectory()) walk(base, full, lib);
    else if (lib || !e.name.endsWith('.class')) {
      const b = fs.readFileSync(full);
      entries.push({ p: path.relative(base, full).split(path.sep).join('/'), o: off, n: b.length, lib });
      chunks.push(b); off += b.length; } } };
  walk(jarRoot, jarRoot, false); walk(libRoot, libRoot, true);
  const head = Buffer.from(JSON.stringify(entries)), len = Buffer.alloc(4); len.writeUInt32LE(head.length);
  bundle = Buffer.concat([len, head, ...chunks]);
  console.log('bundle:', entries.length, 'files,', (bundle.length / 1e6).toFixed(1), 'MB');
}
if (process.argv[2] === '--write-bundle') { build(); fs.writeFileSync(process.argv[3], bundle); process.exit(0); }
// Streams a file, preferring its precompressed .br sibling. Revalidated by ETag (304 until the file changes) when `tag` is set:
// the wasm module (100-175 MB) and the bundle should stay in the browser cache, which matters over a tunnel or a slow link.
function sendFile(req, res, f, hdr, type, tag) {
  const st = fs.statSync(f);
  if (tag) {
    const etag = '"' + st.mtimeMs.toString(36) + '-' + st.size.toString(36) + '"';
    hdr['Cache-Control'] = 'no-cache'; hdr.ETag = etag;
    if (req.headers['if-none-match'] === etag) { res.writeHead(304, hdr); return res.end(); }
  }
  hdr['Content-Type'] = type; hdr.Vary = 'Accept-Encoding';
  const br = f + '.br';
  if (/\bbr\b/.test(req.headers['accept-encoding'] || '') && fs.existsSync(br) && fs.statSync(br).mtimeMs >= st.mtimeMs) {
    hdr['Content-Encoding'] = 'br'; hdr['Content-Length'] = fs.statSync(br).size; f = br;
  } else hdr['Content-Length'] = st.size;
  res.writeHead(200, hdr);
  if (req.method === 'HEAD') return res.end();
  fs.createReadStream(f).pipe(res);
}
const httpRelay = require('../tools/http-proxy.cjs');
const types = { '.html': 'text/html', '.js': 'text/javascript', '.cjs': 'text/javascript', '.wasm': 'application/wasm', '.json': 'application/json' };
const server = http.createServer((req, res) => {
  const url = decodeURIComponent(req.url.split('?')[0]);
  const hdr = { 'Cross-Origin-Opener-Policy': 'same-origin', 'Cross-Origin-Embedder-Policy': 'require-corp', 'Cache-Control': 'no-store' };
  // Mojang web services (auth, profiles, skins, block list) and SRV lookups, relayed for the page (tools/http-proxy.cjs).
  if (httpRelay.handle(req, res, hdr)) return;
  if (url === '/game-version') { res.writeHead(200, { ...hdr, 'Content-Type': 'text/plain' }); return res.end(mcVersion); }
  if (url === '/res-bundle') {
    if (process.env.RES_BUNDLE) return sendFile(req, res, process.env.RES_BUNDLE, hdr, 'application/octet-stream', true);
    if (!bundle) build(); res.writeHead(200, { ...hdr, 'Content-Type': 'application/octet-stream' }); return res.end(bundle);
  }
  // Game assets from the local install, or the copy tools/deploy-do.sh puts on the droplet (MC_DIR, behind basic auth): /mc-assets/index is the version's asset index,
  // /mc-assets/o/<hash> one object (sounds are fetched on demand, see harness/assets.js).
  if (url === '/mc-assets/index') {
    const id = JSON.parse(fs.readFileSync(path.join(mcRoot, 'versions', mcVersion, mcVersion + '.json'))).assetIndex.id;
    res.writeHead(200, { ...hdr, 'Content-Type': 'application/json' });
    return fs.createReadStream(path.join(mcRoot, 'assets/indexes', id + '.json')).pipe(res);
  }
  const om = /^\/mc-assets\/o\/([0-9a-f]{40})$/.exec(url);
  if (om) {
    const f = path.join(mcRoot, 'assets/objects', om[1].slice(0, 2), om[1]);
    if (!fs.existsSync(f)) { res.writeHead(404, hdr); return res.end('not found'); }
    res.writeHead(200, { ...hdr, 'Content-Type': 'application/octet-stream', 'Cache-Control': 'max-age=31536000, immutable' });
    return fs.createReadStream(f).pipe(res);
  }
  // The page loads its scripts by relative path, so it must be served from /harness/, not from /.
  if (url === '/') { res.writeHead(302, { ...hdr, Location: 'harness/index.html' }); return res.end(); }
  const f = path.join(root, url);
  if (!f.startsWith(root) || !fs.existsSync(f) || !fs.statSync(f).isFile()) { res.writeHead(404, hdr); return res.end('not found'); }
  sendFile(req, res, f, hdr, types[path.extname(f)] || 'application/octet-stream', f.endsWith('.wasm'));
});
// Multiplayer: ws://<this server>/mc-proxy?host=H&port=P relays to a TCP game server (tools/ws-proxy.cjs).
const { handleUpgrade } = require('../tools/ws-proxy.cjs');
server.on('upgrade', (req, sock) => { if (!handleUpgrade(req, sock)) sock.destroy(); });
const port = +process.argv[2] || 8080, host = process.env.HOST || undefined; // HOST=127.0.0.1 on the droplet (Caddy in front)
server.listen(port, host, () => console.log('http://' + (host || 'localhost') + ':' + port + '/'));
