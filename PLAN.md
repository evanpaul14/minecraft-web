# minecraft-web: Java Edition 26.3 in the browser

Personal-use port of my own Minecraft Java Edition 26.3 install. Game code and assets stay local; nothing from Mojang is hosted or redistributed.

## Goal
Run the real, unmodified game logic (client and integrated server) in a browser tab, with full feature parity as the long-term target. Assets are read from my local `.minecraft` folder at runtime.

## Findings from the local install (`~/Library/Application Support/minecraft/versions/26.3`)
- Jar is **unobfuscated** (11,383 classes, readable names). Patching and bytecode translation are far easier than for older versions.
- Main class `net.minecraft.client.main.Main`; requires **Java 25** (`java-runtime-epsilon`).
- Rendering goes through `com.mojang.renderpearl`: abstract `GpuDevice` / `GpuDeviceBackend` with two backends today, `backend/opengl` (64 classes) and `backend/vulkan` (62 classes). **Plan: add a third backend, WebGPU.**
- 114 libraries. Portable: Netty, Guava, fastutil, Gson, DFU, JOML, Brigadier, ICU4J, commons-*, log4j, slf4j. Platform-bound: LWJGL (core, SDL, OpenGL, Vulkan, OpenAL, stb, freetype, jemalloc, shaderc, spvc, vma), JNA, oshi, jtracy, text2speech, java-objc-bridge, netty native transports, lz4-java, authlib/msal4j (auth).
- Local machine has Java 23 only; Java 25 JDK is needed for tooling.

## Architecture
```
 local .minecraft  --(File System Access API)-->  OPFS / IndexedDB cache
                                                        |
 26.3.jar + libs --(translate: TeaVM / WASM-GC)--> game.wasm  (+ JS glue)
                                                        |
   main thread: canvas, input, pointer lock, WebAudio, WebGPU device
   workers: integrated server, chunk meshing, async loaders (SharedArrayBuffer)
   optional: WebSocket <-> TCP proxy for multiplayer
```

## Phases

### Phase 0: Feasibility spike (go / no-go)
- Install a JDK 25; set up build tooling (Gradle).
- Run the jar through TeaVM (WASM-GC target). Record every unsupported bytecode, class, reflection use, and thread API.
- In parallel, try CheerpJ as a fallback to see whether the stock jar boots at all.
- Exit criteria: an inventory of blockers, and a chosen translator. If neither runs the game's startup path, reconsider (custom translator, or reimplementing the client).

### Phase 1: Boot headless
- Stub LWJGL, JNA, oshi, jtracy, text2speech with no-op shims.
- Boot `Main` to the point the window and renderer would be created; get logging out to the console.
- Handle reflection and resource loading (TeaVM reflection metadata, classpath resources from the jar bundled as a virtual filesystem).

### Phase 2: Window, input, filesystem
- Replace the LWJGL window/SDL layer with a canvas, keyboard, mouse, gamepad, and pointer lock.
- Virtual filesystem over OPFS/IndexedDB; folder picker to import my `.minecraft` `assets` and `versions` once.
- Memory: replace `MemoryUtil`/jemalloc with WASM linear memory; budget the heap.

### Phase 3: WebGPU backend (the core graphics work)
- Implement `GpuDeviceBackend` in a new `webgpu` package modelled on the Vulkan backend: buffers, textures, samplers, render pipelines, command encoder, render passes, queries, fences, surface.
- Shaders: shaderc/spvc are native, so translate GLSL to WGSL offline at build time (or ship a WASM build of naga/tint), cache by pipeline.
- Exit: title screen and panorama render.

### Phase 4: Singleplayer world
- Integrated server thread and chunk meshing on Web Workers; SharedArrayBuffer needs COOP/COEP headers on the dev server.
- Load an existing save from `saves/` (read/write through the virtual filesystem), then create a new world.
- Fix thread API gaps (executors, locks, blocking waits); main-thread blocking is forbidden in browsers, so audit all `join`/`wait` calls.

### Phase 5: Audio, fonts, images, misc
- OpenAL to WebAudio (positional audio, streaming music via the Vorbis decoder, jorbis is pure Java).
- stb_image to browser image decode (or a Java PNG path); freetype/TTF fonts via canvas or a Java rasteriser.
- Clipboard, screenshots, resource packs, options persistence, fullscreen.

### Phase 6: Multiplayer and auth
- WebSocket-to-TCP proxy (small local Node/Rust service) and a Netty transport that speaks over it.
- Microsoft sign-in via device-code flow in the browser (replacing the launcher's session).
- Skins and profile fetching through a CORS-friendly proxy.

### Phase 7: Parity and performance
- Parity checklist: every dimension, shaders/post effects, particles, entity rendering, GUI screens, commands, datapacks, resource packs, controls, accessibility.
- Performance: startup time (WASM size, streaming compile, caching), GC pauses, chunk-meshing throughput, frame pacing; profile with Chrome tracing.
- Compare behaviour against the desktop client side by side (same seed, same inputs).

## Risks
| Risk | Impact | Mitigation |
|---|---|---|
| Translator lacks Java 25 support | Blocks everything | Phase 0 spike; patch TeaVM or lower bytecode level with a transformer |
| Reflection / dynamic loading (DFU, registries, ServiceLoader) | Boot failures | Pre-generated reflection config; stub or replace specific classes |
| Integrated server threading | No singleplayer | Worker design early; fall back to a single-thread scheduler |
| Memory limits (WASM-GC heap, textures) | Crashes on big worlds | Lower default render distance; stream chunks; measure early |
| Shader translation fidelity | Visual bugs | Per-pipeline tests, image diffs vs desktop |
| Browser has no raw sockets | No multiplayer | WebSocket proxy |
| Legal | Takedown risk | Local personal use only; never publish Mojang code or assets |

## Updating to a new game version
One source of truth: `spike/game-version` (read by the dev server, page, node harnesses and `deploy-do.sh`); `spike/classpath-artifacts.txt` lists the libraries on the classpath, and `classpath.txt` is regenerated from it.
```
tools/update-game.sh <ver>            # fetch + diff report only (build/update/<old>-<new>.md); changes nothing in the tree
tools/update-game.sh <ver> --build    # + switch version, park the stale mcweb-full.wasm, gradle build
tools/update-game.sh <ver> --test     # + smoke test (tools/update/smoke.sh: bench world opens through DataFixer, join, walk, save, reopen)
tools/update-game.sh <ver> --deploy   # + deploy mcweb-opt to the droplet
tools/update-game.sh --rollback       # previous version, extracts and wasm
```
The report lists, in order of severity: classes the port names (webshim/plugin/shims/harness) that are gone, whose API changed, whose body changed; renderpearl API changes (the WebGPU backend); shader file changes (rerun `tools/shaderxlat/sweep.cjs`); library adds/removals/bumps. Blocking items stop `--build` unless `--force`. Fix shims/patches, rebuild, retest; then commit `game-version`, and optionally rebuild the Kaggle full-analysis module (`tools/kaggle/push.sh`).
Dry run on 26.4-snapshot-7: 3 named classes gone (`GlslCompiler`, `ShaderSource`, `SpvModule`), renderpearl restructured (render pass layouts and subpasses, `CommandEncoder` API), oshi-core replaced: a real port effort, not a version bump.

## Next action
Phase 3 in progress (see `docs/blockers.md`, iterations 20-25). The onboarding screen now renders in headless Chrome via WebGPU (iteration 25), driven from the CLI with `node spike/tools/cdp-run.cjs` (dev server: `node spike/harness/serve.cjs 8099`; do not use the Claude in Chrome extension).
Iteration 26: the two visible bugs are resolved (the panorama assets are 1x1 solid colour in this install; sprites were fixed by flipping clip-space y to GL render-target order). Next: depth-texture sampling, multi/indirect draws, `STBImageResize`/`STBImageWrite` natives, ICU data delivery, the remaining thread starvation (DataFixer init ~18 s) and the Node crash after a crash report (deep `Fiber.push` recursion). Exit for Phase 3: title screen and panorama render.

Iteration 31: Phase 3 exit met. The title screen renders in headless Chrome via WebGPU and responds to clicks (`CLICK` option in `cdp-run.cjs`). Next: Phase 4, singleplayer world creation.
Iteration 37: Phase 4 is close: a player joins the integrated world and the world renderer runs without crashes; the client is still on "Loading terrain..." (server throughput on one thread). In-memory client/server connection replaces Netty's local channel; class-init-order and ArrayDeque bugs fixed. See docs/blockers.md iteration 37.
Iteration 40: singleplayer server in a Web Worker (iteration 39), Create-to-world 328 s -> 156 s (stronghold rings in the background, spawn area radius 1), pause screens pause the worker's server. Next: world generation off the server thread (server runs ~1-2 TPS while chunks generate), page fps while chunks stream in, world persistence. See docs/blockers.md iterations 39-40.
Iteration 41: world generation runs on its own background fiber (ChunkMap executor, biome/noise fills), with the server yielding every tick: ~20 TPS while the first chunks generate (was 1-2), first chunk 17 s after the join. With 100+ chunks loaded the server tick itself (150-180 ms) is the bottleneck: next, profile the tick; then page fps while chunks stream in, world persistence. See docs/blockers.md iteration 41.
Iteration 42: sync class initializers (patched TeaVM AsyncMethodFinder + ClinitGuard) work end to end but fiber bookkeeping stays ~23%; background fibers yield only while the server needs the CPU; CatSpawner first-tick stall and natural-spawn biome lookups fixed. Next: why hot leaf methods are still async; the ~58 ms tick past 900 chunks. See docs/blockers.md iteration 42.
Iteration 43: sync methods (all library initializers, exception construction, toString, Formatter.format) cut async methods 148k -> 82k; fiber bookkeeping 23% -> 8% of worker CPU, spawn prep 72 -> 35 s, 20 TPS at 950 chunks (was 10-14). Next: the ~50 ms tick at 1200+ chunks, page fps, world persistence. See docs/blockers.md iteration 43.
Iteration 44: worlds and options persist in IndexedDB (write-through from TeaVM's file system and the region-file memory channels; the worker loads a world's regions on open): reload -> world list -> world reopens with spawn prep 1.2 s. Input survives Escape (focus re-reported after the pointer lock is lost). Fixed on the way: TeaVM `sorted().toList()` (patched classlib), `Files.*` blind to region files, `NoSuchFileException` type. Next: page fps while chunks stream in, the ~50 ms tick at 1200+ chunks, then Phase 5. See docs/blockers.md iteration 44.
Iteration 45: page 24-30 fps headless while chunks stream in (vsync-quantized; `AMBIENT_PARTICLES` cached, client tick -25%); server tick at ~950 chunks at night is vanilla mob AI under TeaVM (51% of worker CPU), with a TeaVM classlib fix for `Set.of`/`Map.of` lookups (linear scans; tag checks -80%); reopening a world waits for the worker's final save without freezing the page; "Save and Quit to Title" goes to the title screen; world export/import (.zip) and storage status on the harness page. Phase 4 exit met. Next: Phase 5 (audio, fonts, clipboard, screenshots, resource packs, fullscreen). See docs/blockers.md iteration 45.
Iteration 46 (Phase 5): sound works. OpenAL is emulated on WebAudio (`harness/audio.js`) under the game's unchanged channel/streaming code; sound tasks run inline (no sound thread); the asset index objects outside the jar (sounds.json, fonts, 377 MB of sounds) now reach the game: small ones at boot, sounds on demand. Menu music, UI clicks and in-world positional sounds play; pause/resume follow vanilla. Stream buffers 4x1 s -> 16x0.25 s removed a 45 ms hitch every second. Next: the rest of Phase 5 (screenshots, clipboard, fullscreen, resource packs), other languages, persisting fetched assets. See docs/blockers.md iteration 46.
Iteration 47 (Phase 5): screenshots (F2: async GPU readback, PNG via a NativeImage override, gallery/download on the page), clipboard paste (held key events until the browser paste event; Cmd as Ctrl on Mac), fullscreen state reaches the game (F11 in the trusted key handler; headless cannot grant it, checked with stubs), resource packs (import button, drop on canvas, "Open Pack Folder" picker; persisted; TeaVM ZipFile EOF patch; folder watcher stubbed). Next: other languages, persisting fetched sounds, a headed-browser check of fullscreen, then Phase 6. See docs/blockers.md iteration 47.
Iteration 48 (Phase 5): other languages (full list from the asset index's pack.mcmeta; lang files fetched when picked, the saved one preloaded at boot), fetched assets kept in the Cache API (second session: 33 cache hits), world icons written for worker worlds (with a fallback when few sections render) and shown in the world list, the vanilla title panorama (the asset index now wins over the jar's 1x1 placeholders), fullscreen checked in a headed Chrome (`HEADED=1`, needs `Page.bringToFront` + focus emulation) and a refused request no longer leaves the game believing it is fullscreen. Phase 5 is done. Next: Phase 6 (WebSocket proxy + Netty transport to a local offline-mode server first). See docs/blockers.md iteration 48.
Iteration 49 (Phase 6): multiplayer against a local offline-mode vanilla server. WebSocket-to-TCP relay in the dev server (`tools/ws-proxy.cjs`, loopback clients only), page sockets (`harness/sockets.js`), `SocketConnection` (VarInt frames + zlib compression) sharing the packet logic with `WorkerConnection` via `PacketConnection`. Server list ping (MOTD, players, latency), Join Server, play and chat work; the resolver's block-list/SRV setup crashed every connect (shimmed); servers.dat now survives a reload. Online-mode servers are refused with a message. Next: encryption (AES-CFB8) and Microsoft sign-in for online-mode servers, then skins/profiles. See docs/blockers.md iteration 49.
Iteration 50 (Phase 6, no sign-in): the game's web requests reach Mojang through an HTTP relay in the dev server (`tools/http-proxy.cjs`, page hook `harness/http-relay.js`), with Gson adapters for authlib's records (Gson cannot build records under TeaVM); AES/CFB8 + RSA + SHA-RSA shims, so the online-mode encryption handshake works (joined the local server through `tools/mc-encrypt-front.cjs`); Mojang's server block list and SRV records; skins: player heads and `?username=Name` for your own. Next: Microsoft sign-in (device code -> Xbox Live -> XSTS -> Minecraft token) and the session join, then Phase 7. See docs/blockers.md iteration 50.
Iteration 51 (Phase 7): server tick. Repeatable tick benchmark (`tools/bench-tick.sh`) and profile tools; binaryen `wasm-opt` as an optional post-pass (`tools/wasm-opt.sh`, `?wasm=mcweb-inl`): inlining with one-caller inlining capped plus coalesce-locals (V8 per-function size and locals limits) gives a 145 MB module (176) and a ~15% faster tick (29-32 ms vs 34-37 at ~950 chunks). Microsoft sign-in deferred. Next: collision chunk lookups off the async path, `Profiler.get`, startup time. See docs/blockers.md iteration 51.
Iteration 52 (Phase 7): fibers on JSPI stacks (`-Pjspi`, `?wasm=mcweb-jspi`): no coroutine transformation, module 176 -> 148 MB, build 3 min, server tick 35-46 -> 22-28 ms at ~1000 chunks (fiber helpers 14% -> 1% of worker CPU). Full-analysis TeaVM builds run on Kaggle (`tools/kaggle/`, 73-96 min): async methods 110k -> 70k but tick unchanged (38-40 ms); the AGGRESSIVE build hangs on the client. Next: page fps and wasm-opt with JSPI, JSPI as default. See docs/blockers.md iteration 52.
Iteration 53 (Phase 7): JSPI is the default build (`-Pcoroutines` for the old mode), with binaryen as a 31 s post-step (`mcweb-opt.wasm`, 116 MB, loaded by default). Page fps (new `tools/bench-fps.sh`, headless): 45 -> 63-78 walking, 67 -> 87 standing; server tick 17-21 ms at ~1000 chunks. A longer session (`tools/session-long.sh`) is clean in JSPI mode, but found a pre-existing bug: Save and Quit then reopening in the same page leaves ~200 chunks unreadable (`DataFormatException -3`, invalid region sectors). Next: that corruption, then a cheats-enabled bench world for Nether/End. See docs/blockers.md iteration 53.
Iteration 54 (Phase 7): the region corruption after a same-session reopen was two TeaVM classlib bugs, both patched: `ByteBuffer.allocateDirect` returned un-zeroed heap memory (new region headers were saved with free-list garbage) and `InflaterInputStream.skip` inflated into its own input buffer (every NBT scan that skipped data failed with `DataFormatException -3`). A play/save/reopen session now has no chunk errors. `?regioncheck` turns on region-file checks at save and load. Test runs are muted. Next: a cheats-enabled bench world (Nether/End, no deaths in the scripts), Microsoft sign-in (device code flow on the page, `harness/ms-auth.js`; works up to Minecraft's `login_with_xbox`, which answers 403 until Mojang approves the Azure client ID), startup time. See docs/blockers.md iteration 54.
Iteration 55 (Phase 7): traversal stutter. Section meshing ran inline and drained the whole compile queue inside one frame; it now runs on a mesher fiber that yields every 4 ms, also mid-section (frames > 50 ms 46-54 -> 11-20 per segment, p99 68-91 -> ~30 ms). Large unmappable GPU buffers (terrain uber buffers, 416 MB) keep no Java copy: page heap 1.66 -> 1.24 GB. The remaining 1-1.5 s freezes are major GCs marking the ~1 GB base heap. Frame-time stats in `bench-fps.sh`; `tools/prof-hitches.cjs`; `CHROME_LOG` for `--trace-gc`. Next: heap snapshot to find what dominates the base heap. See docs/blockers.md iteration 55.
Iteration 56 (Phase 7): singleplayer view/simulation distance 4 -> 12 (vanilla default). More work moved off the frame: fluid meshing now yields, the occlusion-graph rebuild (every section crossing) runs on the mesher fiber, and whole-file sounds (4,843 files, est. up to ~650 ms each on first play, mostly cave/underwater/biome ambience) are decoded by the browser's `decodeAudioData` instead of JOrbis on the client thread. Bench: still 77 fps, p99 28 ms; walking at 12 chunks 57 fps (14x the meshing of the old 4-chunk run). Details in docs/blockers.md.
Iteration 58 (Phase 7): the 1-2 s GC freezes were DataFixer's rewrite cache: vanilla `Main` pre-optimises the level-list types at boot (4.8-6.4 s here), leaving ~20M objects in a static cache that every major GC marked. `DataFixers.optimize` is now a no-op (DFU builds rules lazily, as vanilla does for chunks): page heap 1.24 -> ~0.6 GB, marking per GC 450-530 -> 3-83 ms, walking frames > 100 ms 7 -> 1. Full-analysis JSPI builds on Kaggle: `jfull` 101 MB after wasm-opt (116), boot 44.9 -> 38.4 s, same tick and fps; AGGRESSIVE miscompiles `Arrays.copyOf` (ArrayStoreException at boot). Pipeline creation measured: not a hitch source. New: `heapsnap=` step + `tools/heap-summary.cjs`. Also fixed: clouds (texel buffers are one byte per texel), the sky (triangle fans), the FPS cap and VSync (sleeping limiter, FIFO present on rAF); the worker follows the client's distance sliders (simulation 6 by default); `[tps]` shows chunk delivery (world generation, not sending, limits it). Full analysis on current sources (`jfull4`): world generation ~55% faster (91 vs 58 of 1,089 view chunks after the bench), boot 29 s, same page fps; it is now the page default (`mcweb-full.wasm`, installed by `tools/kaggle/fetch.sh`; `?wasm=mcweb-opt` for the local build). See docs/blockers.md iteration 58.
