// World export/import (.zip) and storage status for the harness page. Works on IndexedDB directly (persist.js):
// a world is every 'vfs:/game/saves/<name>/...' key (level.dat, playerdata, ...) plus 'chan:/game/saves/<name>/...' (region
// files, opened through FileChannel). Zips use the desktop layout (<name>/level.dat, <name>/region/r.0.0.mca), so a world
// zipped from a desktop saves folder imports as is, and an exported one opens in the desktop game.
globalThis.mcwebWorlds = (() => {
  const SAVES = '/game/saves/';
  const enc = new TextEncoder(), dec = new TextDecoder();
  const crcTable = new Uint32Array(256).map((_, n) => { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xEDB88320 ^ (c >>> 1) : c >>> 1; return c >>> 0; });
  const crc32 = (b) => { let c = ~0; for (let i = 0; i < b.length; i++) c = crcTable[(c ^ b[i]) & 255] ^ (c >>> 8); return ~c >>> 0; };

  /** Stored (uncompressed) zip: region files are compressed already, and storing keeps export fast. */
  function zip(files) { // [{name, data: Uint8Array}]
    const parts = [], central = []; let off = 0;
    const d = new Date(), time = (d.getHours() << 11) | (d.getMinutes() << 5) | (d.getSeconds() >> 1),
      date = ((d.getFullYear() - 1980) << 9) | ((d.getMonth() + 1) << 5) | d.getDate();
    for (const f of files) {
      const name = enc.encode(f.name), crc = crc32(f.data), n = f.data.length;
      if (off + n > 0xFFFFFFF0) throw new Error('world too large for a zip without zip64');
      const h = new DataView(new ArrayBuffer(30));
      h.setUint32(0, 0x04034b50, true); h.setUint16(4, 20, true); h.setUint16(6, 0x0800, true); h.setUint16(8, 0, true);
      h.setUint16(10, time, true); h.setUint16(12, date, true); h.setUint32(14, crc, true); h.setUint32(18, n, true);
      h.setUint32(22, n, true); h.setUint16(26, name.length, true); h.setUint16(28, 0, true);
      const c = new DataView(new ArrayBuffer(46));
      c.setUint32(0, 0x02014b50, true); c.setUint16(4, 20, true); c.setUint16(6, 20, true); c.setUint16(8, 0x0800, true);
      c.setUint16(10, 0, true); c.setUint16(12, time, true); c.setUint16(14, date, true); c.setUint32(16, crc, true);
      c.setUint32(20, n, true); c.setUint32(24, n, true); c.setUint16(28, name.length, true); c.setUint32(42, off, true);
      parts.push(h.buffer, name, f.data); central.push(c.buffer, name);
      off += 30 + name.length + n;
    }
    const cdSize = central.reduce((s, p) => s + p.byteLength, 0), e = new DataView(new ArrayBuffer(22));
    e.setUint32(0, 0x06054b50, true); e.setUint16(8, files.length, true); e.setUint16(10, files.length, true);
    e.setUint32(12, cdSize, true); e.setUint32(16, off, true);
    return new Blob([...parts, ...central, e.buffer], { type: 'application/zip' });
  }

  /** Entries of a zip (stored or deflated), as [{name, data: Uint8Array}]; directories are skipped. */
  async function unzip(buf) {
    const v = new DataView(buf), u8 = new Uint8Array(buf);
    let eocd = -1;
    for (let i = buf.byteLength - 22; i >= Math.max(0, buf.byteLength - 65557); i--) if (v.getUint32(i, true) === 0x06054b50) { eocd = i; break; }
    if (eocd < 0) throw new Error('not a zip file');
    const count = v.getUint16(eocd + 10, true); let p = v.getUint32(eocd + 16, true);
    if (p === 0xFFFFFFFF) throw new Error('zip64 archives are not supported');
    const out = [];
    for (let i = 0; i < count; i++) {
      if (v.getUint32(p, true) !== 0x02014b50) throw new Error('corrupt zip central directory');
      const method = v.getUint16(p + 10, true), csize = v.getUint32(p + 20, true), nlen = v.getUint16(p + 28, true),
        xlen = v.getUint16(p + 30, true), clen = v.getUint16(p + 32, true), loc = v.getUint32(p + 42, true);
      const name = dec.decode(u8.subarray(p + 46, p + 46 + nlen));
      p += 46 + nlen + xlen + clen;
      if (name.endsWith('/')) continue;
      const start = loc + 30 + v.getUint16(loc + 26, true) + v.getUint16(loc + 28, true), raw = u8.subarray(start, start + csize);
      let data;
      if (method === 0) data = raw.slice();
      else if (method === 8) data = new Uint8Array(await new Response(new Blob([raw]).stream().pipeThrough(new DecompressionStream('deflate-raw'))).arrayBuffer());
      else throw new Error('unsupported zip compression method ' + method + ' (' + name + ')');
      out.push({ name, data });
    }
    return out;
  }

  async function list() {
    const names = new Set();
    for (const pre of ['vfs:', 'chan:']) for (const e of await mcwebPersist.keys(pre + SAVES)) {
      const rest = e.slice(pre.length + SAVES.length), i = rest.indexOf('/');
      if (i > 0) names.add(rest.slice(0, i));
    }
    return [...names].sort();
  }

  async function exportWorld(name) {
    const { blob, files } = await zipWorld(name), a = document.createElement('a');
    a.href = URL.createObjectURL(blob); a.download = name + '.zip'; a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 60000);
    return { files, bytes: blob.size };
  }

  async function zipWorld(name) {
    const root = SAVES + name + '/', files = [];
    for (const pre of ['vfs:', 'chan:']) for (const e of await mcwebPersist.load(pre + root)) {
      const rel = e.k.slice(pre.length + root.length);
      if (rel === 'session.lock') continue;
      files.push({ name: name + '/' + rel, data: new Uint8Array(e.b.buffer, e.b.byteOffset, e.b.byteLength) });
    }
    if (!files.length) throw new Error('no saved files for ' + name);
    return { blob: zip(files), files: files.length };
  }

  /** Imports a world zip under a free folder name; the page must reload to list it (the game read the saves at boot). */
  async function importWorld(file) {
    const entries = await unzip(await file.arrayBuffer());
    const lvl = entries.filter(e => /(^|\/)level\.dat$/.test(e.name)).sort((a, b) => a.name.length - b.name.length)[0];
    if (!lvl) throw new Error('no level.dat in ' + file.name + ': not a Minecraft world');
    const prefix = lvl.name.slice(0, lvl.name.length - 'level.dat'.length); // '' or 'World/' (or deeper)
    const base = ((prefix ? prefix.slice(0, -1).split('/').pop() : file.name.replace(/\.zip$/i, '')) || 'Imported World')
      .replace(/[\/\\:*?"<>|\u0000-\u001f]/g, '_');
    const taken = new Set(await list());
    let name = base; for (let i = 2; taken.has(name); i++) name = base + ' (' + i + ')';
    let n = 0, bytes = 0;
    for (const e of entries) {
      if (!e.name.startsWith(prefix)) continue;
      const rel = e.name.slice(prefix.length);
      if (!rel || rel === 'session.lock' || rel.split('/').includes('..')) continue;
      // Region-format files (region, entities, poi) are opened through FileChannel; everything else through the file system.
      const key = (rel.endsWith('.mca') ? 'chan:' : 'vfs:') + SAVES + name + '/' + rel;
      mcwebPersist.put(key, new Int8Array(e.data.buffer, e.data.byteOffset, e.data.byteLength)); n++; bytes += e.data.length;
    }
    await mcwebPersist.settled();
    const s = mcwebPersist.stats(); if (s.failures) throw new Error(s.failures + ' writes failed (storage full?)');
    return { name, files: n, bytes };
  }

  async function storage() {
    const st = navigator.storage, r = { persisted: null, usage: null, quota: null };
    try { if (st && st.persisted) r.persisted = await st.persisted(); } catch {}
    try { if (st && st.estimate) Object.assign(r, await st.estimate()); } catch {}
    return r;
  }

  // ---- page UI: a bar under the canvas -----------------------------------------------------------------------------------
  function mountUi(el) {
    const mb = (b) => b == null ? '?' : (b / 1048576).toFixed(b < 10485760 ? 1 : 0) + ' MB';
    el.innerHTML = '<label>World <select id="w-sel"></select></label> <button id="w-exp">Export .zip</button> ' +
      '<button id="w-imp">Import .zip</button><input id="w-file" type="file" accept=".zip,application/zip" hidden> ' +
      '<button id="p-imp" title="Adds a resource pack (.zip) to the game\'s pack folder">Import pack</button>' +
      '<input id="p-file" type="file" accept=".zip,application/zip" multiple hidden> ' +
      '<button id="s-imp" title="Sets your own skin from a .png (64x64 or legacy 64x32). Rejoin the world to see it.">Skin</button>' +
      '<button id="s-arms" data-v="auto" title="Arm model: wide (Steve, 4 px arms) or slim (Alex, 3 px arms). Auto reads it from the image; click to change.">arms: auto</button>' +
      '<button id="s-rm" title="Back to your account skin / the default">Remove skin</button>' +
      '<input id="s-file" type="file" accept="image/png" hidden> ' +
      '<span id="w-store"></span> <span id="w-msg"></span><div id="shots"></div>';
    const $ = (id) => el.querySelector('#' + id), msg = (t, bad) => { $('w-msg').textContent = t; $('w-msg').className = bad ? 'bad' : ''; };
    const refresh = async () => {
      try {
        const names = await list(), sel = $('w-sel'), cur = sel.value;
        sel.innerHTML = names.map(n => '<option></option>').join('');
        names.forEach((n, i) => { sel.options[i].value = sel.options[i].textContent = n; });
        if (names.includes(cur)) sel.value = cur;
        $('w-exp').disabled = !names.length;
        const s = await storage();
        $('w-store').textContent = 'storage ' + mb(s.usage) + ' of ' + mb(s.quota) +
          (s.persisted === false ? ' (not persistent: the browser may clear it under storage pressure; export to back up)' : '');
        $('w-store').className = s.persisted === false || (s.quota && s.usage > 0.9 * s.quota) ? 'warn' : '';
      } catch (e) { msg('storage unavailable: ' + (e.message || e), true); }
    };
    $('w-exp').onclick = async () => { const n = $('w-sel').value; msg('exporting ' + n + '...');
      try { const r = await exportWorld(n); msg('exported ' + n + ' (' + r.files + ' files, ' + mb(r.bytes) + '). Leave the world first to include the last ~10 s of play.'); }
      catch (e) { msg('export failed: ' + (e.message || e), true); } };
    $('w-imp').onclick = () => $('w-file').click();
    $('w-file').onchange = async () => { const f = $('w-file').files[0]; $('w-file').value = ''; if (!f) return; msg('importing ' + f.name + '...');
      try { const r = await importWorld(f); await refresh();
        msg('imported "' + r.name + '" (' + r.files + ' files, ' + mb(r.bytes) + '). ');
        const b = document.createElement('button'); b.textContent = 'Reload to see it in the world list'; b.onclick = () => location.reload(); $('w-msg').append(b); }
      catch (e) { msg('import failed: ' + (e.message || e), true); } };
    // Resource packs: the button writes into the pack folder directly; on the Resource Packs screen ("Open Pack Folder", or
    // dropping files on the canvas) files go through the game's own drop handling, which asks and then copies them in.
    let pickForGame = false;
    $('p-imp').onclick = () => { pickForGame = false; $('p-file').click(); };
    $('p-file').onchange = async () => { const fs = [...$('p-file').files]; $('p-file').value = ''; if (!fs.length) return;
      if (pickForGame) { mcwebHost.dropFiles(fs); return; }
      for (const f of fs) await mcwebHost.importPack(f);
      msg('added ' + fs.map(f => f.name).join(', ') + ' to the resource pack folder: enable it under Options > Resource Packs.'); };
    // Custom skin: normalised here (legacy 64x32 -> 64x64 with mirrored limbs, base layers made opaque, as vanilla's skin
    // downloader does) so the game only decodes a plain 64x64 PNG. Slim arms are detected from the empty fourth arm column.
    const prepareSkin = async (file) => {
      const bmp = await createImageBitmap(file);
      if (bmp.width !== 64 || (bmp.height !== 64 && bmp.height !== 32)) throw new Error('a skin is 64x64 (or legacy 64x32), this is ' + bmp.width + 'x' + bmp.height);
      const cv = new OffscreenCanvas(64, 64), cx = cv.getContext('2d', { willReadFrequently: true });
      cx.drawImage(bmp, 0, 0);
      const img = cx.getImageData(0, 0, 64, 64), d = img.data;
      const px = (x, y) => (y * 64 + x) * 4;
      const copyFlip = (sx, sy, dx, dy, w, h) => { // horizontally mirrored copy of a rectangle
        for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) { const a = px(sx + w - 1 - x, sy + y), b = px(dx + x, dy + y); for (let i = 0; i < 4; i++) d[b + i] = d[a + i]; } };
      if (bmp.height === 32) { // legacy: the left limbs are the right ones mirrored
        for (const [sx, sy, dx, dy] of [[0, 16, 16, 48], [40, 16, 32, 48]]) {
          copyFlip(sx + 4, sy, dx + 4, dy, 4, 4); copyFlip(sx + 8, sy, dx + 8, dy, 4, 4);             // top, bottom
          copyFlip(sx + 8, sy + 4, dx, dy + 4, 4, 12); copyFlip(sx, sy + 4, dx + 8, dy + 4, 4, 12);   // outer and inner sides swap
          copyFlip(sx + 4, sy + 4, dx + 4, dy + 4, 4, 12); copyFlip(sx + 12, sy + 4, dx + 12, dy + 4, 4, 12); // front, back
        }
      }
      let slim = 0;
      if (bmp.height === 64) { // a slim right arm is 3 wide: column 55 of its back face is empty
        slim = 1; for (let y = 20; y < 32 && slim; y++) if (d[px(55, y) + 3]) slim = 0;
      }
      for (const [x0, y0, x1, y1] of [[0, 0, 32, 16], [0, 16, 64, 32], [16, 48, 48, 64]]) // base layers are opaque
        for (let y = y0; y < y1; y++) for (let x = x0; x < x1; x++) d[px(x, y) + 3] = 255;
      cx.putImageData(img, 0, 0);
      return { png: d.slice().buffer, // raw RGBA, 64x64
        slim, legacy: bmp.height === 32 };
    };
    $('s-imp').onclick = () => $('s-file').click();
    $('s-arms').onclick = () => { const b = $('s-arms'), v = { auto: 'wide', wide: 'slim', slim: 'auto' }[b.dataset.v]; b.dataset.v = v; b.textContent = 'arms: ' + v; };
    $('s-file').onchange = async () => { const f = $('s-file').files[0]; $('s-file').value = ''; if (!f) return;
      try {
        const r = await prepareSkin(f), arms = $('s-arms').dataset.v, slim = arms === 'auto' ? r.slim : arms === 'slim' ? 1 : 0;
        mcwebHost.importSkin(r.png, slim);
        msg('skin set from ' + f.name + ' (' + (slim ? 'slim' : 'wide') + ' arms' + (arms === 'auto' ? ', detected' : '') + (r.legacy ? ', converted from the legacy format' : '') + '). Rejoin the world to see it.');
      } catch (e) { msg('skin import failed: ' + (e.message || e), true); } };
    $('s-rm').onclick = () => { mcwebHost.importSkin(null, 2); msg('custom skin removed. Rejoin the world to apply.'); };
    mcwebHost.onOpenPath = (p) => {
      if (/\/resourcepacks\/?$/.test(p)) { pickForGame = true; $('p-file').click(); return; }
      const m = /\/screenshots\/([^/]+\.png)$/.exec(p); // TeaVM's Path.toUri drops the /game prefix
      if (m) { const s = shots.find(s => s.name === m[1]); if (s) download(s.url, s.name); return; }
      msg('cannot open ' + p + ' in the browser', true);
    };
    // Screenshots (F2): saved under /game/screenshots (IndexedDB); the newest show as thumbnails that download on click.
    const shots = [];
    const download = (url, name) => { const a = document.createElement('a'); a.href = url; a.download = name; a.click(); };
    const showShot = (name, bytes) => {
      const url = URL.createObjectURL(new Blob([bytes], { type: 'image/png' }));
      shots.unshift({ name, url });
      const a = document.createElement('a'); a.href = url; a.download = name; a.title = name + ' (click to download)';
      a.innerHTML = '<img>'; a.firstChild.src = url;
      $('shots').prepend(a);
      while (shots.length > 12) { URL.revokeObjectURL(shots.pop().url); $('shots').lastChild.remove(); }
    };
    mcwebHost.onScreenshot = (name, png) => { console.log('[page] screenshot ' + name + ' ' + png.length + ' bytes'); showShot(name, new Uint8Array(png)); msg('screenshot ' + name + ' saved (click the thumbnail to download)'); };
    mcwebPersist.load('vfs:/game/screenshots/').then(es => es.filter(e => e.b.length).sort((a, b) => a.k < b.k ? -1 : 1).slice(-12)
      .forEach(e => showShot(e.k.slice('vfs:/game/screenshots/'.length), e.b)), () => {});
    refresh(); setInterval(refresh, 30000);
    // Failed writes (quota, eviction) are otherwise only in the console: make them visible, from the page or the worker.
    return (line) => { if (line.includes('[persist] write failed')) msg('Saving to browser storage failed: ' + line.replace(/^.*write failed:\s*/, '') +
      '. Free space or export your worlds; progress since then may be lost.', true); };
  }

  return { list, exportWorld, zipWorld, importWorld, storage, zip, unzip, mountUi };
})();
