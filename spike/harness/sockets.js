// TCP connections for multiplayer, carried over WebSockets to the relay in tools/ws-proxy.cjs (attached to harness/serve.cjs).
// Java side: web.shim.WebSockets / SocketConnection. Events are queued per socket and polled from the client thread:
//   {t:'open'}, {t:'data', b:Int8Array}, {t:'close', r:reason}.
// Bytes sent before the socket opens are queued here. The relay URL defaults to this page's own server; override with
// ?proxy=ws://host:port/mc-proxy on the page URL or globalThis.mcwebProxyUrl.
(() => {
  const socks = new Map();
  let next = 1;
  const proxyUrl = () => {
    const q = new URLSearchParams(location.search).get('proxy');
    if (q) return q;
    if (globalThis.mcwebProxyUrl) return globalThis.mcwebProxyUrl;
    return new URL('../mc-proxy', location.href).href.replace(/^http/, 'ws'); // relative to harness/, so it works under a path prefix
  };
  const reasonFor = (ev, opened) => {
    if (ev.reason) return ev.reason;
    if (!opened) return 'Could not reach the multiplayer relay (' + proxyUrl() + ')';
    return 'Connection closed (' + ev.code + ')';
  };

  globalThis.mcwebSockets = {
    open(host, port) {
      const id = next++;
      const s = { events: [], out: [], ws: null, opened: false, closed: false, up: 0, down: 0 };
      socks.set(id, s);
      const url = proxyUrl() + '?host=' + encodeURIComponent(host) + '&port=' + port;
      try { s.ws = new WebSocket(url); } catch (e) { s.events.push({ t: 'close', r: 'Bad relay URL: ' + e.message }); s.closed = true; return id; }
      s.ws.binaryType = 'arraybuffer';
      s.ws.onopen = () => { s.opened = true; s.events.push({ t: 'open' }); for (const b of s.out) s.ws.send(b); s.out.length = 0; };
      s.ws.onmessage = (ev) => { const b = new Int8Array(ev.data); s.down += b.length; s.events.push({ t: 'data', b }); };
      s.ws.onclose = (ev) => { if (!s.closed) { s.closed = true; s.events.push({ t: 'close', r: reasonFor(ev, s.opened) }); } };
      s.ws.onerror = () => {}; // followed by close
      console.log('[sockets] #' + id + ' -> ' + host + ':' + port + ' via ' + proxyUrl());
      return id;
    },
    send(id, b) {
      const s = socks.get(id);
      if (!s || s.closed) return;
      const copy = b.slice(); // the Java side reuses nothing, but the view may be over wasm memory
      s.up += copy.length;
      if (s.opened) s.ws.send(copy); else s.out.push(copy);
    },
    poll(id) {
      const s = socks.get(id);
      if (!s) return null;
      const e = s.events.shift() || null;
      if (e && e.t === 'close') socks.delete(id);
      return e;
    },
    close(id) {
      const s = socks.get(id);
      if (!s) return;
      socks.delete(id);
      s.closed = true;
      try { s.ws.close(1000, 'Client disconnected'); } catch {}
      console.log('[sockets] #' + id + ' closed by the client; ' + s.up + ' bytes up, ' + s.down + ' bytes down');
    },
    stats() { return [...socks.entries()].map(([id, s]) => ({ id, opened: s.opened, up: s.up, down: s.down, queued: s.events.length })); },
  };
})();
