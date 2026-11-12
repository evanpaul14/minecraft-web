// HTTP relay for the game's web requests (authlib, the server block list, skin textures). Mojang's services send no CORS
// headers, so the page cannot call them itself: harness/http-relay.js rewrites the game's cross-origin requests to
//   /mc-http?u=<encoded https URL>
// and this relay makes them from Node and returns status, content type and body. Only loopback clients, only https (http is
// upgraded: skin texture URLs are http), and only hosts in ALLOWED (it must not become an open proxy). Also
// /mc-dns?srv=<name>: SRV records via this machine's resolver.
// Used by harness/serve.cjs.
const dns = require('dns');

// Host suffixes the game may reach. Keep in sync with harness/http-relay.js.
// Microsoft sign-in (harness/ms-auth.js): login.microsoftonline.com and the two Xbox Live token services.
const ALLOWED = ['minecraftservices.com', 'mojang.com', 'minecraft.net', 'login.microsoftonline.com', 'user.auth.xboxlive.com', 'xsts.auth.xboxlive.com'];
const allowedHost = (h) => ALLOWED.some((s) => h === s || h.endsWith('.' + s));
const isLoopback = (a) => a === '127.0.0.1' || a === '::1' || a === '::ffff:127.0.0.1';
// Request headers passed on (the browser adds its own Origin, Cookie, User-Agent etc., which Mojang does not need).
// The game's token arrives as X-Mc-Authorization (harness/http-relay.js) and is sent on as Authorization. The request's own
// Authorization header is the site's basic-auth login (Caddy passes it through) and must never reach Mojang.
const PASS = ['content-type', 'accept', 'x-xbl-contract-version'];

function readBody(req) {
  return new Promise((resolve, reject) => {
    const parts = [];
    req.on('data', (b) => parts.push(b));
    req.on('end', () => resolve(Buffer.concat(parts)));
    req.on('error', reject);
  });
}

/** Handles /mc-http and /mc-dns; returns false for other paths. */
function handle(req, res, hdr, log = console.log) {
  const u = new URL(req.url, 'http://x');
  if (u.pathname !== '/mc-http' && u.pathname !== '/mc-dns') return false;
  const reply = (code, type, body) => { res.writeHead(code, { ...hdr, 'Content-Type': type }); res.end(body); };
  if (!isLoopback(req.socket.remoteAddress)) { reply(403, 'text/plain', 'relay is for this machine only'); return true; }

  if (u.pathname === '/mc-dns') {
    const name = u.searchParams.get('srv') || '';
    if (!/^_minecraft\._tcp\.[a-z0-9.-]+$/i.test(name)) { reply(400, 'text/plain', 'bad name'); return true; }
    dns.resolveSrv(name, (err, recs) => {
      if (err) { log(`[dns] ${name}: ${err.code}`); return reply(200, 'application/json', '[]'); }
      log(`[dns] ${name}: ${recs.map((r) => r.name + ':' + r.port).join(', ')}`);
      reply(200, 'application/json', JSON.stringify(recs));
    });
    return true;
  }

  let target;
  try { target = new URL(u.searchParams.get('u') || ''); } catch { reply(400, 'text/plain', 'bad url'); return true; }
  if (target.protocol === 'http:') target.protocol = 'https:'; // skin texture URLs are http://textures.minecraft.net/...
  if (target.protocol !== 'https:' || !allowedHost(target.hostname)) {
    log(`[http] refused ${req.method} ${target.href}`);
    reply(403, 'text/plain', 'host not allowed by the relay: ' + target.hostname);
    return true;
  }
  const headers = {};
  for (const h of PASS) if (req.headers[h]) headers[h] = req.headers[h];
  if (req.headers['x-mc-authorization']) headers.authorization = req.headers['x-mc-authorization'];
  headers['user-agent'] = 'mcweb-relay';
  const t0 = Date.now();
  (async () => {
    const body = req.method === 'GET' || req.method === 'HEAD' ? undefined : await readBody(req);
    const r = await fetch(target, { method: req.method, headers, body, redirect: 'follow', signal: AbortSignal.timeout(20000) });
    const buf = Buffer.from(await r.arrayBuffer());
    log(`[http] ${req.method} ${target.origin}${target.pathname} -> ${r.status} (${buf.length} bytes, ${Date.now() - t0} ms)`);
    reply(r.status, r.headers.get('content-type') || 'application/octet-stream', buf);
  })().catch((e) => {
    log(`[http] ${req.method} ${target.href} failed: ${e.cause?.code || e.message}`);
    reply(502, 'text/plain', 'relay could not reach ' + target.hostname + ': ' + (e.cause?.code || e.message));
  });
  return true;
}

module.exports = { handle, ALLOWED };
