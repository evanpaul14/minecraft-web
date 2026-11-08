// Installs the resource bundle served at /res-bundle (see serve.cjs) as globalThis.mcwebResource / mcwebResourceIndex.
// The game reads resources synchronously, so the whole bundle is fetched first. Used by the page and the server worker.
// Layout: u32 LE header length, JSON header [{p, o, n, lib}], then the bytes.
globalThis.mcwebInstallBundle = function (buf) {
  const hl = new DataView(buf).getUint32(0, true);
  const entries = JSON.parse(new TextDecoder().decode(new Uint8Array(buf, 4, hl)));
  const base = 4 + hl, map = new Map(), jar = [];
  for (const e of entries) { if (!map.has(e.p) || !e.lib) map.set(e.p, e); if (!e.lib) jar.push(e.p); }
  const index = jar.join('\n');
  globalThis.mcwebResource = (p) => { const e = map.get(p); return e ? new Int8Array(buf, base + e.o, e.n) : null; };
  globalThis.mcwebResourceIndex = () => index;
  return entries.length;
};

// Message link between the page and the server worker, seen from Java as web.shim.WebNet. `target` is the Worker (page side)
// or the worker's global scope. Packets and closes go to one queue, files and control messages to another; both keep order.
globalThis.mcwebMakeNet = function (target) {
  const queue = () => { let a = [], h = 0; return {
    push(m) { a.push(m); },
    shift() { if (h >= a.length) return null; const m = a[h]; a[h++] = undefined; if (h > 4096 && h * 2 > a.length) { a = a.slice(h); h = 0; } return m; },
    get size() { return a.length - h; } }; };
  const packets = queue(), control = queue();
  return {
    packets, control,
    pollPacket: () => packets.shift(),
    pollControl: () => control.shift(),
    accept(m) { if (m.t === 'pkt' || m.t === 'close') packets.push(m); else control.push(m); },
    post(m) {
      const b = m.b;
      if (!b) return target.postMessage(m);
      // Transfer the bytes when the typed array owns its whole buffer; otherwise copy them out first.
      if (b.byteOffset !== 0 || b.byteLength !== b.buffer.byteLength) m.b = b.slice();
      try { target.postMessage(m, [m.b.buffer]); } catch (e) { m.b = b.slice(); target.postMessage(m); }
    },
  };
};
