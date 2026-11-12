// Microsoft account sign-in for the harness page: OAuth device code flow (the page shows a code, you enter it at
// microsoft.com/link), then Xbox Live -> XSTS -> Minecraft services token -> Java profile. The game is launched with that
// token (--accessToken/--uuid/--username), so authlib's session join, profile keys and skins work as on the
// desktop launcher. None of these endpoints send CORS headers: every request goes through the dev server's relay
// (/mc-http, tools/http-proxy.cjs).
//
// Client ID: an Azure app registration (personal Microsoft accounts, "Allow public client flows" on). Minecraft's
// login_with_xbox answers 403 for app IDs Mojang has not approved; the Microsoft and Xbox steps work before that.
// Set it once with ?msclient=<id> (kept in localStorage).
//
// Stored in IndexedDB (persist.js) under 'auth:ms': the Microsoft refresh token, and the Minecraft token with its expiry
// and profile, reused until an hour before it expires (it lasts 24 h).
globalThis.mcwebAuth = (() => {
  const KEY = 'auth:ms', SCOPE = 'XboxLive.signin offline_access';
  const MS = 'https://login.microsoftonline.com/consumers/oauth2/v2.0/';
  const enc = new TextEncoder(), dec = new TextDecoder();

  const clientId = () => {
    const p = new URLSearchParams(location.search).get('msclient');
    try { if (p) localStorage.setItem('mcweb.msClientId', p.trim()); return localStorage.getItem('mcweb.msClientId') || ''; }
    catch { return p || ''; }
  };

  class AuthError extends Error {}
  const relay = (url, init) => fetch(new URL('../mc-http', location.href).href + '?u=' + encodeURIComponent(url), init);
  const form = (o) => ({ method: 'POST', headers: { 'content-type': 'application/x-www-form-urlencoded', accept: 'application/json' },
    body: new URLSearchParams(o).toString() });
  const json = (o, extra) => ({ method: 'POST', headers: { 'content-type': 'application/json', accept: 'application/json', ...extra },
    body: JSON.stringify(o) });
  const read = async (r) => { const t = await r.text(); try { return t ? JSON.parse(t) : {}; } catch { return { raw: t }; } };

  async function load() {
    try { const e = (await mcwebPersist.load(KEY)).find(x => x.k === KEY); return e ? JSON.parse(dec.decode(e.b)) : null; }
    catch { return null; }
  }
  async function save(s) { mcwebPersist.put(KEY, new Int8Array(enc.encode(JSON.stringify(s)).buffer)); await mcwebPersist.settled(); }
  async function clear() { mcwebPersist.del(KEY); await mcwebPersist.settled(); }

  // ---- Microsoft ------------------------------------------------------------------------------------------------------
  async function deviceCode(id) {
    const r = await relay(MS + 'devicecode', form({ client_id: id, scope: SCOPE })), b = await read(r);
    if (!r.ok) throw new AuthError('Microsoft refused the sign-in request: ' + (b.error_description || b.error || r.status));
    return b; // device_code, user_code, verification_uri, interval, expires_in, message
  }
  async function pollToken(id, dc, signal) {
    let interval = (dc.interval || 5) * 1000;
    const until = Date.now() + (dc.expires_in || 900) * 1000;
    while (Date.now() < until) {
      await new Promise((res, rej) => { const t = setTimeout(res, interval); signal?.addEventListener('abort', () => { clearTimeout(t); rej(new AuthError('cancelled')); }); });
      const r = await relay(MS + 'token', form({ grant_type: 'urn:ietf:params:oauth:grant-type:device_code', client_id: id, device_code: dc.device_code }));
      const b = await read(r);
      if (r.ok) return b;
      if (b.error === 'authorization_pending') continue;
      if (b.error === 'slow_down') { interval += 5000; continue; }
      if (b.error === 'authorization_declined') throw new AuthError('sign-in was declined');
      if (b.error === 'expired_token') break;
      throw new AuthError('Microsoft sign-in failed: ' + (b.error_description || b.error || r.status));
    }
    throw new AuthError('the code expired before sign-in finished; try again');
  }
  async function refreshMs(id, refreshToken) {
    const r = await relay(MS + 'token', form({ grant_type: 'refresh_token', client_id: id, refresh_token: refreshToken, scope: SCOPE }));
    const b = await read(r);
    if (!r.ok) throw new AuthError('the saved Microsoft sign-in is no longer valid (' + (b.error || r.status) + '); sign in again');
    return b;
  }

  // ---- Xbox Live, XSTS, Minecraft -------------------------------------------------------------------------------------
  const XSTS_ERRORS = {
    2148916227: 'this account is banned from Xbox',
    2148916233: 'this Microsoft account has no Xbox profile yet: sign in once at xbox.com to create one',
    2148916235: 'Xbox Live is not available in this account\'s country',
    2148916236: 'this account needs adult verification (South Korea)', 2148916237: 'this account needs adult verification (South Korea)',
    2148916238: 'this is a child account: an adult must add it to a Microsoft family first',
  };
  async function minecraftToken(msAccessToken) {
    let r = await relay('https://user.auth.xboxlive.com/user/authenticate', json({
      Properties: { AuthMethod: 'RPS', SiteName: 'user.auth.xboxlive.com', RpsTicket: 'd=' + msAccessToken },
      RelyingParty: 'http://auth.xboxlive.com', TokenType: 'JWT' }, { 'x-xbl-contract-version': '1' }));
    let b = await read(r);
    if (!r.ok) throw new AuthError('Xbox Live sign-in failed (' + r.status + ')');
    const xbl = b.Token;
    r = await relay('https://xsts.auth.xboxlive.com/xsts/authorize', json({
      Properties: { SandboxId: 'RETAIL', UserTokens: [xbl] }, RelyingParty: 'rp://api.minecraftservices.com/', TokenType: 'JWT' },
      { 'x-xbl-contract-version': '1' }));
    b = await read(r);
    if (!r.ok) throw new AuthError(XSTS_ERRORS[b.XErr] || 'Xbox (XSTS) authorization failed (' + r.status + (b.XErr ? ', XErr ' + b.XErr : '') + ')');
    const uhs = b.DisplayClaims?.xui?.[0]?.uhs, xsts = b.Token;
    r = await relay('https://api.minecraftservices.com/authentication/login_with_xbox', json({ identityToken: 'XBL3.0 x=' + uhs + ';' + xsts }));
    b = await read(r);
    if (r.status === 403) throw new AuthError('Minecraft services refused this app (403): the client ID is not approved by Mojang yet');
    if (!r.ok) throw new AuthError('Minecraft sign-in failed (' + r.status + (b.errorMessage ? ': ' + b.errorMessage : '') + ')');
    return { token: b.access_token, expires: Date.now() + (b.expires_in || 86400) * 1000 };
  }
  async function profile(mcToken) {
    const r = await relay('https://api.minecraftservices.com/minecraft/profile', { headers: { 'x-mc-authorization': 'Bearer ' + mcToken, // not Authorization: see http-relay.js
      accept: 'application/json' } });
    const b = await read(r);
    if (r.status === 404) throw new AuthError('this account does not own Minecraft: Java Edition (no profile)');
    if (!r.ok) throw new AuthError('cannot read the Minecraft profile (' + r.status + ')');
    const id = b.id.replace(/^(.{8})(.{4})(.{4})(.{4})(.{12})$/, '$1-$2-$3-$4-$5');
    return { id, name: b.name };
  }

  /** Microsoft tokens -> stored session with a fresh Minecraft token and profile. */
  async function complete(ms) {
    const mc = await minecraftToken(ms.access_token), p = await profile(mc.token);
    const s = { refresh: ms.refresh_token, mc: mc.token, expires: mc.expires, profile: p, client: clientId() };
    await save(s);
    return s;
  }

  const api = {
    clientId,
    /** The stored account (no network), or null. */
    stored: load,
    /**
     * At boot: the account to launch with, refreshing the Minecraft token when it expires within the hour. Null when signed
     * out or the refresh fails (the reason goes to the log; the game then launches offline).
     */
    async launchAccount(log = console.log) {
      const s = await load();
      if (!s) return null;
      if (s.expires - Date.now() > 3600_000) return s;
      try {
        const id = s.client || clientId();
        if (!id) throw new AuthError('no client ID (?msclient=<id>)');
        const ms = await refreshMs(id, s.refresh);
        return await complete(ms);
      } catch (e) {
        log('auth: cannot refresh the Microsoft sign-in:', e.message, '- launching offline');
        return null;
      }
    },
    /**
     * Device code sign-in. onCode({user_code, verification_uri, message}) is called once the code is ready; resolves to the
     * stored session. signal (AbortSignal) cancels the wait.
     */
    async signIn(onCode, signal) {
      const id = clientId();
      if (!id) throw new AuthError('set the Azure app client ID first: open the page with ?msclient=<id>');
      const dc = await deviceCode(id);
      onCode(dc);
      return complete(await pollToken(id, dc, signal));
    },
    signOut: clear,
    AuthError,
  };

  /** The account bar on the harness page (#account): status, Sign in / Sign out, the device code while signing in. */
  api.mountUi = async (el, current) => {
    const s = await load();
    el.textContent = '';
    const status = document.createElement('span'), btn = document.createElement('button'), note = document.createElement('span');
    note.className = 'note';
    el.append(status, btn, note);
    const reloadHint = () => { const b = document.createElement('button'); b.textContent = 'Reload to play with it'; b.onclick = () => location.reload(); note.append(' ', b); };
    if (s) {
      status.textContent = 'Microsoft account: ' + s.profile.name + (current && current.profile.id === s.profile.id ? '' : ' (not in use by this session)');
      btn.textContent = 'Sign out';
      btn.onclick = async () => { await clear(); status.textContent = 'Signed out.'; btn.remove(); note.textContent = ''; reloadHint(); };
      if (!current) reloadHint();
      return;
    }
    status.textContent = 'Offline (not signed in)';
    btn.textContent = 'Sign in with Microsoft';
    btn.onclick = async () => {
      btn.disabled = true;
      const ac = new AbortController();
      try {
        const done = await api.signIn((dc) => {
          note.textContent = '';
          const a = document.createElement('a');
          a.href = dc.verification_uri; a.target = '_blank'; a.rel = 'noopener'; a.textContent = dc.verification_uri;
          const code = document.createElement('b'); code.textContent = dc.user_code; code.className = 'code';
          const cancel = document.createElement('button'); cancel.textContent = 'Cancel'; cancel.onclick = () => ac.abort();
          note.append('Open ', a, ' and enter ', code, ' ', cancel);
          navigator.clipboard?.writeText(dc.user_code).catch(() => {});
        }, ac.signal);
        status.textContent = 'Signed in as ' + done.profile.name + '.';
        btn.remove(); note.textContent = ''; reloadHint();
      } catch (e) {
        note.textContent = ' ' + (e instanceof AuthError ? e.message : 'sign-in failed: ' + (e.message || e));
        note.classList.add('bad');
        btn.disabled = false;
      }
    };
  };
  return api;
})();
