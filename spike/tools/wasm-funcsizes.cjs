// Largest function bodies in a wasm module, with names from the name section.
// Usage: node tools/wasm-funcsizes.cjs <file.wasm> [top=15]
// V8 rejects a module with any function body over 7,654,321 bytes ("maximum function size").
const fs = require('fs');
const [file, topArg = '15'] = process.argv.slice(2);
const b = fs.readFileSync(file);
let p = 8;
const u32 = () => { let r = 0, s = 0, x; do { x = b[p++]; r += (x & 0x7f) * 2 ** s; s += 7; } while (x & 0x80); return r; };
let imported = 0, bodies = [];
const names = new Map();
while (p < b.length) {
  const id = b[p++], size = u32(), end = p + size;
  if (id === 2) { // imports: count function imports (they come first in the function index space)
    for (let n = u32(); n > 0; n--) {
      for (let s = 0; s < 2; s++) { const l = u32(); p += l; } // module, field (not "p += u32()": p is read before u32 moves it)
      const kind = b[p++];
      const valtype = () => { const t = b[p++]; if (t === 0x63 || t === 0x64) u32(); }; // (ref null? ht): LEB heap type
      const limits = () => { const f = b[p++]; u32(); if (f & 1) u32(); };
      if (kind === 0) { u32(); imported++; }
      else if (kind === 1) { valtype(); limits(); }
      else if (kind === 2) limits();
      else if (kind === 3) { valtype(); p++; }
      else if (kind === 4) { p++; u32(); }
    }
  } else if (id === 10) {
    for (let n = u32(), i = 0; i < n; i++) {
      const s = u32(), start = p;
      let locals = 0;
      for (let g = u32(); g > 0; g--) { locals += u32(); const t = b[p++]; if (t === 0x63 || t === 0x64) u32(); } // (ref null? ht): LEB heap type
      bodies.push({ idx: imported + i, size: s, off: start, locals });
      p = start + s;
    }
  } else if (id === 0) {
    const nl = u32(), nm = b.toString('utf8', p, p + nl); p += nl;
    if (nm === 'name') while (p < end) {
      const sub = b[p++], ss = u32(), se = p + ss;
      if (sub === 1) for (let n = u32(); n > 0; n--) { const i = u32(), l = u32(); names.set(i, b.toString('utf8', p, p + l)); p += l; }
      p = se;
    }
  }
  p = end;
}
const show = (f) => console.log(`${String(f.size).padStart(10)} B ${String(f.locals).padStart(7)} locals  @${f.off}  ${names.get(f.idx) || '#' + f.idx}`);
console.log(`${file}: ${bodies.length} functions (${imported} imported)`);
console.log('-- largest bodies'); [...bodies].sort((x, y) => y.size - x.size).slice(0, +topArg).forEach(show);
console.log('-- most locals'); [...bodies].sort((x, y) => y.locals - x.locals).slice(0, +topArg).forEach(show);
// V8's limits (src/wasm/wasm-limits.h): kV8MaxWasmFunctionSize 7654321, kV8MaxWasmFunctionLocals 50000.
const bad = bodies.filter((f) => f.size > 7654321 || f.locals > 50000);
console.log(bad.length ? `OVER V8 LIMITS: ${bad.length} function(s)` : 'within V8 limits (body size, locals)');
process.exitCode = bad.length ? 1 : 0;
