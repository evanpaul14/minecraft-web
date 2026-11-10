// Test stand-in for an online-mode server's login handshake, in front of a local offline-mode server. A client that logs in
// gets what an online-mode vanilla server sends: an RSA public key and a challenge (ClientboundHelloPacket); it answers with
// the AES shared secret and the challenge, both RSA-encrypted (ServerboundKeyPacket); from then on everything is AES/CFB8.
// The front checks the challenge, then connects to the offline backend, replays the client's handshake and login start
// unencrypted, and relays the rest, decrypting from the client and encrypting to it. Status pings pass through unchanged.
//
// shouldAuthenticate is false by default (the client skips the session join, so no Microsoft account is needed). With AUTH=1
// it is true, and the front asks sessionserver.mojang.com/session/minecraft/hasJoined like a real server: that only passes
// for a signed-in client.
//
// Usage: node tools/mc-encrypt-front.cjs [listenPort=25566] [backendHost:port=127.0.0.1:25565]
const net = require('net'), crypto = require('crypto');

const listenPort = +process.argv[2] || 25566;
const [backHost, backPort] = (process.argv[3] || '127.0.0.1:25565').split(':');
const AUTH = process.env.AUTH === '1';

const { publicKey, privateKey } = crypto.generateKeyPairSync('rsa', { modulusLength: 1024 });
const spki = publicKey.export({ type: 'spki', format: 'der' });

// --- wire helpers -------------------------------------------------------------------------------------------------------
function varint(n) { const o = []; do { let b = n & 0x7f; n >>>= 7; if (n) b |= 0x80; o.push(b); } while (n); return Buffer.from(o); }
function readVarint(b, p) {
  let v = 0, s = 0;
  for (let i = 0; i < 5; i++) {
    if (p >= b.length) return null;
    const x = b[p++]; v |= (x & 0x7f) << s; s += 7;
    if (!(x & 0x80)) return [v >>> 0, p];
  }
  throw new Error('varint too long');
}
const str = (s) => { const b = Buffer.from(s, 'utf8'); return Buffer.concat([varint(b.length), b]); };
const bytes = (b) => Buffer.concat([varint(b.length), b]);
const frame = (body) => Buffer.concat([varint(body.length), body]);
const packet = (id, ...parts) => frame(Buffer.concat([varint(id), ...parts]));
function readBytes(b, p) { const [n, q] = readVarint(b, p); return [b.subarray(q, q + n), q + n]; }
function readStr(b, p) { const [s, q] = readBytes(b, p); return [s.toString('utf8'), q]; }
/** Splits complete frames off the front of buf: [frames (with their length prefix), rest]. */
function frames(buf) {
  const out = []; let p = 0;
  for (;;) {
    const r = readVarint(buf, p); if (!r) break;
    const [len, q] = r; if (buf.length < q + len) break;
    out.push({ raw: buf.subarray(p, q + len), body: buf.subarray(q, q + len) }); p = q + len;
  }
  return [out, buf.subarray(p)];
}
/** Minecraft's server hash: SHA-1 as a signed two's-complement hex number. */
function serverHash(serverId, secret) {
  const h = crypto.createHash('sha1').update(Buffer.from(serverId, 'latin1')).update(secret).update(spki).digest();
  const neg = h[0] & 0x80;
  if (neg) { let carry = 1; for (let i = h.length - 1; i >= 0; i--) { const v = (~h[i] & 0xff) + carry; h[i] = v & 0xff; carry = v >> 8; } }
  return (neg ? '-' : '') + h.toString('hex').replace(/^0+/, '');
}

let nextId = 1;
net.createServer((client) => {
  const tag = `[front #${nextId++} ${client.remoteAddress}:${client.remotePort}]`;
  let state = 'handshake', buf = Buffer.alloc(0), replay = [], name = '?', challenge, backend = null, decipher, cipher;
  let up = 0, down = 0;
  const log = (...a) => console.log(tag, ...a);
  const done = (why) => { if (state === 'closed') return; state = 'closed'; log('closed:', why, `(${up} bytes up, ${down} down after encryption)`); client.destroy(); if (backend) backend.destroy(); };
  const kick = (msg) => { log('disconnecting:', msg); client.end(packet(0x00, str(JSON.stringify({ text: msg })))); state = 'closed'; };

  const startBackend = (encrypted) => {
    backend = net.connect({ host: backHost, port: +backPort }, () => {
      log('backend connected', encrypted ? '(relaying encrypted)' : '(status, passed through)');
      for (const r of replay) backend.write(r);
      replay = null;
      if (buf.length) { backend.write(buf); buf = Buffer.alloc(0); } // already decrypted
    });
    backend.on('data', (d) => { down += d.length; client.write(encrypted ? cipher.update(d) : d); });
    backend.on('error', (e) => { if (state !== 'closed') kick('Backend: ' + e.message); });
    backend.on('close', () => done('backend closed'));
  };

  client.on('data', (chunk) => {
    if (state === 'relay') { up += chunk.length; const d = decipher.update(chunk); if (!backend || replay) buf = Buffer.concat([buf, d]); else backend.write(d); return; }
    if (state === 'status') { if (replay) buf = Buffer.concat([buf, chunk]); else backend.write(chunk); return; }
    if (state === 'closed') return;
    buf = Buffer.concat([buf, chunk]);
    const [fs, rest] = frames(buf);
    buf = rest;
    for (let i = 0; i < fs.length; i++) {
      const f = fs[i];
      const [id, p] = readVarint(f.body, 0);
      if (state === 'handshake') {
        if (id !== 0) return kick('Expected a handshake');
        let q = p; const [proto, q1] = readVarint(f.body, q); const [host, q2] = readStr(f.body, q1); q = q2 + 2;
        const [intent] = readVarint(f.body, q);
        log(`handshake: protocol ${proto}, host ${host}, intent ${intent}`);
        replay.push(f.raw);
        if (intent === 1) { // status: pass through
          state = 'status';
          buf = Buffer.concat([...fs.slice(i + 1).map((x) => x.raw), buf]);
          startBackend(false);
          return;
        }
        state = 'login';
      } else if (state === 'login') {
        if (id !== 0) return kick('Expected login start');
        [name] = readStr(f.body, p);
        replay.push(f.raw);
        challenge = crypto.randomBytes(4);
        client.write(packet(0x01, str(''), bytes(spki), bytes(challenge), Buffer.from([AUTH ? 1 : 0])));
        log(`login start from ${name}; sent encryption request (shouldAuthenticate=${AUTH})`);
        state = 'key';
      } else if (state === 'key') {
        if (id !== 1) return kick('Expected an encryption response, got packet ' + id);
        const [encSecret, q1] = readBytes(f.body, p);
        const [encChallenge] = readBytes(f.body, q1);
        let secret, got;
        try {
          secret = crypto.privateDecrypt({ key: privateKey, padding: crypto.constants.RSA_PKCS1_PADDING }, encSecret);
          got = crypto.privateDecrypt({ key: privateKey, padding: crypto.constants.RSA_PKCS1_PADDING }, encChallenge);
        } catch (e) { return kick('Bad encryption response: ' + e.message); }
        if (!got.equals(challenge)) return kick('Challenge mismatch');
        if (secret.length !== 16) return kick('Shared secret is ' + secret.length + ' bytes');
        log(`encryption response OK: 128-bit secret, challenge matches`);
        decipher = crypto.createDecipheriv('aes-128-cfb8', secret, secret);
        cipher = crypto.createCipheriv('aes-128-cfb8', secret, secret);
        state = 'relay';
        const after = Buffer.concat([...fs.slice(i + 1).map((x) => x.raw), buf]);
        buf = after.length ? decipher.update(after) : Buffer.alloc(0);
        const go = () => startBackend(true);
        if (!AUTH) return go();
        const hash = serverHash('', secret);
        fetch(`https://sessionserver.mojang.com/session/minecraft/hasJoined?username=${encodeURIComponent(name)}&serverId=${hash}`)
          .then((r) => { log('hasJoined ->', r.status); if (r.status === 200) go(); else { client.write(cipher.update(packet(0x00, str(JSON.stringify({ translate: 'multiplayer.disconnect.unverified_username' }))))); done('not authenticated'); } })
          .catch((e) => kick('Session server: ' + e.message));
        return;
      }
    }
  });
  client.on('error', (e) => done(e.code || e.message));
  client.on('close', () => done('client closed'));
}).listen(listenPort, '127.0.0.1', () => console.log(`encrypting front on 127.0.0.1:${listenPort} -> ${backHost}:${backPort} (shouldAuthenticate=${AUTH})`));
