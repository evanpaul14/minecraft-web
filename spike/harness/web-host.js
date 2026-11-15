// JS side of the window/input shim (web.shim.WebHost). Defines globalThis.mcwebHost.
//
// Browser: mcwebHost.attach(canvas) wires DOM events into an SDL-numbered event queue.
// Node / no canvas: the host is headless (854x480, no input) so the game can still boot.
//
// Event objects are { t, i1, i2, i3, f1, f2, f3, f4, s } where t is the SDL3 event type:
//   key:      i1 scancode, i2 keycode, i3 repeat, f1 modifiers
//   text:     s text;  editing: s text, i1 start, i2 length
//   motion:   f1 x, f2 y (CSS px, window-relative), f3 xrel, f4 yrel
//   button:   i1 SDL button (1 left, 2 middle, 3 right, 4/5 extra)
//   wheel:    f1 x, f2 y (SDL sign convention: positive y = away from the user)
//   window:   i1/i2 = data1/data2 (size, position)
(function (g) {
  'use strict';

  // DOM KeyboardEvent.code -> [SDL scancode, SDL keycode]. Keycode is the unshifted character where one exists,
  // otherwise scancode | SDLK_SCANCODE_MASK (1<<30).
  const MASK = 0x40000000;
  const KEYS = {};
  const def = (code, sc, kc) => { KEYS[code] = [sc, kc === undefined ? (sc | MASK) : kc]; };
  for (let i = 0; i < 26; i++) def('Key' + String.fromCharCode(65 + i), 4 + i, 97 + i);
  for (let i = 1; i <= 9; i++) def('Digit' + i, 29 + i, 48 + i);
  def('Digit0', 39, 48);
  def('Enter', 40, 13); def('Escape', 41, 27); def('Backspace', 42, 8); def('Tab', 43, 9); def('Space', 44, 32);
  def('Minus', 45, 45); def('Equal', 46, 61); def('BracketLeft', 47, 91); def('BracketRight', 48, 93);
  def('Backslash', 49, 92); def('Semicolon', 51, 59); def('Quote', 52, 39); def('Backquote', 53, 96);
  def('Comma', 54, 44); def('Period', 55, 46); def('Slash', 56, 47); def('CapsLock', 57);
  for (let i = 1; i <= 12; i++) def('F' + i, 57 + i);
  def('PrintScreen', 70); def('ScrollLock', 71); def('Pause', 72); def('Insert', 73); def('Home', 74);
  def('PageUp', 75); def('Delete', 76, 127); def('End', 77); def('PageDown', 78);
  def('ArrowRight', 79); def('ArrowLeft', 80); def('ArrowDown', 81); def('ArrowUp', 82);
  def('NumLock', 83); def('NumpadDivide', 84); def('NumpadMultiply', 85); def('NumpadSubtract', 86);
  def('NumpadAdd', 87); def('NumpadEnter', 88);
  for (let i = 1; i <= 9; i++) def('Numpad' + i, 88 + i);
  def('Numpad0', 98); def('NumpadDecimal', 99); def('NumpadEqual', 103);
  for (let i = 13; i <= 24; i++) def('F' + i, 104 + (i - 13));
  def('ContextMenu', 118);
  def('ControlLeft', 224); def('ShiftLeft', 225); def('AltLeft', 226); def('MetaLeft', 227);
  def('ControlRight', 228); def('ShiftRight', 229); def('AltRight', 230); def('MetaRight', 231);

  // SDL_Keymod bits.
  const MOD = { ShiftLeft: 0x1, ShiftRight: 0x2, ControlLeft: 0x40, ControlRight: 0x80, AltLeft: 0x100, AltRight: 0x200,
    MetaLeft: 0x400, MetaRight: 0x800 };
  const MOD_NUM = 0x1000, MOD_CAPS = 0x2000;
  const IS_MAC = typeof navigator !== 'undefined' && /Mac|iPhone|iPad/.test(navigator.platform || navigator.userAgent || '');

  // SDL system cursor id (SDL_SystemCursor) -> CSS cursor.
  const CURSORS = ['default', 'text', 'wait', 'crosshair', 'progress', 'nwse-resize', 'nesw-resize', 'ew-resize',
    'ns-resize', 'move', 'not-allowed', 'pointer'];


  // The game's matrices and UVs assume GL render-target memory order (row 0 = NDC y -1); WebGPU has row 0 at NDC y +1.
  // Negate clip-space y at the end of every vertex entry point so render targets match GL byte for byte.
  const stripAttrs = (t) => t.replace(/@\w+(\([^)]*\))?\s*/g, '');
  function flipVertexY(code, name) {
    const m = /@vertex\s+fn\s+(\w+)\s*\(/.exec(code);
    if (!m) return code;
    let i = m.index + m[0].length, depth = 1;
    const ps = i;
    while (i < code.length && depth > 0) { const c = code[i++]; if (c === '(') depth++; else if (c === ')') depth--; }
    const params = code.slice(ps, i - 1);
    const rm = /^\s*->\s*([^{]+?)\s*\{/.exec(code.slice(i));
    const ret = rm && stripAttrs(rm[1]).trim();
    const sm = ret && new RegExp('struct\\s+' + ret + '\\s*\\{([^}]*)\\}').exec(code);
    const pm = sm && /@builtin\(position\)\s*(?:@invariant\s*)?(\w+)/.exec(sm[1]);
    if (!pm) { console.warn('[wgsl] cannot flip clip y for', name); return code; }
    const args = []; let d = 0, cur = '';
    for (const c of params + ',') { if (c === '(' || c === '<') d++; else if (c === ')' || c === '>') d--; if (c === ',' && d === 0) { if (cur.trim()) args.push(cur.trim()); cur = ''; } else cur += c; }
    const plain = args.map(stripAttrs);
    const names = plain.map(a => a.split(':')[0].trim());
    const fn = m[1], bodyStart = i + rm[0].length;
    return code.slice(0, m.index) + 'fn ' + fn + '_orig(' + plain.join(', ') + ') -> ' + ret + ' {' + code.slice(bodyStart)
      + '\n@vertex fn ' + fn + '(' + params + ') -> ' + ret + ' {\n  var o = ' + fn + '_orig(' + names.join(', ') + ');\n  o.' + pm[1] + '.y = -o.' + pm[1] + '.y;\n  return o;\n}\n';
  }

  // Frame-time summary since the last call (and resets it): count, fps, percentiles and frames over 33/50/100 ms.
  globalThis.mcwebFrameStats = (label = '') => {
    const t = host.frameTimes; host.frameTimes = [];
    if (!t.length) return '[frames] ' + label + ' none';
    const s = [...t].sort((a, b) => a - b), sum = t.reduce((a, b) => a + b, 0);
    const p = (q) => s[Math.min(s.length - 1, Math.floor(q * s.length))].toFixed(1);
    const over = (ms) => t.filter((x) => x > ms).length;
    return `[frames] ${label} n=${t.length} fps=${(1000 * t.length / sum).toFixed(1)} p50=${p(0.5)} p90=${p(0.9)} p99=${p(0.99)} max=${s.at(-1).toFixed(0)} ms; >33ms ${over(33)} >50ms ${over(50)} >100ms ${over(100)} (${(over(50) * 1000 / sum).toFixed(2)}/s >50ms)`;
  };

  // Live GPU buffers and textures by label (sizes; every WebGpuBuffer and every non-render-target texture also keeps a CPU
  // copy of the same size on the Java heap).
  globalThis.mcwebGpuMem = (top = 12) => {
    const by = new Map(); let bufs = 0, texs = 0;
    const add = (k, n) => by.set(k, (by.get(k) || 0) + n);
    for (const b of host.buffers.values()) { bufs += b.size; add('buf ' + (b.label || '?').replace(/[0-9]+/g, '#'), b.size); }
    for (const t of host.textures.values()) {
      let n = 0; for (let m = 0; m < t.mipLevelCount; m++) n += Math.max(1, t.width >> m) * Math.max(1, t.height >> m) * t.depthOrArrayLayers * 4;
      texs += n; add('tex ' + (t.label || '?').replace(/[0-9]+/g, '#') + ' ' + t.format, n);
    }
    const mb = (n) => (n / 1048576).toFixed(1);
    return `[gpumem] buffers ${host.buffers.size} = ${mb(bufs)} MB, textures ${host.textures.size} = ${mb(texs)} MB; top: `
      + [...by].sort((a, b) => b[1] - a[1]).slice(0, top).map(([k, v]) => `${k} ${mb(v)}`).join(' | ');
  };

  const host = {
    canvas: null,
    width: 854, height: 480, x: 0, y: 0, dpr: 1,
    screenW: 1920, screenH: 1080, refreshRate: 60,
    fullscreen: false,
    mouseX: 0, mouseY: 0,
    mods: 0,
    clipboard: '',
    queue: [],
    held: new Set(),        // SDL scancodes currently down
    heldCodes: new Set(),   // DOM codes currently down (for modifier bits)
    textInput: false,
    wantRelative: false,
    wantGrab: false,
    title: 'Minecraft',
    headless: true,

    push(e) { host.queue.push(Object.assign({ t: 0, i1: 0, i2: 0, i3: 0, f1: 0, f2: 0, f3: 0, f4: 0, s: null }, e)); },
    poll() { return host.queue.length ? host.queue.shift() : null; },
    // Drop pending keyboard/mouse/text events (focus changes, screen switches); window events stay.
    flushInput() { host.queue = host.queue.filter(e => e.t < 768 || e.t > 1027); },

    keyDown(sc) { return host.held.has(sc); },

    // Surface over the canvas's WebGPU context. Real rendering arrives with textures/encoders; for now the
    // surface configures the context (when a device exists) and clears it on present so the canvas shows life.
    // Present modes: 0 IMMEDIATE, 1 MAILBOX, 2 FIFO, 3 FIFO_RELAXED (WebGPU always presents vsynced).
    gpuDevice: null, gpuContext: null, surfaceCfg: null, surfaceTex: null,
    surfaceConfigure(w, h, mode) {
      host.surfaceCfg = { w, h, mode };
      if (host.headless || !host.gpuDevice) return;
      if (host.canvas.width !== w || host.canvas.height !== h) { host.canvas.width = w; host.canvas.height = h; }
      host.gpuContext = host.gpuContext || host.canvas.getContext('webgpu');
      host.gpuContext.configure({ device: host.gpuDevice, format: navigator.gpu.getPreferredCanvasFormat(), alphaMode: 'opaque' });
    },
    // The canvas texture is NOT taken here: the game frame can suspend its fiber between acquire and blit (join/park/
    // WebYield sleep back to the event loop), and the browser presents an acquired canvas texture at its next paint
    // whether or not anything was drawn, flashing black, after which the late blit hits an expired texture. So the
    // texture is fetched in surfaceBlit, in the same task that draws into it.
    surfaceAcquire() { host.surfaceTex = host.gpuContext ? true : null; },
    stats: { frames: 0, blits: 0, passes: 0, draws: 0, dropped: 0, regionClears: 0, bgHits: 0, bgMisses: 0, pipes: 0, pipeMs: 0, pipeMaxMs: 0 },
    // Ids for GPU objects (bind group cache keys, see passReady).
    oidMap: new WeakMap(), nextOid: 1,
    oid(o) { let i = host.oidMap.get(o); if (i === undefined) { i = host.nextOid++; host.oidMap.set(o, i); } return i; },
    bgCacheEpoch: 0, bgCacheSize: 0, BG_CACHE_MAX: 8192,
    frameTimes: [],
    rafCount: 0, // requestAnimationFrame ticks (started in attach); VSync in WebGpuSurface.present waits for it to change
    surfacePresent() {
      if (++host.stats.frames % 120 === 1) console.log('[gpu] stats', JSON.stringify(host.stats));
      // Frame-to-frame times for globalThis.mcwebFrameStats() (stutter measurements; tools/bench-fps.sh).
      const now = performance.now();
      if (host.lastPresent !== undefined) { host.frameTimes.push(now - host.lastPresent);
        // globalThis.mcwebLongFrames = ms: log every frame longer than that with its time (to line up with [pipe] lines etc.).
        if (globalThis.mcwebLongFrames && now - host.lastPresent > globalThis.mcwebLongFrames) console.log('[longframe] ' + (now - host.lastPresent).toFixed(0) + ' ms at ' + (now / 1000).toFixed(1) + ' s'); }
      host.lastPresent = now;
      // Nothing was blitted this frame: leave the last presented frame on screen; before the first blit, clear so the
      // canvas shows life.
      if (host.gpuContext && host.surfaceTex && !host.surfaceBlitted && host.stats.blits === 0) {
        const enc = host.gpuDevice.createCommandEncoder();
        enc.beginRenderPass({ colorAttachments: [{ view: host.gpuContext.getCurrentTexture().createView(), clearValue: { r: 0.1, g: 0.1, b: 0.15, a: 1 }, loadOp: 'clear', storeOp: 'store' }] }).end();
        host.gpuDevice.queue.submit([enc.finish()]);
      }
      host.surfaceTex = null;
      host.surfaceBlitted = false;
    },

    // GPU mirror of the backend's textures: handle -> GPUTexture. Java owns the bytes and calls texUpload when they change.
    textures: new Map(), nextTex: 1, surfaceBlitted: false, blitPipe: null, blitSampler: null,
    texCreate(fmt, w, h, layers, mips, label) {
      if (host.headless || !host.gpuDevice) return -1;
      const U = GPUTextureUsage;
      const t = host.gpuDevice.createTexture({ label: label || undefined, format: fmt, size: [w, h, layers], mipLevelCount: mips,
        usage: U.TEXTURE_BINDING | U.COPY_DST | U.COPY_SRC | U.RENDER_ATTACHMENT });
      const id = host.nextTex++;
      host.textures.set(id, t);
      return id;
    },
    texUpload(id, mip, w, h, layers, bytesPerRow, data) {
      const t = host.textures.get(id);
      if (!t) return;
      host.gpuDevice.queue.writeTexture({ texture: t, mipLevel: mip }, data, { bytesPerRow, rowsPerImage: h }, [w, h, layers]);
    },
    texDestroy(id) { const t = host.textures.get(id); if (t) { t.destroy(); host.textures.delete(id); } },
    surfaceBlit(id) {
      const t = host.textures.get(id);
      if (!t || !host.surfaceTex) return;
      const dev = host.gpuDevice;
      if (!host.blitPipe) {
        const fmt = navigator.gpu.getPreferredCanvasFormat();
        const mod = dev.createShaderModule({ code: `
          struct VOut { @builtin(position) pos: vec4f, @location(0) uv: vec2f };
          @vertex fn vs(@builtin(vertex_index) i: u32) -> VOut {
            var p = array(vec2f(-1, -1), vec2f(3, -1), vec2f(-1, 3));
            var o: VOut; o.pos = vec4f(p[i], 0, 1); o.uv = vec2f((p[i].x + 1) * 0.5, (p[i].y + 1) * 0.5); return o;
          }
          @group(0) @binding(0) var src: texture_2d<f32>;
          @group(0) @binding(1) var smp: sampler;
          @fragment fn fs(v: VOut) -> @location(0) vec4f { return vec4f(textureSample(src, smp, v.uv).rgb, 1.0); }` });
        host.blitPipe = dev.createRenderPipeline({ layout: 'auto', vertex: { module: mod, entryPoint: 'vs' },
          fragment: { module: mod, entryPoint: 'fs', targets: [{ format: fmt }] } });
        host.blitSampler = dev.createSampler({ magFilter: 'nearest', minFilter: 'nearest' });
      }
      const bg = dev.createBindGroup({ layout: host.blitPipe.getBindGroupLayout(0), entries: [
        { binding: 0, resource: t.createView({ dimension: '2d', baseArrayLayer: 0, arrayLayerCount: 1, baseMipLevel: 0, mipLevelCount: 1 }) },
        { binding: 1, resource: host.blitSampler }] });
      const enc = dev.createCommandEncoder();
      const pass = enc.beginRenderPass({ colorAttachments: [{ view: host.gpuContext.getCurrentTexture().createView(), loadOp: 'clear', storeOp: 'store',
        clearValue: { r: 0, g: 0, b: 0, a: 1 } }] });
      pass.setPipeline(host.blitPipe); pass.setBindGroup(0, bg); pass.draw(3); pass.end();
      dev.queue.submit([enc.finish()]);
      host.surfaceBlitted = true; host.stats.blits++;
    },

    // ---- buffers, samplers, pipelines and render passes (handle tables; Java owns the bytes) ----------------------------
    buffers: new Map(), nextBuf: 1, samplers: new Map(), pipes: new Map(), nextPipe: 1, texViews: new Map(), pass: null, warned: new Set(),
    warn(key, ...a) { if (!host.warned.has(key)) { host.warned.add(key); console.warn('[gpu]', key, ...a); } },
    bufCreate(size, label) {
      if (host.headless || !host.gpuDevice) return -1;
      const U = GPUBufferUsage;
      const b = host.gpuDevice.createBuffer({ label: label || undefined, size: Math.max(16, (size + 15) & ~15),
        usage: U.VERTEX | U.INDEX | U.UNIFORM | U.STORAGE | U.COPY_DST | U.COPY_SRC | U.INDIRECT });
      const id = host.nextBuf++;
      host.buffers.set(id, b);
      return id;
    },
    bufWrite(id, offset, data) {
      const b = host.buffers.get(id);
      if (b) host.gpuDevice.queue.writeBuffer(b, offset, data);
    },
    bufCopy(src, so, dst, d_o, n) {
      const s = host.buffers.get(src), d = host.buffers.get(dst);
      if (!s || !d) return;
      const enc = host.gpuDevice.createCommandEncoder();
      enc.copyBufferToBuffer(s, so, d, d_o, n);
      host.gpuDevice.queue.submit([enc.finish()]);
    },
    bufDestroy(id) { const b = host.buffers.get(id); if (b) { b.destroy(); host.buffers.delete(id); } },

    samplerGet(u, v, minF, magF, aniso, maxLod) {
      const key = [u, v, minF, magF, aniso, maxLod].join(',');
      let id = host.samplers.get(key);
      if (id === undefined) {
        const d = { addressModeU: u, addressModeV: v, minFilter: minF, magFilter: magF, mipmapFilter: minF };
        if (maxLod >= 0) d.lodMaxClamp = maxLod;
        if (aniso > 1 && minF === 'linear' && magF === 'linear') d.maxAnisotropy = Math.min(16, aniso);
        id = host.gpuDevice.createSampler(d);
        host.samplers.set(key, id);
      }
      return key;
    },

    nearestSampler() { return host._nearest || (host._nearest = host.gpuDevice.createSampler({ magFilter: 'nearest', minFilter: 'nearest', mipmapFilter: 'nearest' })); },

    texView(id, mip, n) {
      const key = id + ':' + mip + ':' + n;
      let v = host.texViews.get(key);
      if (!v) {
        const t = host.textures.get(id);
        v = t.createView({ dimension: '2d', baseArrayLayer: 0, arrayLayerCount: 1, baseMipLevel: mip, mipLevelCount: n });
        host.texViews.set(key, v);
      }
      return v;
    },
    texViewCube(id, mip, n) {
      const key = id + ':' + mip + ':' + n + ':cube';
      let v = host.texViews.get(key);
      if (!v) { v = host.textures.get(id).createView({ dimension: 'cube', baseArrayLayer: 0, arrayLayerCount: 6, baseMipLevel: mip, mipLevelCount: n }); host.texViews.set(key, v); }
      return v;
    },
    // Clear outside a render pass (color: [r,g,b,a]; depth: a number). w/h < 0 (or a rectangle covering the mip) clears the
    // whole mip with a load op; a smaller rectangle is drawn as a scissored quad, since load-op clears ignore the scissor.
    // The GUI item atlas clears one slot before drawing each item into it: a whole-mip clear there erased every other item.
    texClear(id, mip, r, g, b, a, isDepth, depth, x, y, w, h) {
      const t = host.textures.get(id);
      if (!t) return;
      const mw = Math.max(1, t.width >> mip), mh = Math.max(1, t.height >> mip);
      if (w !== undefined && w >= 0 && h >= 0) {
        const x0 = Math.max(0, x), y0 = Math.max(0, y), x1 = Math.min(mw, x + w), y1 = Math.min(mh, y + h);
        if (x1 <= x0 || y1 <= y0) return;
        if (x0 > 0 || y0 > 0 || x1 < mw || y1 < mh) { host.texClearRegion(t, mip, r, g, b, a, isDepth, depth, x0, y0, x1 - x0, y1 - y0); return; }
      }
      const view = t.createView({ dimension: '2d', baseArrayLayer: 0, arrayLayerCount: 1, baseMipLevel: mip, mipLevelCount: 1 });
      const enc = host.gpuDevice.createCommandEncoder();
      const desc = isDepth
        ? { colorAttachments: [], depthStencilAttachment: { view, depthClearValue: depth, depthLoadOp: 'clear', depthStoreOp: 'store' } }
        : { colorAttachments: [{ view, clearValue: { r, g, b, a }, loadOp: 'clear', storeOp: 'store' }] };
      if (isDepth && t.format.includes('stencil')) { desc.depthStencilAttachment.stencilLoadOp = 'load'; desc.depthStencilAttachment.stencilStoreOp = 'store'; }
      enc.beginRenderPass(desc).end();
      host.gpuDevice.queue.submit([enc.finish()]);
    },
    // A quad over the scissored rectangle: color pipelines write the uniform color, depth pipelines (no fragment stage) put
    // the clear depth in the vertex z with depthCompare 'always'. Pipelines are cached per format.
    texClearRegion(t, mip, r, g, b, a, isDepth, depth, x, y, w, h) {
      const dev = host.gpuDevice;
      if (!host.clearRegion) {
        const mod = dev.createShaderModule({ code: `
          struct U { color: vec4f, depth: f32 };
          @group(0) @binding(0) var<uniform> u: U;
          @vertex fn vs(@builtin(vertex_index) i: u32) -> @builtin(position) vec4f {
            var p = array(vec2f(-1, -1), vec2f(3, -1), vec2f(-1, 3));
            return vec4f(p[i], u.depth, 1);
          }
          @fragment fn fs() -> @location(0) vec4f { return u.color; }` });
        const bgl = dev.createBindGroupLayout({ entries: [{ binding: 0, visibility: GPUShaderStage.VERTEX | GPUShaderStage.FRAGMENT, buffer: { type: 'uniform' } }] });
        const ubo = dev.createBuffer({ size: 32, usage: GPUBufferUsage.UNIFORM | GPUBufferUsage.COPY_DST });
        host.clearRegion = { mod, bgl, ubo, layout: dev.createPipelineLayout({ bindGroupLayouts: [bgl] }), pipes: new Map(),
          bg: dev.createBindGroup({ layout: bgl, entries: [{ binding: 0, resource: { buffer: ubo } }] }) };
      }
      const cr = host.clearRegion, fmt = t.format;
      host.stats.regionClears++;
      if (!isDepth && /int$/.test(fmt)) { host.warn('region clear of integer format ' + fmt); return; }
      let pipe = cr.pipes.get(fmt);
      if (!pipe) {
        pipe = dev.createRenderPipeline({ layout: cr.layout, vertex: { module: cr.mod, entryPoint: 'vs' },
          fragment: isDepth ? undefined : { module: cr.mod, entryPoint: 'fs', targets: [{ format: fmt }] },
          depthStencil: isDepth ? { format: fmt, depthWriteEnabled: true, depthCompare: 'always' } : undefined });
        cr.pipes.set(fmt, pipe);
      }
      dev.queue.writeBuffer(cr.ubo, 0, new Float32Array([r, g, b, a, depth, 0, 0, 0]));
      const view = t.createView({ dimension: '2d', baseArrayLayer: 0, arrayLayerCount: 1, baseMipLevel: mip, mipLevelCount: 1 });
      const desc = isDepth
        ? { colorAttachments: [], depthStencilAttachment: { view, depthLoadOp: 'load', depthStoreOp: 'store' } }
        : { colorAttachments: [{ view, loadOp: 'load', storeOp: 'store' }] };
      if (isDepth && fmt.includes('stencil')) { desc.depthStencilAttachment.stencilLoadOp = 'load'; desc.depthStencilAttachment.stencilStoreOp = 'store'; }
      const enc = dev.createCommandEncoder({ label: 'region clear' });
      const pass = enc.beginRenderPass(desc);
      pass.setScissorRect(x, y, w, h);
      pass.setPipeline(pipe); pass.setBindGroup(0, cr.bg); pass.draw(3); pass.end();
      dev.queue.submit([enc.finish()]);
    },
    texCopy(src, dst, mip, sx, sy, dx, dy, w, h) {
      const s = host.textures.get(src), d = host.textures.get(dst);
      if (!s || !d) return;
      const enc = host.gpuDevice.createCommandEncoder();
      enc.copyTextureToTexture({ texture: s, mipLevel: mip, origin: [sx, sy, 0] }, { texture: d, mipLevel: mip, origin: [dx, dy, 0] }, [w, h, 1]);
      host.gpuDevice.queue.submit([enc.finish()]);
    },
    texUploadRegion(id, mip, layer, x, y, w, h, bytesPerRow, data) {
      const t = host.textures.get(id);
      if (!t) return;
      host.gpuDevice.queue.writeTexture({ texture: t, mipLevel: mip, origin: [x, y, layer] }, data, { bytesPerRow, rowsPerImage: h }, [w, h, 1]);
    },

    // desc: JSON from WebGpuRenderPipeline. The GPURenderPipeline itself is made lazily per (depth format, colour formats).
    pipeCreate(json) {
      const d = JSON.parse(json), dev = host.gpuDevice;
      if (host.headless || !dev) return -1;
      // Cube textures: naga emits texture_cube for samplerCube; the layout and the bound view must say so too.
      const cube = new Set();
      for (const code of [d.vs.code, d.fs.code]) for (const m of code.matchAll(/@binding\((\d+)\)\s+var\s+\w+\s*:\s*texture_cube/g)) cube.add(+m[1]);
      const cubeSet = cube;
      const layoutFor = (mask) => {
        const entries = [];
        for (const u of d.uniforms) {
          const V = GPUShaderStage.VERTEX | GPUShaderStage.FRAGMENT;
          if (u.kind === 'ubo') entries.push({ binding: 2 * u.b, visibility: V, buffer: { type: 'uniform' } });
          else if (u.kind === 'texel') entries.push({ binding: 2 * u.b, visibility: V, buffer: { type: 'read-only-storage' } });
          else { const dp = mask.includes(',' + u.b + ',');
                 entries.push({ binding: 2 * u.b, visibility: V, texture: { sampleType: dp ? 'unfilterable-float' : 'float', viewDimension: cubeSet.has(2 * u.b) ? 'cube' : '2d' } });
                 entries.push({ binding: 2 * u.b + 1, visibility: V, sampler: { type: dp ? 'non-filtering' : 'filtering' } }); }
        }
        const bgl = dev.createBindGroupLayout({ label: d.name, entries });
        return { bgl, layout: dev.createPipelineLayout({ label: d.name, bindGroupLayouts: [bgl] }) };
      };
      const entry = (code, stage) => { const m = new RegExp('@' + stage + '\\s+fn\\s+(\\w+)').exec(code); return m ? m[1] : 'main'; };
      const mk = (s, stage) => {
        const code = stage === 'vertex' ? flipVertexY(s.code, d.name) : s.code;
        const module = dev.createShaderModule({ label: d.name + ' ' + stage, code });
        module.getCompilationInfo().then(i => { for (const m of i.messages) if (m.type === 'error') console.error('[wgsl]', d.name, stage, m.lineNum + ':' + m.linePos, m.message); });
        return { module, entryPoint: entry(code, stage) };
      };
      const id = host.nextPipe++;
      host.pipes.set(id, { d, layoutFor, layouts: new Map(), vs: mk(d.vs, 'vertex'), fs: mk(d.fs, 'fragment'), inst: new Map(), cube });
      return id;
    },
    pipeInstance(p, depthFmt, colorFmts, mask) {
      mask = mask || ',';
      let L = p.layouts.get(mask);
      if (!L) { L = p.layoutFor(mask); p.layouts.set(mask, L); }
      const key = depthFmt + '|' + colorFmts.join(',') + '|' + mask;
      let inst = p.inst.get(key);
      if (inst !== undefined) return inst;
      const d = p.d;
      const desc = { label: d.name, layout: L.layout,
        vertex: { module: p.vs.module, entryPoint: p.vs.entryPoint, buffers: d.vbufs.map(vb => ({ arrayStride: vb.stride, stepMode: vb.step,
          attributes: vb.attrs.map(a => ({ shaderLocation: a.loc, offset: a.off, format: a.fmt })) })) },
        fragment: { module: p.fs.module, entryPoint: p.fs.entryPoint, targets: colorFmts.map((f, i) => {
          const t = d.targets[Math.min(i, d.targets.length - 1)] || {};
          const o = { format: f, writeMask: t.mask === undefined ? 15 : t.mask };
          if (t.blend) o.blend = t.blend;
          return o; }) },
        primitive: { topology: d.topo, cullMode: d.cull ? 'back' : 'none', frontFace: 'cw' } };
      if (d.topo === 'triangle-strip' || d.topo === 'line-strip') desc.primitive.stripIndexFormat = 'uint32';
      if (depthFmt !== 'none') {
        desc.depthStencil = { format: depthFmt, depthWriteEnabled: d.depth ? d.depth.write : false, depthCompare: d.depth ? d.depth.test : 'always' };
        if (d.depth) { desc.depthStencil.depthBias = d.depth.bias; desc.depthStencil.depthBiasSlopeScale = d.depth.slope; }
      }
      const t0 = performance.now();
      try { inst = host.gpuDevice.createRenderPipeline(desc); } catch (e) { console.error('[gpu] pipeline', d.name, e.message); inst = null; }
      const dt = performance.now() - t0; host.stats.pipes++; host.stats.pipeMs = Math.round(host.stats.pipeMs + dt); host.stats.pipeMaxMs = Math.max(host.stats.pipeMaxMs, Math.round(dt));
      if (globalThis.mcwebPipeLog) console.log('[pipe] sync ' + dt.toFixed(1) + ' ms ' + d.name + ' ' + key + ' at ' + (performance.now() / 1000).toFixed(1) + ' s');
      p.inst.set(key, inst);
      return inst;
    },

    // spec: {label, w, h, area:[x,y,w,h]|null, colors:[{tex,mip,clear:[r,g,b,a]|null}], depth:{tex,mip,clear:n|null}|null}
    passBegin(json) {
      const s = JSON.parse(json), dev = host.gpuDevice;
      const enc = dev.createCommandEncoder({ label: s.label });
      const colorAtt = [], colorFmts = [];
      for (const c of s.colors) {
        const t = host.textures.get(c.tex);
        colorFmts.push(t.format);
        colorAtt.push({ view: t.createView({ dimension: '2d', baseArrayLayer: 0, arrayLayerCount: 1, baseMipLevel: c.mip, mipLevelCount: 1 }),
          loadOp: c.clear ? 'clear' : 'load', storeOp: 'store', clearValue: c.clear ? { r: c.clear[0], g: c.clear[1], b: c.clear[2], a: c.clear[3] } : undefined });
      }
      const desc = { label: s.label, colorAttachments: colorAtt };
      let depthFmt = 'none';
      if (s.depth) {
        const t = host.textures.get(s.depth.tex);
        depthFmt = t.format;
        desc.depthStencilAttachment = { view: t.createView({ dimension: '2d', baseArrayLayer: 0, arrayLayerCount: 1, baseMipLevel: s.depth.mip, mipLevelCount: 1 }),
          depthLoadOp: s.depth.clear !== null ? 'clear' : 'load', depthStoreOp: 'store', depthClearValue: s.depth.clear !== null ? s.depth.clear : undefined };
        if (t.format.includes('stencil')) { desc.depthStencilAttachment.stencilLoadOp = 'load'; desc.depthStencilAttachment.stencilStoreOp = 'store'; }
      }
      const rp = enc.beginRenderPass(desc);
      const a = s.area || [0, 0, s.w, s.h];
      rp.setViewport(a[0], a[1], a[2], a[3], 0, 1);
      rp.setScissorRect(a[0], a[1], a[2], a[3]);
      host.pass = { enc, rp, w: s.w, h: s.h, area: a, colorFmts, depthFmt, pipe: null, inst: null, binds: [], bgDirty: true, bg: null,
        vbufs: [], ibuf: null, ifmt: null, bad: false };
    },
    passEnd() {
      const p = host.pass;
      if (!p) return;
      p.rp.end(); host.stats.passes++;
      host.gpuDevice.queue.submit([p.enc.finish()]);
      host.pass = null;
    },
    passSetPipeline(id) {
      const p = host.pass;
      p.pipe = host.pipes.get(id) || null;
      p.mask = ',';
      p.inst = p.pipe ? host.pipeInstance(p.pipe, p.depthFmt, p.colorFmts, p.mask) : null;
      p.bgDirty = true;
      if (p.inst) p.rp.setPipeline(p.inst);
    },
    passBindBuffer(b, id, offset, size) { const p = host.pass;  p.binds[b] = { buf: id, offset, size }; p.bgDirty = true; },
    passBindTexture(b, tex, mip, n, sampler) { const p = host.pass; p.binds[b] = { tex, mip, n, sampler }; p.bgDirty = true; },
    passSetVertex(slot, id, offset, size) { const p = host.pass;  const b = host.buffers.get(id); if (b) p.rp.setVertexBuffer(slot, b, offset, size); },
    passSetIndex(id, bytes) { const p = host.pass; p.ibuf = host.buffers.get(id) || null; p.ifmt = bytes === 2 ? 'uint16' : 'uint32'; },
    passScissor(x, y, w, h) { const p = host.pass; p.rp.setScissorRect(x, y, w, h); },
    passScissorOff() { const p = host.pass; const a = p.area; p.rp.setScissorRect(a[0], a[1], a[2], a[3]); },
    // Builds the bind group when anything changed; false if the draw cannot be issued.
    passReady() {
      const p = host.pass;
      host.stats.draws++;
      if (!p || !p.inst) { host.stats.dropped++; host.warn('draw without usable pipeline', p && p.pipe && p.pipe.d.name); return false; }
      if (p.bgDirty) {
        let mask = ',';
        for (const u of p.pipe.d.uniforms) {
          const bd = p.binds[u.b];
          if (u.kind === 'tex' && bd && bd.tex !== undefined && /depth|32float/.test(host.textures.get(bd.tex).format)) mask += u.b + ',';
        }
        if (mask !== p.mask) {
          p.mask = mask;
          p.inst = host.pipeInstance(p.pipe, p.depthFmt, p.colorFmts, mask);
          if (!p.inst) { host.stats.dropped++; return false; }
          p.rp.setPipeline(p.inst);
        }
        const entries = [], L = p.pipe.layouts.get(p.mask);
        let key = '';
        for (const u of p.pipe.d.uniforms) {
          const bd = p.binds[u.b];
          if (!bd) { host.warn('missing uniform ' + u.name + ' for ' + p.pipe.d.name); return false; }
          if (u.kind === 'tex') {
            if (bd.tex === undefined) { host.warn('uniform ' + u.name + ' is not a texture'); return false; }
            const view = p.pipe.cube.has(2 * u.b) ? host.texViewCube(bd.tex, bd.mip, bd.n) : host.texView(bd.tex, bd.mip, bd.n);
            const smp = p.mask.includes(',' + u.b + ',') ? host.nearestSampler() : host.samplers.get(bd.sampler);
            entries.push({ binding: 2 * u.b, resource: view }, { binding: 2 * u.b + 1, resource: smp });
            key += host.oid(view) + '/' + host.oid(smp) + ',';
          } else {
            const b = host.buffers.get(bd.buf);
            if (!b) { host.warn('uniform ' + u.name + ' has no buffer'); return false; }
            const size = Math.min(Math.max(16, (bd.size + 15) & ~15), b.size - bd.offset);
            entries.push({ binding: 2 * u.b, resource: { buffer: b, offset: bd.offset, size } });
            key += host.oid(b) + ':' + bd.offset + ':' + size + ',';
          }
        }
        // Bind groups are cached per layout by the identities of what they bind (GPU objects get ids on first use, so a
        // destroyed and recreated buffer or texture never matches an old entry). The cache is dropped whole when it grows
        // past BG_CACHE_MAX, which bounds the references it keeps to resources the game has since freed.
        let cache = L.bgCache;
        if (!cache || host.bgCacheEpoch !== L.bgEpoch) { cache = L.bgCache = new Map(); L.bgEpoch = host.bgCacheEpoch; }
        let bg = host.bgCacheOff ? undefined : cache.get(key); // mcwebHost.bgCacheOff = true: A/B without the cache
        if (bg) host.stats.bgHits++;
        else {
          bg = host.gpuDevice.createBindGroup({ layout: L.bgl, entries });
          cache.set(key, bg); host.stats.bgMisses++;
          if (++host.bgCacheSize > host.BG_CACHE_MAX) { host.bgCacheEpoch++; host.bgCacheSize = 0; }
        }
        p.bg = bg;
        p.bgDirty = false;
        p.rp.setBindGroup(0, p.bg);
      }
      return true;
    },
    passDrawIndexed(count, instances, first, baseVertex, firstInstance) {
      const p = host.pass;
      if (!host.passReady() || !p.ibuf) return;
      p.rp.setIndexBuffer(p.ibuf, p.ifmt);
      p.rp.drawIndexed(count, instances, first, baseVertex, firstInstance);
    },
    passDraw(count, instances, first, firstInstance) {
      if (!host.passReady()) return;
      const p = host.pass;
      if (p.pipe.d.fan) { // TRIANGLE_FAN (sky disc, sunrise): WebGPU has none, so draw it indexed as a triangle list
        if (count < 3) return;
        p.rp.setIndexBuffer(host.fanIndices(count), 'uint32');
        p.rp.drawIndexed(3 * (count - 2), instances, 0, first, firstInstance);
        return;
      }
      p.rp.draw(count, instances, first, firstInstance);
    },
    // Index buffer (0,1,2),(0,2,3),... for fans of up to n vertices; the pattern for n is a prefix of any longer one, so
    // one buffer serves every fan and only grows.
    fanIndices(n) {
      if (!host.fanBuf || host.fanBufN < n) {
        const cap = Math.max(64, 1 << Math.ceil(Math.log2(n))), idx = new Uint32Array(3 * (cap - 2));
        for (let i = 1; i < cap - 1; i++) { idx[3 * i - 3] = 0; idx[3 * i - 2] = i; idx[3 * i - 1] = i + 1; }
        if (host.fanBuf) host.fanBuf.destroy();
        host.fanBuf = host.gpuDevice.createBuffer({ label: 'fan indices', size: idx.byteLength, usage: GPUBufferUsage.INDEX | GPUBufferUsage.COPY_DST });
        host.gpuDevice.queue.writeBuffer(host.fanBuf, 0, idx);
        host.fanBufN = cap;
      }
      return host.fanBuf;
    },

    createWindow(w, h, title) {
      host.setTitle(title);
      if (host.headless) { host.width = w; host.height = h; }
    },
    setTitle(t) { host.title = t; if (!host.headless) document.title = t; },
    // In a page the canvas fills the viewport, so requested sizes are only honoured when headless.
    setSize(w, h) { if (host.headless) { host.width = w; host.height = h; } },
    setPosition(x, y) { if (host.headless) { host.x = x; host.y = y; } },
    // Entering fullscreen needs a user gesture. The game asks from its frame loop, after the key or click that caused it
    // (the click's activation usually still holds); F11 is also handled inside the key handler itself (see onKey).
    // Returns false when no request can be made (no activation): the game then takes its own failure path (Window.setMode logs
    // "Couldn't enter fullscreen" and resets the request), so it neither believes it is fullscreen nor retries every frame.
    // A request the browser refuses later is reported as a leave-fullscreen event: the game re-reads the windowed state
    // (Window.updateFullscreenState) and resets its option.
    fsPending: false, fsWarned: false,
    setFullscreen(on) {
      if (host.headless) { host.fullscreen = on; return true; }
      if (!on) { if (document.fullscreenElement) document.exitFullscreen().catch(() => {}); return true; }
      if (document.fullscreenElement || host.fsPending) return true;
      if (navigator.userActivation && !navigator.userActivation.isActive) {
        if (!host.fsWarned) { host.fsWarned = true; console.warn('[host] fullscreen needs a click or key press first (browser rule)'); }
        return false;
      }
      host.fsPending = true;
      host.canvas.requestFullscreen().catch(e => {
        console.warn('[host] fullscreen refused:', e && e.message);
        if (!document.fullscreenElement) { host.fullscreen = false; host.push({ t: 536 }); }
      }).finally(() => { host.fsPending = false; });
      return true;
    },
    setMouseGrab() {},
    setRelativeMouse(on) {
      host.wantRelative = on;
      if (host.headless) return;
      // The game released the mouse (pause screen opened after a lost pointer lock): it is safe to report focus again.
      if (!on && host.ensureFocus) host.ensureFocus();
      if (on) { const p = host.canvas.requestPointerLock(); if (p && p.catch) p.catch(() => {}); }
      else if (document.pointerLockElement === host.canvas) document.exitPointerLock();
    },
    warpMouse(x, y) { host.mouseX = x; host.mouseY = y; },
    setTextInput(on) { host.textInput = on; },
    setCursor(id) {
      if (!host.headless) host.canvas.style.cursor = CURSORS[id] || 'default';
    },
    setClipboard(s) {
      host.clipboard = s;
      if (!host.headless && navigator.clipboard) navigator.clipboard.writeText(s).catch(() => {});
    },
    openUrl(u) {
      // "Open Pack Folder" / clicking a screenshot's chat link open file: URLs into the game's file system: hand those to the page.
      if (u.startsWith('file:')) { const p = decodeURIComponent(new URL(u).pathname); console.log('[host] open ' + p); if (host.onOpenPath) host.onOpenPath(p); return; }
      if (!host.headless) window.open(u, '_blank', 'noopener');
    },

    // Dropped / imported files: bytes wait here under an id until the game takes them (WebHost.takeFile).
    files: new Map(), nextFile: 1,
    stashFile(bytes) { const id = host.nextFile++; host.files.set(id, bytes); return id; },
    takeFile(id) { const b = host.files.get(id); host.files.delete(id); return b || new Int8Array(0); },
    /** Delivers files to the current screen like an OS drop (SDL DROP_FILE x n, DROP_COMPLETE). */
    async dropFiles(files) {
      const read = await Promise.all(files.map(async f => ({ name: f.name, bytes: new Int8Array(await f.arrayBuffer()) })));
      for (const f of read) host.push({ t: 4096, i1: host.stashFile(f.bytes), s: f.name });
      host.push({ t: 4099 });
    },
    /** Writes a pack straight into the resource pack folder (harness button); the game lists it next time its screen opens. */
    async importPack(file) {
      host.push({ t: 0x7001, i1: host.stashFile(new Int8Array(await file.arrayBuffer())), s: file.name });
    },

    /** Custom skin (harness button): bytes are 64x64 RGBA already normalised by the page; slim 0 wide / 1 slim / 2 remove. */
    importSkin(bytes, slim) {
      host.push({ t: 0x7002, i1: bytes ? host.stashFile(new Int8Array(bytes)) : 0, i2: slim });
    },

    // GPU -> CPU texture readback (screenshots): ticket -> {state 0 pending / 1 ready / -1 failed, data}.
    readbacks: new Map(), nextReadback: 1,
    texReadback(id, mip, x, y, w, h, bpp) {
      const t = host.textures.get(id);
      if (!t || !host.gpuDevice) return -1;
      const dev = host.gpuDevice, ticket = host.nextReadback++, bpr = (w * bpp + 255) & ~255;
      const entry = { state: 0, data: null };
      host.readbacks.set(ticket, entry);
      const buf = dev.createBuffer({ size: bpr * h, usage: GPUBufferUsage.COPY_DST | GPUBufferUsage.MAP_READ });
      const enc = dev.createCommandEncoder();
      enc.copyTextureToBuffer({ texture: t, mipLevel: mip, origin: [x, y, 0] }, { buffer: buf, bytesPerRow: bpr }, [w, h, 1]);
      dev.queue.submit([enc.finish()]);
      buf.mapAsync(GPUMapMode.READ).then(() => {
        const src = new Uint8Array(buf.getMappedRange()), out = new Int8Array(w * h * bpp);
        for (let r = 0; r < h; r++) out.set(new Int8Array(src.buffer, src.byteOffset + r * bpr, w * bpp), r * w * bpp);
        buf.unmap(); buf.destroy();
        entry.data = out; entry.state = 1;
      }, (e) => { console.warn('[gpu] readback failed:', e && e.message); buf.destroy(); entry.state = -1; });
      return ticket;
    },
    readbackState(t) { const e = host.readbacks.get(t); return e ? e.state : -1; },
    readbackTake(t) { const e = host.readbacks.get(t); host.readbacks.delete(t); return e && e.data ? e.data : new Int8Array(0); },

    computeMods(ev) {
      let m = 0;
      for (const c of host.heldCodes) m |= MOD[c] || 0;
      // The game believes it runs on Linux (java_lang_System), so its text shortcuts want Ctrl. On a Mac people press Cmd:
      // report Cmd as Ctrl too, so Cmd+C/V/X/A/Z work in text fields.
      if (IS_MAC && (m & 0xC00)) m |= 0x40;
      if (ev && ev.getModifierState) {
        if (ev.getModifierState('CapsLock')) m |= MOD_CAPS;
        if (ev.getModifierState('NumLock')) m |= MOD_NUM;
      }
      host.mods = m;
    },

    attach(canvas) {
      const raf = () => { host.rafCount++; requestAnimationFrame(raf); };
      requestAnimationFrame(raf);
      host.headless = false;
      host.canvas = canvas;
      canvas.tabIndex = 0;
      const measure = () => {
        host.dpr = window.devicePixelRatio || 1;
        const w = Math.max(1, Math.round(canvas.clientWidth)), h = Math.max(1, Math.round(canvas.clientHeight));
        const fw = Math.round(w * host.dpr), fh = Math.round(h * host.dpr);
        const sizeChanged = w !== host.width || h !== host.height;
        host.width = w; host.height = h;
        if (canvas.width !== fw || canvas.height !== fh) { canvas.width = fw; canvas.height = fh; }
        host.x = window.screenX; host.y = window.screenY;
        host.screenW = Math.round(screen.width); host.screenH = Math.round(screen.height);
        return sizeChanged;
      };
      measure();
      let firstResize = true; // the game window starts at its default 854x480 until it sees a size event, which skews mouse scaling
      new ResizeObserver(() => {
        if (measure() || firstResize) {
          firstResize = false;
          host.push({ t: 518, i1: host.width, i2: host.height });
          host.push({ t: 519, i1: Math.round(host.width * host.dpr), i2: Math.round(host.height * host.dpr) });
        }
      }).observe(canvas);
      // The game's idea of window focus. While it thinks the window is inactive it drops clicks and refuses to grab the
      // mouse, so every unfocus we report must be followed by a focus once the user interacts again.
      let gameFocused = false;
      const focusGame = () => { if (!gameFocused) { gameFocused = true; host.push({ t: 526 }); } };
      const unfocusGame = () => { if (gameFocused) { gameFocused = false; host.push({ t: 527 }); } };
      host.ensureFocus = () => { if (document.hasFocus()) focusGame(); };
      window.addEventListener('focus', focusGame);
      // The page can already be focused before this listener exists (headless Chrome), and the game starts with the
      // window inactive until it sees a focus event, which drops every click.
      if (document.hasFocus()) focusGame();
      window.addEventListener('blur', () => {
        host.held.clear(); host.heldCodes.clear(); host.mods = 0;
        unfocusGame();
      });
      // The game asks SDL_GetWindowFlags for the real state when it sees these events: keep host.fullscreen in step.
      document.addEventListener('fullscreenchange', () => {
        host.fullscreen = !!document.fullscreenElement;
        host.push({ t: host.fullscreen ? 535 : 536 });
        canvas.focus();
      });
      // Files dropped on the canvas reach the current screen (resource / data pack screens copy them in), as on desktop.
      canvas.addEventListener('dragover', (ev) => { if (ev.dataTransfer && [...ev.dataTransfer.types].includes('Files')) ev.preventDefault(); });
      canvas.addEventListener('drop', (ev) => {
        const files = ev.dataTransfer ? [...ev.dataTransfer.files] : [];
        if (!files.length) return;
        ev.preventDefault();
        host.ensureFocus();
        host.dropFiles(files);
      });
      document.addEventListener('pointerlockchange', () => {
        // Losing the lock behind the game's back (Esc in the browser) must look like an unfocus so it opens the pause menu.
        // The browser window keeps its focus, so no 'focus' event follows. The game pauses only after 500 ms unfocused,
        // so focus is reported again when it releases the mouse (setRelativeMouse(false)) or on the next click/key.
        if (host.wantRelative && document.pointerLockElement !== canvas) {
          host.held.clear(); host.heldCodes.clear(); host.mods = 0;
          unfocusGame();
        }
      });
      canvas.addEventListener('mouseenter', () => host.push({ t: 524 }));
      canvas.addEventListener('mouseleave', () => host.push({ t: 525 }));
      // Ctrl+W / Ctrl+Shift+W / Ctrl+F4 / Alt+F4 are reserved by the browser: the page never sees them and cannot cancel
      // them, and Ctrl is the default sprint key, so Ctrl+W (sprint forward) would close the tab mid-game. Two defences:
      // - Keyboard Lock (Chromium): while the canvas is fullscreen, every key goes to the page instead (onKey cancels them).
      //   Esc is then delivered to the game too; holding Esc leaves fullscreen.
      // - Otherwise, a page close while Ctrl or Alt is held asks "Leave site?" first. A plain reload or close is not
      //   interrupted, so dev reloads and headless runs are unaffected.
      const lockKeys = () => { if (navigator.keyboard && navigator.keyboard.lock) navigator.keyboard.lock().catch(() => {}); };
      lockKeys();
      document.addEventListener('fullscreenchange', () => { if (document.fullscreenElement) lockKeys(); });
      const GUARD = ['ControlLeft', 'ControlRight', 'AltLeft', 'AltRight'];
      window.addEventListener('beforeunload', (ev) => {
        if (GUARD.some(c => host.heldCodes.has(c))) {
          ev.preventDefault(); ev.returnValue = '';
          // The key-ups are swallowed by the dialog: forget the modifiers so sprint doesn't stick if the user stays.
          host.held.clear(); host.heldCodes.clear(); host.mods = 0;
          return;
        }
        host.push({ t: 256 });
      });

      // Paste: the game reads the clipboard synchronously when it sees Ctrl/Cmd+V, but browsers only hand out clipboard text
      // in a 'paste' event (or an async, permission-gated read). So the shortcut is not cancelled, its key events are held
      // back until the browser's paste event has updated host.clipboard (or 150 ms passed: nothing to paste), then released.
      let held = null;
      const release = () => { if (!held) return; const evs = held.evs; clearTimeout(held.timer); held = null; for (const e of evs) host.push(e); };
      const send = (e) => { if (held) held.evs.push(e); else host.push(e); };
      window.addEventListener('paste', (ev) => {
        const t = ev.clipboardData && ev.clipboardData.getData('text/plain');
        if (t != null) host.clipboard = t;
        if (held) { ev.preventDefault(); release(); }
      });
      // Copy/cut from the browser's menu while the game has focus: nothing to do (the game writes on its own shortcut).
      const onKey = (down) => (ev) => {
        const k = KEYS[ev.code];
        if (!k) return;
        host.ensureFocus();
        if (down) { host.held.add(k[0]); host.heldCodes.add(ev.code); } else { host.held.delete(k[0]); host.heldCodes.delete(ev.code); }
        host.computeMods(ev);
        const pasting = down && ev.code === 'KeyV' && (ev.ctrlKey || ev.metaKey) && !ev.altKey;
        if (pasting && !held) held = { evs: [], timer: setTimeout(release, 150) };
        send({ t: down ? 768 : 769, i1: k[0], i2: k[1], i3: ev.repeat ? 1 : 0, f1: host.mods });
        // Text arrives as its own event type, only while the game has asked for text input.
        if (down && host.textInput && ev.key.length === 1 && !ev.ctrlKey && !ev.metaKey) {
          send({ t: 771, s: ev.key });
        }
        // F11 (the game's default fullscreen key): act inside the trusted event, where the browser allows it.
        if (down && ev.code === 'F11' && !ev.repeat) host.setFullscreen(!document.fullscreenElement);
        if (pasting) return; // let the browser fire 'paste'
        // Keep browser shortcuts (F5, Ctrl+R...) except when the game is plainly in control of the page. In fullscreen the
        // keyboard is locked (see beforeunload above), so Ctrl+W etc. arrive here and are cancelled.
        if (document.pointerLockElement === canvas || document.fullscreenElement || host.textInput || !ev.ctrlKey && !ev.metaKey) ev.preventDefault();
      };
      canvas.addEventListener('keydown', onKey(true));
      canvas.addEventListener('keyup', onKey(false));

      canvas.addEventListener('mousemove', (ev) => {
        const r = canvas.getBoundingClientRect();
        if (document.pointerLockElement === canvas) {
          host.mouseX += ev.movementX; host.mouseY += ev.movementY;
        } else { host.mouseX = ev.clientX - r.left; host.mouseY = ev.clientY - r.top; }
        host.push({ t: 1024, f1: host.mouseX, f2: host.mouseY, f3: ev.movementX, f4: ev.movementY });
      });
      const onButton = (down) => (ev) => {
        canvas.focus();
        if (down) host.ensureFocus();
        if (down && host.wantRelative && document.pointerLockElement !== canvas) canvas.requestPointerLock();
        host.computeMods(ev);
        host.push({ t: down ? 1025 : 1026, i1: ev.button + 1, f1: host.mouseX, f2: host.mouseY });
        ev.preventDefault();
      };
      canvas.addEventListener('mousedown', onButton(true));
      window.addEventListener('mouseup', onButton(false));
      canvas.addEventListener('contextmenu', (ev) => ev.preventDefault());
      canvas.addEventListener('wheel', (ev) => {
        const unit = ev.deltaMode === 1 ? 1 : ev.deltaMode === 2 ? 10 : 1 / 100;   // lines | pages | pixels -> notches
        host.push({ t: 1027, f1: -ev.deltaX * unit, f2: -ev.deltaY * unit });
        ev.preventDefault();
      }, { passive: false });
      canvas.focus();
      return host;
    },
  };

  g.mcwebHost = host;

  // Debug: read back rgba8unorm textures whose label matches `re`; returns [{id,label,w,h,mip,png(dataURL)}].
  g.mcwebDumpTex = async (re, mip = 0) => {
    const dev = host.gpuDevice, out = [], rx = new RegExp(re);
    for (const [id, t] of host.textures) {
      if (!rx.test(t.label || '') || t.format !== 'rgba8unorm' || mip >= t.mipLevelCount) continue;
      const w = Math.max(1, t.width >> mip), h = Math.max(1, t.height >> mip), bpr = (w * 4 + 255) & ~255;
      const buf = dev.createBuffer({ size: bpr * h, usage: GPUBufferUsage.COPY_DST | GPUBufferUsage.MAP_READ });
      const enc = dev.createCommandEncoder();
      enc.copyTextureToBuffer({ texture: t, mipLevel: mip }, { buffer: buf, bytesPerRow: bpr }, [w, h, 1]);
      dev.queue.submit([enc.finish()]);
      await buf.mapAsync(GPUMapMode.READ);
      const src = new Uint8Array(buf.getMappedRange()), px = new Uint8ClampedArray(w * h * 4);
      for (let y = 0; y < h; y++) px.set(src.subarray(y * bpr, y * bpr + w * 4), y * w * 4);
      buf.unmap();
      const c = new OffscreenCanvas(w, h); c.getContext('2d').putImageData(new ImageData(px, w, h), 0, 0);
      const blob = await c.convertToBlob({ type: 'image/png' });
      const url = await new Promise(r => { const f = new FileReader(); f.onload = () => r(f.result); f.readAsDataURL(blob); });
      out.push({ id, label: t.label, w, h, mip, png: url });
    }
    return out;
  };
})(globalThis);
