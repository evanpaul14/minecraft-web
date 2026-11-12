// Summarises a V8 heap snapshot as a stream (snapshots of the game's 1+ GB heap are 5+ GB of JSON: too large for JSON.parse,
// and for the free disk on the dev Mac): sums self size and count per (node type, name) over the nodes array, then resolves
// the names from the strings array. WasmGC objects carry their wasm type name (module name section), so Java classes show by name.
// CLI: node tools/heap-summary.cjs <file.heapsnapshot> [top=60] [filter-regex]
// Module: const s = require('./heap-summary.cjs').summarizer(); s.feed(chunk)...; s.report(top, filter) -> text
// (cdp-run.cjs heapsnap= steps use the module, so the snapshot never touches the disk).
function summarizer() {
  let phase = 'header', head = '', F, typeIdx, nameIdx, sizeIdx, types;
  let cur = 0, inNum = false, field = 0, nodeType = 0, nodeName = 0, nodeCount = 0, totalSize = 0;
  const agg = new Map(); // type*2^32+name -> [count, size]
  let tail = '', strI = 0, strBuf = null, strEsc = false, wanted; const names = new Map();
  function feed(s) {
    let i = 0;
    if (phase === 'header') { head += s; const p = head.indexOf('"nodes":['); if (p < 0) return;
      const meta = JSON.parse(head.slice(0, p).trim().replace(/,$/, '') + '}').snapshot.meta;
      F = meta.node_fields.length; typeIdx = meta.node_fields.indexOf('type'); nameIdx = meta.node_fields.indexOf('name'); sizeIdx = meta.node_fields.indexOf('self_size');
      types = meta.node_types[typeIdx]; phase = 'nodes'; s = head.slice(p + 9); head = ''; }
    if (phase === 'nodes') {
      for (; i < s.length; i++) { const c = s.charCodeAt(i);
        if (c >= 48 && c <= 57) { cur = cur * 10 + (c - 48); inNum = true; continue; }
        if (inNum) { if (field === typeIdx) nodeType = cur; else if (field === nameIdx) nodeName = cur;
          else if (field === sizeIdx) { const k = nodeType * 4294967296 + nodeName; let a = agg.get(k); if (!a) agg.set(k, a = [0, 0]); a[0]++; a[1] += cur; nodeCount++; totalSize += cur; }
          field = (field + 1) % F; cur = 0; inNum = false; }
        if (c === 93) { phase = 'skip'; i++; break; } } // ']' ends the nodes array
      if (phase !== 'skip') return; s = s.slice(i); i = 0;
      wanted = new Set(); for (const k of agg.keys()) wanted.add(k % 4294967296);
    }
    if (phase === 'skip') { const t = tail + s, p = t.indexOf('"strings":['); if (p < 0) { tail = t.slice(-16); return; }
      phase = 'strings'; s = t.slice(p + 11); i = 0; }
    if (phase === 'strings') {
      for (; i < s.length; i++) { const c = s[i];
        if (strBuf === null) { if (c === '"') strBuf = []; else if (c === ']') { phase = 'done'; return; } continue; }
        if (strEsc) { strEsc = false; if (wanted.has(strI)) strBuf.push(c); continue; }
        if (c === '\\') { strEsc = true; if (wanted.has(strI)) strBuf.push(c); continue; }
        if (c === '"') { if (wanted.has(strI)) { const raw = strBuf.join(''); try { names.set(strI, JSON.parse('"' + raw + '"')); } catch { names.set(strI, raw); } }
          strI++; strBuf = null; continue; }
        if (wanted.has(strI) && strBuf.length < 2000) strBuf.push(c); }
    }
  }
  function report(top = 60, filt) {
    const rows = [...agg].map(([k, [n, sz]]) => ({ type: types[Math.floor(k / 4294967296)], name: names.get(k % 4294967296) ?? '?', n, sz }));
    const byType = new Map(); for (const r of rows) { const a = byType.get(r.type) || [0, 0]; a[0] += r.n; a[1] += r.sz; byType.set(r.type, a); }
    const mb = x => (x / 1048576).toFixed(1).padStart(8) + ' MB', out = [];
    out.push(`${nodeCount} nodes, ${mb(totalSize)} self size (phase ${phase})`, '', '== by node type ==');
    for (const [t, [n, sz]] of [...byType].sort((a, b) => b[1][1] - a[1][1])) out.push(`${mb(sz)} ${String(n).padStart(10)}   ${t}`);
    const rx = filt ? new RegExp(filt) : null;
    out.push('', `== top ${top} (type, name) by self size${rx ? ' matching ' + rx : ''} ==   size, count, avg`);
    for (const r of rows.filter(r => !rx || rx.test(r.name)).sort((a, b) => b.sz - a.sz).slice(0, top))
      out.push(`${mb(r.sz)} ${String(r.n).padStart(10)} ${String(Math.round(r.sz / r.n)).padStart(7)} B   ${r.type.padEnd(10)} ${r.name.slice(0, 140).replace(/\n/g, ' ')}`);
    return out.join('\n');
  }
  return { feed, report };
}
module.exports = { summarizer };
if (require.main === module) {
  const fs = require('fs'), { StringDecoder } = require('string_decoder');
  const [file, top, filt] = process.argv.slice(2), dec = new StringDecoder('utf8'), s = summarizer();
  fs.createReadStream(file, { highWaterMark: 8 << 20 }).on('data', b => s.feed(dec.write(b))).on('end', () => console.log(file + ': ' + s.report(+top || 60, filt)));
}
