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
- `TTemplateCollections.NElementSet` / `NEtriesMap` (`Set.of`, `Set.copyOf`, `Map.of`, `Map.copyOf`): the copy constructor packed
  the hash table into a dense array and the varargs one filled it to 100%, so `contains`/`get` scanned every element on a miss
  (and an empty `NEtriesMap.get` divided by zero). Now a dense element array for iteration plus an open-addressing index
  (power-of-two size, at most half full, `1 + position`, 0 = empty). Checked by the probe `web.probe.CollProbe`.
