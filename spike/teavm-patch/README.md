# TeaVM 0.16.0 patch: vtable builder crash on interface-only hierarchies

`WasmGCVirtualTableBuilder.setUpInterfaceInHierarchy` resolves each interface through its `merge` reference.
A trivial marker interface (no methods, no super-interfaces) is merged into its common implementor, often
`java.lang.Object`. A derived interface that has no implementors (`commonImplementor == null`, matching the
`parent == null` argument) then resolves to Object's *class* table and passes the `commonImplementor == parent`
check, so Object is merged into a real interface table. Object ends up abstract and gets no vtable global, and
code generation fails with an NPE at `WasmGCClassGenerator.createFillRegularClassFunction`.

Reproduced by any program that reaches `com.sun.jna.platform.win32.WinBase` (an interface with no implementors
that extends a marker interface), which `new CompoundTag()` does through Minecraft's oshi usage.

The fix adds `itf.cls.hasModifier(INTERFACE)` to the two acceptance checks. The source here keeps the shaded
`org.teavm.hppc` import, so it compiles against the published `teavm-core` jar.

`tools/build-teavm-patch.sh` builds a patched `teavm-core` into `build/teavm-repo` as version `0.16.0-mcweb`;
`build.gradle.kts` swaps it in. Upstream report to follow.

## Further patches (all built by `tools/build-teavm-patch.sh`)
- `WasmGCClassGenerator`: per-class init code goes into `teavm@initChunkN` functions (250 classes or 1500 entries each) instead of one
  `teavm@initializer`, which reached 8.7 MB and exceeded V8's 7,654,321-byte function limit. Reflection no longer generates
  instantiators for `Fiber$Platform*` (mapped to anyref/funcref/exnref).
- `CoroutineTransformation`: block types of the "optimized" block/conditional wrappers use nullable reference types, fixing a
  non-null vs nullable validation error in async-split functions.
- Workflow: after each build run `wasm-opt --all-features build/web/wasm-gc/mcweb-spike.wasm -o /dev/null` (lists all validation errors in ~16 s;
  V8 reports one per run), then `node --stack-size=8000 harness/run-node.cjs`.
- `AsyncMethodFinder` ("sync methods"; active only when the system property `mcweb.clinitSync` names a deny-list file, which
  `build.gradle.kts` sets): class initializers of game and library classes (everything but `java.*`, `javax.*`, `jdk.*`,
  `sun.*`, `org.teavm.*`, `web.*`), `Throwable` constructors, every `fillInStackTrace()` / `toString()` override and
  `Formatter.format` stay out of the async set and do not make their callers async. TeaVM's call graph is imprecise (a
  megamorphic `toString` reaches some lazy init that may block), so without this most of the game was async and ~25% of the
  worker's CPU went to fiber bookkeeping. The build plugin guards each such method with `web.shim.ClinitGuard` (exception-safe
  enter/exit; `Fiber.suspend` fails loudly inside one); a deny-list line `pkg.Class` (initializer) or `pkg.Class.method`
  restores TeaVM's treatment. `MCWEB_ASYNC_REPORT=<file>` and `MCWEB_ASYNC_WHY=<substr,...>` write the async roots and the
  call chain that made a method async.

## teavm-classlib patches (also built by `tools/build-teavm-patch.sh`, as `teavm-classlib` `0.16.0-mcweb`)
- `TSortedStreamImpl.estimateSize`: returned the estimate of the source it had already drained into its array (0 for a sized
  collection), so `toArray()`/`toList()` allocated a too-small array and threw `ArrayIndexOutOfBoundsException` (any
  `sorted().toList()`, e.g. `LevelStorageSource.loadLevelSummaries`). Now returns the elements left in the sorted array.
  `build.gradle.kts` substitutes the version in every configuration (`configurations.all`).
- `TByteBuffer.allocateDirect` (WasmGC): zeroes the block from `Heap.alloc`, which hands out recycled memory (old contents and the
  free-list node fields). Java promises a zeroed direct buffer; `RegionFile` headers were saved with that garbage (iteration 54).
- `TInflaterInputStream.skip`: inflated into `buf`, the array holding the inflater's unconsumed input, corrupting the stream
  (`DataFormatException -3` in every NBT scan that skipped data). Now uses its own scratch buffer (iteration 54).
- `TTemplateCollections.NElementSet` / `NEtriesMap` (`Set.of`, `Set.copyOf`, `Map.of`, `Map.copyOf`): the copy constructor packed
  the hash table into a dense array and the varargs one filled it to 100%, so `contains`/`get` scanned every element on a miss
  (and an empty `NEtriesMap.get` divided by zero). Now a dense element array for iteration plus an open-addressing index
  (power-of-two size, at most half full, `1 + position`, 0 = empty). Checked by the probe `web.probe.CollProbe`.

## JSPI mode (iteration 52; the default since iteration 53, `-Pcoroutines` for the old mode)
Blocking calls suspend the real wasm stack through WebAssembly JSPI instead of TeaVM's coroutine transformation.
- `AsyncMethodFinder.find` returns no async methods when the system property `mcweb.jspi` is set (by `build.gradle.kts`
  unless `-Pcoroutines`; it then also drops `mcweb.clinitSync`): no method gets the save/restore code.
- `org.teavm.runtime.Fiber` (teavm-core, now also swapped into the project classpath): `jspiMode()` is `false` in the jar and
  rewritten to `true` by `web.build.RedirectTransformer` in JSPI mode. `start` enters the exported `mcweb_fiberRun` on a
  new stack (import `mcwebJspi.spawn` -> `WebAssembly.promising`); `suspend` runs the `AsyncCall` and, unless it completed
  synchronously, parks in `mcwebJspi.wait` (a `WebAssembly.Suspending` import) until the callback calls `mcwebJspi.wake`.
  JS glue: `jspiImports` in `harness/teavm-runtime.js` (always present; coroutine builds never call it).
- `TObject.monitorEnterSync/monitorExitSync` (teavm-classlib): with no async methods every `synchronized` compiles to the
  sync variants, which threw on contention; in JSPI mode they call the blocking `monitorEnter/monitorExit`.
- Stack: JSPI stacks default to 984 KB (as does Chrome's main stack). `--stack-size=N --experimental-wasm-growable-stacks`
  (V8 flags; `JSFLAGS=` in `tools/cdp-run.cjs`) let them grow: probe recursion 256k deep passes.
- Probe `web.probe.JspiProbe` (sleep, threads/join, wait/notify, contended monitor, interrupt, recursion, fib cost):
  identical results in both modes; a may-suspend recursive fib runs at plain speed under JSPI (6 ms vs 13 ms, sync 5 ms).
