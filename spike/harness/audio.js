// OpenAL 1.1 subset on WebAudio, for the AL10 calls com.mojang.blaze3d.audio makes (see web.shim.org_lwjgl_openal_AL10).
// Buffers become AudioBuffers; a source is a chain of AudioBufferSourceNodes (one per queued buffer, scheduled back to back)
// -> GainNode -> PannerNode (mono, positional) -> master gain. Source state, BUFFERS_PROCESSED and looping are derived from
// the AudioContext clock, so the game's own streaming code (Channel.pumpBuffers / removeProcessedBuffers) runs unchanged.
(function () {
  'use strict';
  const AC = globalThis.AudioContext || globalThis.webkitAudioContext;
  if (!AC) return;

  const AL_INITIAL = 0x1011, AL_PLAYING = 0x1012, AL_PAUSED = 0x1013, AL_STOPPED = 0x1014;
  const AL_SOURCE_RELATIVE = 0x202, AL_PITCH = 0x1003, AL_POSITION = 0x1004, AL_LOOPING = 0x1007, AL_BUFFER = 0x1009,
    AL_GAIN = 0x100A, AL_ORIENTATION = 0x100F, AL_SOURCE_STATE = 0x1010, AL_BUFFERS_QUEUED = 0x1015,
    AL_BUFFERS_PROCESSED = 0x1016, AL_REFERENCE_DISTANCE = 0x1020, AL_ROLLOFF_FACTOR = 0x1021, AL_MAX_DISTANCE = 0x1023,
    AL_DISTANCE_MODEL = 0xD000, AL_LINEAR_DISTANCE = 0xD003, AL_LINEAR_DISTANCE_CLAMPED = 0xD004;
  const AL_FORMAT_MONO8 = 0x1100, AL_FORMAT_MONO16 = 0x1101, AL_FORMAT_STEREO8 = 0x1102, AL_FORMAT_STEREO16 = 0x1103;

  let ctx = null, master = null;
  const buffers = new Map();   // id -> AudioBuffer
  const sources = new Map();   // id -> Source
  let nextBuffer = 1, nextSource = 1;
  const listener = { pos: [0, 0, 0], fwd: [0, 0, -1], up: [0, 1, 0] };
  const stats = { buffers: 0, bytes: 0, plays: 0, dropped: 0, streamDrains: 0, peak: 0, audibleMs: 0,
    decoded: 0, decodeFailed: 0, decodeMs: 0, decodeMaxMs: 0 };
  // Native decodes finished since the last takeDecoded(): flat [id, channels, rate, frames (-1 = failed), ms] records.
  const decoded = [];

  function ensure() {
    if (ctx) return ctx;
    ctx = new AC({ latencyHint: 'interactive' });
    master = ctx.createGain();
    master.connect(ctx.destination);
    // Level meter (tests: headless Chrome has no speakers): peak of the mixed output since the last stats() call.
    const an = ctx.createAnalyser();
    an.fftSize = 2048;
    master.connect(an);
    const tmp = new Float32Array(an.fftSize);
    setInterval(() => {
      if (ctx.state !== 'running') return;
      an.getFloatTimeDomainData(tmp);
      let p = 0;
      for (let i = 0; i < tmp.length; i++) { const a = Math.abs(tmp[i]); if (a > p) p = a; }
      if (p > stats.peak) stats.peak = p;
      if (p > 1e-4) stats.audibleMs += 100;
    }, 100);
    // Autoplay policy: the context starts suspended until a user gesture.
    const resume = () => { if (ctx.state !== 'running') ctx.resume().catch(() => {}); };
    for (const ev of ['pointerdown', 'keydown', 'touchstart']) addEventListener(ev, resume, { capture: true });
    resume();
    applyListener();
    return ctx;
  }

  function running() { return ctx && ctx.state === 'running'; }

  function applyListener() {
    if (!ctx) return;
    const l = ctx.listener, [px, py, pz] = listener.pos, [fx, fy, fz] = listener.fwd, [ux, uy, uz] = listener.up;
    if (l.positionX) {
      l.positionX.value = px; l.positionY.value = py; l.positionZ.value = pz;
      l.forwardX.value = fx; l.forwardY.value = fy; l.forwardZ.value = fz;
      l.upX.value = ux; l.upY.value = uy; l.upZ.value = uz;
    } else {
      l.setPosition(px, py, pz); l.setOrientation(fx, fy, fz, ux, uy, uz);
    }
    for (const s of sources.values()) if (s.relative) s.applyPosition();
  }

  class Source {
    constructor() {
      this.gain = 1; this.pitch = 1; this.looping = false; this.relative = false;
      this.pos = [0, 0, 0]; this.model = AL_LINEAR_DISTANCE_CLAMPED; this.ref = 1; this.max = 3.4e38; this.rolloff = 1;
      this.queue = [];       // buffer ids, oldest first
      this.processed = 0;    // leading queue entries already played (counted from the clock)
      this.state = AL_INITIAL;
      this.nodes = [];       // {node, index, end} for scheduled buffers
      this.offset = 0;       // seconds into queue[processed] when paused
      this.out = null; this.panner = null; this.pannerUsed = false;
    }
    graph() {
      if (this.out) return;
      ensure();
      this.out = ctx.createGain();
      this.panner = ctx.createPanner();
      this.panner.panningModel = 'equalpower';
      this.panner.connect(master);
      this.applyParams();
    }
    route() {
      // Stereo buffers and relative sources at the listener are not spatialised (as in OpenAL Soft).
      const first = buffers.get(this.queue[0]);
      const spatial = first && first.numberOfChannels === 1 && !(this.relative && !this.pos[0] && !this.pos[1] && !this.pos[2]);
      if (spatial === this.pannerUsed && this.routed) return;
      this.out.disconnect();
      this.out.connect(spatial ? this.panner : master);
      this.pannerUsed = spatial; this.routed = true;
    }
    applyParams() {
      if (!this.out) return;
      this.out.gain.value = Math.max(0, Math.min(1, this.gain));
      const p = this.panner;
      if (this.model === 0) { p.distanceModel = 'inverse'; p.refDistance = 1; p.rolloffFactor = 0; }
      else {
        p.distanceModel = (this.model === AL_LINEAR_DISTANCE || this.model === AL_LINEAR_DISTANCE_CLAMPED) ? 'linear' : 'inverse';
        p.refDistance = Math.max(0, this.ref);
        p.maxDistance = Math.max(p.refDistance + 1e-3, Math.min(this.max, 1e30));
        p.rolloffFactor = Math.max(0, p.distanceModel === 'linear' ? Math.min(1, this.rolloff) : this.rolloff);
      }
      for (const n of this.nodes) n.node.playbackRate.value = this.pitch;
      this.applyPosition();
    }
    applyPosition() {
      if (!this.panner) return;
      let [x, y, z] = this.pos;
      if (this.relative) {
        // listener space (x right, y up, -z forward) -> world
        const f = listener.fwd, u = listener.up, r = [f[1] * u[2] - f[2] * u[1], f[2] * u[0] - f[0] * u[2], f[0] * u[1] - f[1] * u[0]];
        const lx = x, ly = y, lz = z;
        x = listener.pos[0] + lx * r[0] + ly * u[0] - lz * f[0];
        y = listener.pos[1] + lx * r[1] + ly * u[1] - lz * f[1];
        z = listener.pos[2] + lx * r[2] + ly * u[2] - lz * f[2];
      }
      const p = this.panner;
      if (p.positionX) { p.positionX.value = x; p.positionY.value = y; p.positionZ.value = z; }
      else p.setPosition(x, y, z);
    }
    stopNodes() {
      for (const n of this.nodes) { n.node.onended = null; try { n.node.stop(); } catch (e) {} n.node.disconnect(); }
      this.nodes = [];
    }
    /** Schedules every queued buffer from index `from`, the first one starting `offset` seconds in. */
    schedule(from, offset) {
      this.graph();
      this.route();
      let t = ctx.currentTime;
      if (this.nodes.length) t = Math.max(t, this.nodes[this.nodes.length - 1].end);
      for (let i = from; i < this.queue.length; i++) {
        const buf = buffers.get(this.queue[i]);
        if (!buf) continue;
        const node = ctx.createBufferSource();
        node.buffer = buf;
        node.playbackRate.value = this.pitch;
        const single = this.queue.length === 1;
        node.loop = this.looping && single;
        node.connect(this.out);
        const off = i === from ? Math.min(offset, buf.duration) : 0;
        node.start(t, off);
        const end = node.loop ? Infinity : t + (buf.duration - off) / this.pitch;
        const entry = { node, index: i, end };
        node.onended = () => this.onEnded(entry);
        this.nodes.push(entry);
        t = end;
      }
    }
    onEnded(entry) {
      const k = this.nodes.indexOf(entry);
      if (k < 0) return; // stopped or rescheduled
      this.nodes.splice(k, 1);
      if (this.state === AL_PLAYING) this.processed = Math.max(this.processed, Math.min(entry.index + 1, this.queue.length));
      if (this.state === AL_PLAYING && this.nodes.length === 0) this.sync();
    }
    /** Brings `processed` and `state` up to date with the clock. */
    sync() {
      if (this.state !== AL_PLAYING) return;
      if (!running()) return;
      const now = ctx.currentTime;
      let done = this.processed;
      for (const n of this.nodes) if (n.end <= now && n.index + 1 > done) done = n.index + 1;
      if (!this.nodes.some(n => n.end > now)) done = this.queue.length;
      this.processed = Math.max(this.processed, Math.min(done, this.queue.length));
      if (this.processed >= this.queue.length) {
        this.state = AL_STOPPED;
        if (this.queue.length > 1) stats.streamDrains++; // end of track, or the client stopped refilling (starved)
        this.stopNodes();
      }
    }
    play() {
      ensure();
      this.stopNodes();
      if (!running() && !this.looping && this.queue.length <= 1) {
        // Suspended context (no user gesture yet): a one-shot is dropped so the channel is released (they would all play at
        // once on resume). Streams (music) and loops are scheduled: the context clock is frozen, so they start on resume.
        stats.dropped++;
        this.state = AL_STOPPED; this.processed = this.queue.length; this.offset = 0;
        return;
      }
      const resume = this.state === AL_PAUSED;
      if (!resume) { this.processed = 0; this.offset = 0; }
      this.state = AL_PLAYING;
      stats.plays++;
      if (this.queue.length === 0) { this.state = AL_STOPPED; return; }
      this.schedule(this.processed, resume ? this.offset : 0);
      this.startedAt = ctx.currentTime - (resume ? this.offset / this.pitch : 0);
    }
    pause() {
      if (this.state !== AL_PLAYING) return;
      this.sync();
      if (this.state !== AL_PLAYING) return;
      const cur = this.nodes.find(n => n.index === this.processed);
      if (cur && cur.node.buffer) {
        const remaining = cur.end === Infinity ? null : cur.end - ctx.currentTime;
        const d = cur.node.buffer.duration;
        if (remaining == null) this.offset = ((ctx.currentTime - this.startedAt) * this.pitch) % d;
        else this.offset = Math.max(0, d - remaining * this.pitch);
      } else this.offset = 0;
      this.stopNodes();
      this.state = AL_PAUSED;
    }
    stop() {
      this.stopNodes();
      if (this.state !== AL_INITIAL) { this.state = AL_STOPPED; this.processed = this.queue.length; }
      this.offset = 0;
    }
    destroy() {
      this.stopNodes();
      if (this.out) { this.out.disconnect(); this.panner.disconnect(); }
    }
  }

  function toAudioBuffer(format, data, rate) {
    const stereo = format === AL_FORMAT_STEREO8 || format === AL_FORMAT_STEREO16;
    const bits16 = format === AL_FORMAT_MONO16 || format === AL_FORMAT_STEREO16;
    const ch = stereo ? 2 : 1;
    const frames = Math.floor(data.length / (ch * (bits16 ? 2 : 1)));
    if (frames <= 0) return null;
    const buf = ensure().createBuffer(ch, frames, rate);
    const L = buf.getChannelData(0), R = stereo ? buf.getChannelData(1) : null;
    if (bits16) {
      const s = new Int16Array(data.buffer, data.byteOffset, frames * ch);
      if (stereo) for (let i = 0, j = 0; i < frames; i++, j += 2) { L[i] = s[j] / 32768; R[i] = s[j + 1] / 32768; }
      else for (let i = 0; i < frames; i++) L[i] = s[i] / 32768;
    } else {
      const u = new Uint8Array(data.buffer, data.byteOffset, frames * ch);
      if (stereo) for (let i = 0, j = 0; i < frames; i++, j += 2) { L[i] = (u[j] - 128) / 128; R[i] = (u[j + 1] - 128) / 128; }
      else for (let i = 0; i < frames; i++) L[i] = (u[i] - 128) / 128;
    }
    return buf;
  }

  function src(id) { return sources.get(id); }

  globalThis.mcwebAudio = {
    available() { return true; },
    _debug(id) { const s = src(id); return s && { state: s.state, processed: s.processed, queue: s.queue.slice(), now: ctx.currentTime, nodes: s.nodes.map(n => ({ i: n.index, end: n.end })) }; },
    init() { ensure(); return ctx.sampleRate; },
    state() { return ctx ? ctx.state : 'none'; },
    stats() {
      let playing = 0, streaming = 0;
      for (const s of sources.values()) if (s.state === AL_PLAYING) { playing++; if (s.queue.length > 1) streaming++; }
      const r = Object.assign({ sources: sources.size, playing, streaming, liveBuffers: buffers.size, ctx: ctx ? ctx.state : 'none' }, stats);
      r.peak = +stats.peak.toFixed(4); stats.peak = 0;
      return r;
    },
    setMasterGain(g) { ensure(); master.gain.value = g; },

    genBuffer() { const id = nextBuffer++; buffers.set(id, null); return id; },
    deleteBuffer(id) { buffers.delete(id); },
    /**
     * Decodes a whole compressed file (Ogg Vorbis) into buffer `id` with the browser's decoder, off the page's thread, instead of
     * JOrbis on the client thread (see web.shim.WebSoundDecoder). `data`: Int8Array of the file. The result is collected by
     * takeDecoded(). The AudioBuffer is at the context's sample rate.
     */
    decode(id, data) {
      const c = ensure(), t0 = performance.now();
      const bytes = new Uint8Array(data.buffer, data.byteOffset, data.length).slice().buffer;
      c.decodeAudioData(bytes).then(b => {
        const ms = Math.round(performance.now() - t0);
        if (buffers.has(id)) buffers.set(id, b); // else deleted while decoding
        stats.decoded++; stats.decodeMs += ms; if (ms > stats.decodeMaxMs) stats.decodeMaxMs = ms;
        decoded.push(id, b.numberOfChannels, b.sampleRate, b.length, ms);
      }, e => {
        stats.decodeFailed++;
        console.warn('[audio] native decode failed for buffer ' + id + ': ' + (e && e.message || e));
        decoded.push(id, 0, 0, -1, 0);
      });
    },
    /** Int32Array of the records decode() finished since the last call, or null. */
    takeDecoded() {
      if (!decoded.length) return null;
      const r = Int32Array.from(decoded); decoded.length = 0; return r;
    },
    bufferData(id, format, data, rate) {
      // data: Int8Array copy of the PCM bytes (little endian)
      const b = toAudioBuffer(format, data, rate);
      buffers.set(id, b);
      stats.buffers++; stats.bytes += data.length;
    },

    genSource() { const id = nextSource++; sources.set(id, new Source()); return id; },
    deleteSource(id) { const s = src(id); if (s) { s.destroy(); sources.delete(id); } },
    sourcePlay(id) { const s = src(id); if (s) s.play(); },
    sourcePause(id) { const s = src(id); if (s) s.pause(); },
    sourceStop(id) { const s = src(id); if (s) s.stop(); },
    sourcei(id, param, v) {
      const s = src(id); if (!s) return;
      switch (param) {
        case AL_BUFFER:
          s.stopNodes();
          s.queue = v ? [v] : []; s.processed = 0; s.state = AL_INITIAL; s.routed = false;
          break;
        case AL_LOOPING: s.looping = !!v; for (const n of s.nodes) n.node.loop = s.looping && s.queue.length === 1; break;
        case AL_SOURCE_RELATIVE: s.relative = !!v; s.routed = false; s.applyPosition(); break;
        case AL_DISTANCE_MODEL: s.model = v; s.applyParams(); break;
      }
    },
    sourcef(id, param, v) {
      const s = src(id); if (!s) return;
      switch (param) {
        case AL_GAIN: s.gain = v; break;
        case AL_PITCH: s.pitch = Math.max(1e-3, v); break;
        case AL_REFERENCE_DISTANCE: s.ref = v; break;
        case AL_ROLLOFF_FACTOR: s.rolloff = v; break;
        case AL_MAX_DISTANCE: s.max = v; break;
        default: return;
      }
      s.applyParams();
    },
    source3f(id, param, x, y, z) {
      const s = src(id); if (!s || param !== AL_POSITION) return;
      s.pos = [x, y, z]; s.applyPosition();
      if (s.relative) { s.routed = false; if (s.out && s.state === AL_PLAYING) s.route(); }
    },
    getSourcei(id, param) {
      const s = src(id); if (!s) return 0;
      s.sync();
      switch (param) {
        case AL_SOURCE_STATE: return s.state;
        case AL_BUFFERS_PROCESSED: return s.state === AL_STOPPED ? s.queue.length : s.processed;
        case AL_BUFFERS_QUEUED: return s.queue.length;
        case AL_LOOPING: return s.looping ? 1 : 0;
        case AL_SOURCE_RELATIVE: return s.relative ? 1 : 0;
      }
      return 0;
    },
    queueBuffer(id, buf) {
      const s = src(id); if (!s) return;
      if (s.state === AL_STOPPED && s.processed >= s.queue.length) { /* OpenAL keeps the stopped queue; play() rewinds */ }
      s.queue.push(buf);
      if (s.state === AL_PLAYING) s.schedule(s.queue.length - 1, 0);
    },
    /** Removes the oldest processed buffer and returns its id (0 if none is processed). */
    unqueueBuffer(id) {
      const s = src(id); if (!s) return 0;
      s.sync();
      const avail = s.state === AL_STOPPED ? s.queue.length : s.processed;
      if (avail <= 0 || s.queue.length === 0) return 0;
      const b = s.queue.shift();
      if (s.processed > 0) s.processed--;
      for (const n of s.nodes) n.index--;
      return b;
    },

    listener3f(param, x, y, z) { if (param === AL_POSITION) { listener.pos = [x, y, z]; applyListener(); } },
    listenerOrientation(fx, fy, fz, ux, uy, uz) { listener.fwd = [fx, fy, fz]; listener.up = [ux, uy, uz]; applyListener(); },
  };
})();
