// WebSocket-to-TCP relay for multiplayer: the page opens ws://<dev server>/mc-proxy?host=H&port=P and every binary message
// is written to a TCP socket to H:P; bytes from the server come back as binary messages (no framing of our own, the game's
// length-prefixed packets pass through unchanged). Dependency-free RFC 6455 server side (binary/continuation/ping/close).
//
// Only connections from this machine are accepted (the relay would otherwise be an open proxy on the LAN).
// Used by harness/serve.cjs; standalone: node tools/ws-proxy.cjs [port]
const net = require('net'), crypto = require('crypto');

const GUID = '258EAFA5-E914-47DA-95CA-C5AB0DC85B11';
const isLoopback = (a) => a === '127.0.0.1' || a === '::1' || a === '::ffff:127.0.0.1';

function frame(opcode, payload) {
  const n = payload.length;
  const head = n < 126 ? Buffer.from([0x80 | opcode, n])
    : n < 65536 ? Buffer.from([0x80 | opcode, 126, n >> 8, n & 255])
    : (() => { const b = Buffer.alloc(10); b[0] = 0x80 | opcode; b[1] = 127; b.writeBigUInt64BE(BigInt(n), 2); return b; })();
  return Buffer.concat([head, payload]);
}

function closeFrame(code, reason) {
  const r = Buffer.from(String(reason).slice(0, 120));
  const b = Buffer.alloc(2 + r.length); b.writeUInt16BE(code, 0); r.copy(b, 2);
  return frame(8, b);
}

/** Handles an HTTP upgrade request for /mc-proxy; returns false when the request is not for the relay. */
function handleUpgrade(req, sock, log = console.log) {
  const u = new URL(req.url, 'http://x');
  if (u.pathname !== '/mc-proxy') return false;
  const key = req.headers['sec-websocket-key'];
  if (!key || !isLoopback(sock.remoteAddress)) { sock.end('HTTP/1.1 403 Forbidden\r\n\r\n'); return true; }
  const host = u.searchParams.get('host'), port = +u.searchParams.get('port');
  if (!host || !(port > 0 && port < 65536)) { sock.end('HTTP/1.1 400 Bad Request\r\n\r\n'); return true; }
  const accept = crypto.createHash('sha1').update(key + GUID).digest('base64');
  sock.write('HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ' + accept + '\r\n\r\n');
  sock.setNoDelay(true);

  const tag = `[proxy ${host}:${port}]`;
  let closed = false, up = 0, down = 0;
  const finish = (code, reason) => {
    if (closed) return; closed = true;
    log(`${tag} closed (${reason}); ${up} bytes up, ${down} bytes down`);
    try { sock.end(closeFrame(code, reason)); } catch {}
    tcp.destroy();
  };
  const tcp = net.connect({ host, port });
  tcp.setNoDelay(true);
  const queued = [];
  let connected = false;
  tcp.on('connect', () => { connected = true; log(`${tag} connected`); for (const b of queued) tcp.write(b); queued.length = 0; });
  tcp.on('data', (b) => { down += b.length; if (!closed) sock.write(frame(2, b)); });
  tcp.on('error', (e) => finish(4000, e.code === 'ECONNREFUSED' ? 'Connection refused' : e.code || e.message));
  tcp.on('close', () => finish(1000, 'Server closed the connection'));

  let buf = Buffer.alloc(0), parts = [];
  sock.on('data', (chunk) => {
    buf = buf.length ? Buffer.concat([buf, chunk]) : chunk;
    for (;;) {
      if (buf.length < 2) return;
      const fin = buf[0] & 0x80, op = buf[0] & 15, masked = buf[1] & 0x80;
      let len = buf[1] & 127, off = 2;
      if (len === 126) { if (buf.length < 4) return; len = buf.readUInt16BE(2); off = 4; }
      else if (len === 127) { if (buf.length < 10) return; len = Number(buf.readBigUInt64BE(2)); off = 10; }
      const mask = masked ? off : -1; if (masked) off += 4;
      if (buf.length < off + len) return;
      const payload = Buffer.from(buf.subarray(off, off + len));
      if (masked) for (let i = 0; i < len; i++) payload[i] ^= buf[mask + (i & 3)];
      buf = buf.subarray(off + len);
      if (op === 8) return finish(1000, 'Client closed');
      if (op === 9) { sock.write(frame(10, payload)); continue; }
      if (op === 10) continue;
      parts.push(payload);
      if (!fin) continue;
      const data = parts.length === 1 ? parts[0] : Buffer.concat(parts); parts = [];
      up += data.length;
      if (connected) tcp.write(data); else queued.push(data);
    }
  });
  sock.on('error', () => finish(1001, 'Page went away'));
  sock.on('close', () => finish(1001, 'Page went away'));
  return true;
}

module.exports = { handleUpgrade };

if (require.main === module) {
  const http = require('http');
  const port = +process.argv[2] || 8098;
  const server = http.createServer((req, res) => { res.writeHead(404); res.end(); });
  server.on('upgrade', (req, sock) => { if (!handleUpgrade(req, sock)) sock.destroy(); });
  server.listen(port, () => console.log('ws proxy on ws://localhost:' + port + '/mc-proxy?host=H&port=P'));
}
