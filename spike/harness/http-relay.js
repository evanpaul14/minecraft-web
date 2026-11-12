// The game's web requests (TeaVM's HttpURLConnection is an async XMLHttpRequest). Mojang's services (authlib: service
// discovery, profiles, the session join; skin textures; the server block list) send no CORS headers, so requests to them are
// rewritten to the dev server's relay, /mc-http?u=<url> (tools/http-proxy.cjs), which makes them from Node. Every other
// cross-origin request (Realms, telemetry, ...) still fails at once, as before. Loaded by the page and the server worker.
(() => {
  // Host suffixes; keep in sync with ALLOWED in tools/http-proxy.cjs.
  const ALLOWED = ['minecraftservices.com', 'mojang.com', 'minecraft.net', 'login.microsoftonline.com', 'user.auth.xboxlive.com', 'xsts.auth.xboxlive.com'];
  const allowed = (h) => ALLOWED.some((s) => h === s || h.endsWith('.' + s));
  const stats = { relayed: 0, refused: 0 };
  const open = XMLHttpRequest.prototype.open, setHeader = XMLHttpRequest.prototype.setRequestHeader;
  // A page-set Authorization header replaces the browser's basic-auth credentials for the site (Caddy's login in front of
  // /mc/), which then answers 401 and the browser asks for the password again. Relayed requests carry the game's token
  // (authlib's Bearer) as X-Mc-Authorization instead; the relay sends it on as Authorization.
  XMLHttpRequest.prototype.setRequestHeader = function (k, v) {
    return setHeader.call(this, this.mcwebRelayed && k.toLowerCase() === 'authorization' ? 'X-Mc-Authorization' : k, v);
  };
  XMLHttpRequest.prototype.open = function (m, u, ...r) {
    const url = new URL(u, location.href);
    this.mcwebRelayed = false;
    if (url.origin === location.origin) return open.call(this, m, u, ...r);
    if ((url.protocol === 'https:' || url.protocol === 'http:') && allowed(url.hostname)) { // the relay upgrades http (texture URLs) to https
      stats.relayed++; this.mcwebRelayed = true;
      return open.call(this, m, new URL('../mc-http', location.href).href + '?u=' + encodeURIComponent(url.href), ...r);
    }
    stats.refused++;
    throw new Error('network disabled: ' + u);
  };
  globalThis.mcwebHttpRelay = { stats, allowed };
})();
