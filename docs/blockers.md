# Phase 0: static blocker inventory (26.3.jar)

Source: `jdeps -verbose:class` over `26.3.jar`, using the JDK 25.0.1 bundled with the launcher
(`~/Library/Application Support/minecraft/runtime/java-runtime-epsilon/mac-os-arm64/.../Home/bin`).
No translator has been run yet; this is a read-only scan.

## JDK modules the game touches beyond java.base
| Module | Used by | Plan |
|---|---|---|
| java.desktop | `blaze3d.audio.{Channel,OpenAlUtil,SoundBuffer}`, `client.sounds.{AudioStream,JOrbisAudioStream,LoopingAudioStream,SoundBufferLibrary}` (javax.sound `AudioFormat`/`AudioInputStream`), `server.gui.MinecraftServerGui` | Small: replace the javax.sound types with a tiny shim; drop the server Swing GUI |
| jdk.jfr | `util.profiling.jfr.event.*` (11 event classes) | Stub: no-op event base class |
| java.net.http | `realmsclient.client.{FileDownload,FileUpload}` | Realms only; reimplement over `fetch` later |
| java.management | `Minecraft`, `MinecraftServer`, `Util`, `SystemReport`, `ServerWatchdog`, `DebugEntry*Memory`, JMX stats | Stub MXBeans (memory, runtime, threads) |
| java.naming | `multiplayer.resolver.ServerRedirectHandler` (SRV DNS lookup) | Stub or DNS-over-HTTPS |
| java.xml | `gametest.framework.JUnitLikeTestReporter` | Ignore (gametest only) |

## Native / platform libraries (contained in a small set of packages)
LWJGL users by package: `renderpearl.backend.opengl` 36, `renderpearl.backend.vulkan` 25+6+4,
`blaze3d.platform` 18, `blaze3d.audio` 7, `renderpearl.frontend.shaders` 6, `blaze3d.vertex` 6,
`client.renderer` 4, `client.gui.font.providers` 4 (freetype), `client` 3, `client.renderer.texture` 2.

Implications:
- The OpenGL and Vulkan backends can be left out of the web build entirely; WebGPU replaces them.
- `renderpearl.frontend.shaders.{GlslCompiler,PipelineBuilder}` use shaderc/spvc, so the shader front end must be replaced or run at build time (GLSL to WGSL). Keep the frontend API.
- `blaze3d.platform` (window, input, `NativeImage`/stb) and `blaze3d.audio` (OpenAL) need web implementations.
- `blaze3d.vertex.ByteBufferBuilder`, `NativeImage`, `GlBuffer` use `MemoryUtil` (native memory): needs a linear-memory-backed shim.
- JNA / oshi / jtracy / text2speech: `NativeImage`, `TracyBootstrap`, `TracyFrameCapture`, `TracyGpuProfiler`, `GameNarrator`, `DebugEntrySystemSpecs`, `Main`, `Minecraft`, `MinecraftServer`, `GameRenderer`, `Gui`, `AccessibilityOnboardingScreen`. All stub-able.

## Still to measure (needs a translator run)
- Reflection and `ServiceLoader` use (DFU, registries, log4j, Netty).
- `invokedynamic` / `MethodHandle` / `VarHandle` usage and Java 25 language features (records, sealed types, pattern switch) vs TeaVM support.
- Thread APIs: executors, `LockSupport`, blocking `join`/`wait` on the main thread.
- Output size and startup time.

## Tooling state
- JDK 25.0.1 is available from the launcher runtime; no install needed.
- Gradle and TeaVM are not installed yet (needs `brew install gradle` or the wrapper).

---

# Phase 0 result: TeaVM 0.16.0 (WasmGC) run on 26.3.jar

Setup: `spike/` (Gradle 9.8.2, JDK 25.0.1 from the launcher runtime, plugin `org.teavm` 0.16.0,
57 jars from the local install on the classpath, main class `net.minecraft.client.main.Main`).
Build time to the failure report: about 3.5 minutes. Full log: `spike/build.log` (8,182 lines, git-ignored).

Outcome: **the build fails, but only on missing JDK class-library support.** TeaVM parsed Java 25 bytecode
fine; it reported **37 missing classes and 59 missing methods**, no bytecode-level failures.

## Missing JDK classes (distinct)
- Concurrency (the big one): `ReentrantLock`, `ReentrantReadWriteLock`, `Lock`, `ReadWriteLock`, `Executors`,
  `ForkJoinPool`, `AbstractExecutorService`, `ThreadFactory`, `CompletableFuture`, `ConcurrentLinkedQueue`,
  `LinkedBlockingQueue`, `AtomicInteger/Long/ReferenceArray`, `TimeoutException`
- Unsafe: `sun.misc.Unsafe`, `jdk.internal.misc.Unsafe` (Guava, Netty, fastutil, LZ4 use it)
- Native loading: `UnsatisfiedLinkError`, `System.load/loadLibrary/mapLibraryName` (LWJGL, JNA)
- I/O: `FileChannel`, `FileLock`, `Channels`, `Process`, `RandomAccessFile`, `Files`/`Path` gaps
- Misc: `HexFormat`, `MessageDigest`, `ManagementFactory`, `StackWalker`, `ScopedValue`, `PhantomReference`,
  `StringCharacterIterator`, `ObjectStreamField`, `Proxy`/`Authenticator`, `Certificate`, `java.sql.Date`,
  `jdk.jfr.FlightRecorder`, `org.apache.log4j.Logger` (log4j bridge)

## Missing methods (59; top owners)
`System` (28: load, loadLibrary, mapLibraryName, exit...), Guava `LocalCache$Segment` / `MapMakerInternalMap$Segment`
(lock/unlock, since they extend `ReentrantLock`), `ClassLoader` (11), `MethodHandles` (lookup), `Locale`, `Runtime`
(addShutdownHook), `UUID`, `Class` (generics), `Character`, `StreamSupport`, `ConcurrentHashMap.newKeySet`.

## Conclusion
- TeaVM's built-in class library is the gap, not the game's own code. Most of the work is a **JDK compatibility layer**
  (locks, executors, futures, atomics, Unsafe, NIO channels) plus the native stubs already planned.
- Blocking primitives matter: TeaVM emulates threads with coroutines on a single JS thread, so real parallelism
  (integrated server and meshing on separate workers) needs a custom design, not the stock `Thread`.
- Decision pending: (a) keep going with TeaVM and write the compat layer, or (b) test CheerpJ, which provides the
  real JDK class library and threads but is slower and less proven on Java 25.

---

# Decision (2026-11-04): keep TeaVM

CheerpJ is dropped. Plan: JDK compat layer as shim classes in `spike/src/main/java` (same `java.*` package names),
starting with single-thread no-op locks, then executors/futures/atomics/Unsafe/NIO, then native stubs.
Iterate: build, read the missing-class list in the log, shrink it. Worker-based parallelism comes later (Phase 4).

## Iteration 1 (locks shim)
- Shims live in `spike/src/shims` (own source set, javac `--patch-module java.base=...`; plain `src/main/java` is rejected: "package exists in another module").
- TeaVM accepts them. `ReentrantLock`/`Lock` no longer missing; 397 "not found" lines (122 distinct) remain.
- Build now takes **14 min** (was 3.5), because TeaVM analyzes further before failing. Need a faster loop.
- Next: `ReentrantReadWriteLock` needs nested `ReadLock`/`WriteLock` + `getReadLockCount`/`isWriteLocked`; `LockSupport`; then
  concurrent (Executors, ThreadFactory, Future, CompletableFuture, queues, atomic arrays), `HexFormat`, `Unsafe`, NIO channels.

## Iteration 2 (concurrency batch + faster build)
- Build time **14 min -> 55 s** with `fastGlobalAnalysis`, no debug info/source map, `optimization = NONE` (set in `spike/build.gradle.kts`).
- Shimmed: RW-lock nested classes, LockSupport, executors/futures (inline), CompletableFuture, queues, atomic arrays, HexFormat. All gone from the missing list.
- Newly exposed or still missing classes: `locks.Condition` (our `Lock.newCondition` references it), `LongAdder`, `ConcurrentSkipListMap`,
  `Scanner`, `LineNumberReader`, `ObjectInputStream`/`ObjectStreamClass`/`ObjectStreamField`, `VarHandle`, `Unsafe` (both), `FileChannel`/`FileLock`/`Channels`,
  `ManagementFactory`, `StackWalker`, `ScopedValue`, `PhantomReference`, `MessageDigest`, `StringCharacterIterator`, `Spliterators$AbstractSpliterator`,
  `UnsatisfiedLinkError`, `Process`, `InetAddress`/`NetworkInterface`/`Proxy`/`Authenticator`, SSL + `Certificate`/`KeyStore`/`X509EncodedKeySpec`,
  `javax.naming`, `javax.script`, `java.sql.Date`, `java.beans.PropertyChangeEvent`, `jdk.jfr.FlightRecorder`.
- Optional deps still missing: Disruptor (log4j async), OSGi, log4j 1.x `Logger`. Likely excludable.
- 76 distinct missing methods remain, mostly on existing TeaVM classes (`System`, `ClassLoader`, `Runtime`, `Locale`...): need TeaVM substitution, not patch-module.

## Iteration 3 (misc shims, Unsafe stubs, redirect plugin)
- `Condition`, `LongAdder`, `ConcurrentSkipListMap`, `Scanner`, `LineNumberReader`, `StringCharacterIterator`, `PhantomReference`, `UnsatisfiedLinkError` shimmed.
- `sun.misc.Unsafe` / `jdk.internal.misc.Unsafe`: generated all-throwing stubs (`/scratchpad/genunsafe.py` logic; sources in `spike/src/shims-unsupported` and `src/shims/jdk`). Callers (JOML, Guava, Netty) probe and fall back.
  One javac patched module per compile, hence separate source sets `shims` (java.base) and `shimsUnsupported` (jdk.unsupported).
- **Redirect plugin** (`spike/src/plugin`, a TeaVM `ClassHolderTransformer` loaded via `META-INF/services/org.teavm.vm.spi.TeaVMPlugin`):
  for members missing from TeaVM's classlib on classes it already has (which cannot be shadowed), calls are rewritten to static methods in `web.shim.<Owner_with_underscores>`
  (implementations in `spike/src/webshim`, listed in `src/plugin/resources/webshim-classes.txt`). Static calls, instance calls (receiver passed first) and constructors (`_new` factory) work. Only applied when TeaVM cannot resolve the original.
- TeaVM's `UUID` stores only a string; bits are derived from it.
- Result: 43 missing classes, 41 missing members (was 77 members). Build 40 s.

### Still open
- Classes: Disruptor, OSGi, log4j 1.x (optional probes); `VarHandle` + `MethodHandles.lookup/findVarHandle` (Guava picks a helper at runtime); `ObjectInputStream`/`ObjectStreamClass`/`ObjectStreamField`;
  `MessageDigest` (+ `UUID.nameUUIDFromBytes`); `FileChannel`/`FileLock`/`Channels` and the `getChannel()`/`FileDescriptor` members; `ManagementFactory`, `StackWalker`, `ScopedValue`, `Process`;
  networking/SSL/security (`InetAddress`, `Proxy`, `Authenticator`, `SSLContext`..., `KeyStore`, `Certificate`, `X509EncodedKeySpec`); `javax.naming`, `javax.script`, `java.sql.Date`, `PropertyChangeEvent`, `jdk.jfr.FlightRecorder`, `Spliterators$AbstractSpliterator`.
- Members via redirect: `Locale` (6), `Date.toInstant/from`, `Files.getFileStore/probeContentType`, `Path.resolve(String,String...)`, `File.toPath`, `Charset.isSupported`, `Base64.getMimeEncoder`, `Calendar.getCalendarType`,
  `Collections.unmodifiableSortedMap/Set`, `ConcurrentHashMap.newKeySet`, `Pattern.asPredicate`, `Spliterators.iterator`, `StreamSupport.intStream/longStream`, `Package.getImplementationVersion`, `Class.getModule`,
  `Thread.<init>(ThreadGroup,Runnable,String,long)`, `ScheduledThreadPoolExecutor.getQueue/setContinue...`, a few fields (`FileDescriptor.out/err`, `Proxy.NO_PROXY`, `FileChannel$MapMode`).

## Iteration 4 (logging backend swap, MessageDigest, redirect batch)
- **Logging:** `log4j-core` and `log4j-slf4j2-impl` are dropped from the TeaVM classpath (`droppedJars` in `build.gradle.kts`) and replaced by a tiny slf4j
  provider (`web.shim.log`, console output). This removed the whole Disruptor / JNDI / SSL / JMX / scripting / OSGi cluster. `LogUtils.getLogger/configureRootLoggingLevel/isLoggerActive`
  are force-redirected (`override_` prefix in a shim method forces a redirect even when the original exists), since LogUtils needs StackWalker and log4j-core.
- **Plugin:** redirects match on owner + name + parameter types (return type ignored, so shims may return `Object` for types TeaVM lacks); `override_` forces; `override__new` forces a constructor replacement
  (used to keep Guava's `VarHandleAtomicHelper` out of the build; Guava falls back to its Unsafe/synchronized helper).
- **New shims:** `MessageDigest` (MD5, SHA-1, SHA-256; verified identical to the JDK on 39 inputs incl. block boundaries), `StackWalker`, `ScopedValue`, `Module`/`ModuleLayer`, `Proxy`, `Authenticator`,
  `PasswordAuthentication`, `InetAddress`, `InetSocketAddress`, `SocketAddress`, `UnknownHostException`, `Certificate`, `ObjectInputStream`/`ObjectStreamClass`/`ObjectStreamField`, `FileChannel`/`FileLock`/`Channels`.
- **New redirects:** `File.toPath`, `Locale` (6), `Date.from/toInstant`, `Calendar.getCalendarType`, `Collections.unmodifiableSorted*`, `ConcurrentHashMap.newKeySet`, `Pattern.asPredicate`,
  `Spliterators.iterator`, `StreamSupport.intStream/longStream`, `Base64.getMimeEncoder`, `Files.getFileStore/probeContentType`, `Class.getModule`, `FlightRecorder.isAvailable`, `JfrProfiler.getInstance`.
- NativeLibrariesBootstrap.loadLibraries / isVulkanLoaderAvailable are no-ops.
- **Result:** 78 missing classes, 93 members. The count rose because analysis now gets past the startup path into the next layer; it is exploration, not regression.

### What the new layer is (build8.log)
- **Networking (Netty NIO transport):** `Socket`, `ServerSocket`, `Selector`, `SocketChannel`, `ServerSocketChannel`, `SelectionKey`, `Datagram*`, `MulticastSocket`, `NetworkInterface`, `IDN`, `Inet6Address`, `java.net.http.*`, plus the many channel exceptions.
  This is Phase 6 (WebSocket proxy); until then, cut the NIO transport out rather than shimming 25 classes.
- **Crypto:** `javax.crypto.*`, `KeyPair(Generator)`, `Signature`, `PublicKey`, `X509EncodedKeySpec`/`X509Certificate`. Needed for online multiplayer login; stub now, real impl via SubtleCrypto/pure Java later.
- **NIO file extras:** `FileStore`, `WatchService`, attribute views (`Posix`/`Dos`), `PathMatcher`, `AtomicMoveNotSupportedException`: reached via Files/FileSystem code.
- **Audio:** `javax.sound.sampled.AudioFormat` (Phase 5), **management:** `ManagementFactory`/`MemoryMXBean`/`ThreadInfo`, **JFR:** `jdk.jfr.Event` (event classes).
- **Concurrency leftovers:** `CountDownLatch`, `Semaphore`, `CopyOnWriteArraySet`, `ThreadPoolExecutor`, `StampedLock`, `AbstractOwnableSynchronizer`; also `StringJoiner`, `CRC32C`, `ExceptionInInitializerError`, `java.sql.Date`, `FileDescriptor`, `Process`/`ProcessBuilder`.
- **Method gaps:** 29 on `java.lang` (mostly `Thread`/`Class`/`String` details), 15 in Netty, 19 in `java.nio`.

## Iteration 5 (subsystem cuts): analysis passes
- **Dependency analysis now completes with zero "not found" errors** (down from 37 classes / 59 methods at the first run, peaking at 78 / 93 while the frontier moved deeper).
  The build then proceeds into code generation (about 8.5 min) and fails with an internal TeaVM `NullPointerException`; stack trace pending (`spike/build15.log`).
- **Plugin additions:** `webshim-stubs.txt` (`throw` / `empty` / `kill` body replacement, `pkg.*` prefixes), generic cut of `VarHandle`/`MethodHandle`/`MethodHandles`/`MethodType`/`Lookup` calls
  to `web.shim.Unsupported.kill*`, `super(...)` constructor aliasing for `Thread`.
- **Subsystems cut by stub:** Netty NIO/epoll/kqueue/unix transports and socket configs, Netty native loader, log4j 1.x bridge, `Connection.connect`, HttpUtil downloads/ports, LAN ping/detect, Realms download/upload/ping,
  `Crypt`, login key handling, SystemReport host introspection, pack-folder watcher, JFR profiler, narrator, ICU file mapping, Chase debug server/client.
  All of these must be revisited in their phases (networking and crypto in 6, filesystem and watchers in 2/4, narrator and audio in 5).
- **Shims added:** `jdk.jfr.Event` (never enabled), `java.sql.{Date,Time,Timestamp}`, `java.lang.management.*`, `javax.sound.sampled.{AudioFormat,AudioInputStream}`, socket/NIO channel types and exceptions,
  `Process`/`ProcessBuilder`, security/crypto types (`Key`, `KeyPair`, `Signature`, `KeyFactory`, `X509EncodedKeySpec`, `Cipher`, `SecretKey`, `X509Certificate`), `CountDownLatch`, `Semaphore`, `StampedLock`,
  `ThreadPoolExecutor`, `CopyOnWriteArraySet`, `StringJoiner`, `CRC32C`, `Thread$State`, `Spliterators$AbstractSpliterator`, file attribute views, `FileStore`, `PathMatcher`.
- **Redirects added:** `Reader`/`BufferedReader` helpers, `String.lines`, multi-dim `Array.newInstance`, `ByteBuffer.slice(II)`, `Path.resolve(String,String...)`, `Files.*` extras, `FileSystem.getPathMatcher`,
  `Inflater` ByteBuffer overloads, `UUID.nameUUIDFromBytes/version`, `Duration`/`TimeUnit` bridges, `URL.openConnection(Proxy)`, `Thread.onSpinWait/sleep(Duration)/getState`, `Math.fma(double)`.

## Iteration 6: code generation passes; a `.wasm` is produced
- **The internal NPE was a TeaVM bug, not a Minecraft problem.** `WasmGCVirtualTableBuilder.setUpInterfaceInHierarchy` resolves interfaces through merge references. A trivial marker interface is merged into
  its common implementor (often `java.lang.Object`); a derived interface with no implementors (`commonImplementor == null`) then resolves to Object's class table, passes `commonImplementor == parent`
  (both null), and Object is merged into a real interface table. Object ends up abstract with no vtable global and `createFillRegularClassFunction` dereferences null.
  Triggered here by `com.sun.jna.platform.win32.WinBase` (an implementor-less interface extending a marker interface), reached through oshi.
- **How it was found:** a 45 s mini project (`new CompoundTag()` was enough to reproduce) plus a debug build of `teavm-core` that printed the merge. Details and the two-line fix are in `spike/teavm-patch/`;
  `spike/tools/build-teavm-patch.sh` builds the patched core into `build/teavm-repo` and `build.gradle.kts` swaps it in as `0.16.0-mcweb`. Worth reporting upstream.
- **`fastGlobalAnalysis = false` is not an option:** it ran for 87 min without finishing, so it stays `true`.
- **Stubbed with `throw`:** `oshi.*`, `com.sun.jna.*` (host introspection and native bindings; nothing to do in a browser). `TracyBindings` natives are no-op redirects.
- **Result:** all 16.7k classes / 99k methods compile and `mcweb-spike.wasm` is emitted (211 MB, unoptimized, no debug info; size work belongs to Phase 7). Gradle still reports failure because 335 native methods have
  no `@Import`: `org.lwjgl.system.JNI` (110), `LibFFI` (42), the OpenGL bindings `GL11C`..`GL45C` (about 100), CoreFoundation/DynamicLinkLoader/Win/Linux loaders, VMA, STB, `MemoryAccessJNI`, `ThreadLocalUtil`, and
  `ca.weblite.objc.RuntimeUtils`. These are the LWJGL stubs scheduled for Phase 1; the OpenGL and Vulkan sets disappear once the WebGPU backend (Phase 3) replaces them.

## Iteration 7: native stubs, valid module, first boot in Node
- **Native methods:** `RedirectTransformer.stubNative` gives every native method of a non-JDK class a body that throws `UnsupportedOperationException("native: Cls.method")`. Gradle now exits 0; the first runtime use names the offender.
- **V8 function size cap:** V8 rejects wasm functions over 7,654,321 bytes. `teavm@initializer` was 8.7 MB. `teavm-patch` now emits per-class init into `teavm@initChunkN` functions (250 classes or 1500 entries each); the initializer is 388 KB.
- **Validation errors fixed** (V8 reports one per build; `wasm-opt --all-features x.wasm -o /dev/null` lists all of them in 16 s, use it after every build):
  - redirected calls returning `Object` where a typed value is expected (`MethodHandles.lookup()` into `Callback$Descriptor`): the plugin casts redirect results back to the declared type;
  - `ScheduledThreadPoolExecutor` shim now extends the `ThreadPoolExecutor` shim; added `Inet4Address` and `java.security.Permission` shims (`RuntimePermission` extends it);
  - `Fiber$PlatformObject/Function/Exception` are anyref/funcref/exnref in WasmGC: their constructors are emptied and reflection no longer generates instantiators for them (TeaVM patch);
  - coroutine transformation block types in "optimized" wrappers are now nullable (TeaVM patch), fixing a non-null vs nullable mismatch in async-split functions.
- **Harness:** `spike/harness/run-node.cjs` (`node --stack-size=8000 harness/run-node.cjs`) and `index.html` for Chrome. The module loads in 1.8 s and `Main.main` runs; slf4j shim output reaches the console.
- **First runtime failure:** `joptsimple.internal.Reflection.findConverter` throws `class java.io.File is not a value type` from `Main.main` (option parser needs reflective `valueOf`/constructor lookup). Next: replace the option parsing or supply reflection metadata for the converter types.

## Iteration 8 (Phase 1): option parsing passes, first game-level crash
- `joptsimple.internal.Reflection.findConverter` and `Messages.message` are force-redirected (`web.shim.joptsimple_internal_*`): converters are chosen by class name (String, numbers, Boolean, File, Path); messages report the key plus arguments since there is no `ResourceBundle`.
- The earlier "File is not a value type" failure is gone. The next exit was `MissingRequiredOptionsException [accessToken, version]`, which was just the harness passing no args. `run-node.cjs` now passes `--version 26.3 --accessToken 0 --gameDir /game --assetsDir /game/assets`.
- **Now:** `Main` runs to a "Pre-bootstrap" crash report (crash handler works). Cause: `IllegalStateException: No jar file system provider found`, i.e. vanilla resource access via `FileSystems.newFileSystem(jar)`. This is the classpath-resources / virtual filesystem item.
- Noise to clean up (all `UnsupportedOperationException` from stubs): `SystemReport` memory/hardware/software/JVM flags, `Modules`, and `SDL Platform: Unknown platform: TeaVM` (LWJGL platform detection).
- Full rebuild is about 11 min; harness-only changes need no rebuild.

## Iteration 9 (Phase 1): jar provider placeholder
- `Util.<clinit>` looked up the `jar` `FileSystemProvider`; `web.shim.java_nio_file_spi_FileSystemProvider` now overrides `installedProviders()` with a placeholder `jar` provider that throws on use. Build 8 min, exit 0.
- **The "No jar file system provider" crash is gone.** The "Pre-bootstrap" crash report remains, now with `NullPointerException` as the cause. The stack frames are all `Throwable$FakeClass.fakeMethod` (no debug names), so the NPE source is not yet known.
- Next: make the NPE locatable (debug info or name section in the build, or log markers around the `Main` pre-bootstrap calls), then fix it.

## Iteration 10 (Phase 1): symbolized stack traces; three runtime bugs fixed
- **Symbolized traces:** `debugInformation = true` writes `mcweb-spike.wasm.teadbg`. Extract `org/teavm/backend/wasm/deobfuscator.wasm` from `teavm-wasm-gc-deobfuscator-0.16.0.jar` to
  `build/web/wasm-gc/mcweb-spike.wasm-deobfuscator.wasm`; `run-node.cjs` passes `stackDeobfuscator: {enabled, infoLocation: 'external'}` and sets `Error.stackTraceLimit = 200` (the default 10 truncated the Java frames).
- **Probe builds:** `gradle generateWasmGC -Pprobe=web.probe.Probe` builds `src/main/java/web/probe/Probe.java` into `build/probe` (`harness/run-probe.cjs`). It must call `Main.main` so the reachable set
  matches the full build; a small closure alone fails wasm validation (another TeaVM bug, not chased).
- **The pre-bootstrap NPE:** `ResourceKey.VALUES` is a Guava `MapMaker().weakValues()` map whose `computeIfAbsent` returns null here, so every `Registries.*` key was null. `web.shim.com_google_common_collect_MapMaker`
  makes `weakValues()` a no-op (values held strongly).
- **`WeakReference(null)`:** JS `WeakRef` rejects null (`RecipeCache`). Handled by wrapping `imports.teavm.createWeakRef` in the harness; the browser page needs the same wrapper.
- **Guava `AbstractFutureState`:** `Class.forName("java.lang.invoke.VarHandle")` succeeds, then the VarHandle helper's `<clinit>` throws outside any try/catch. `tryMakeVarHandleAtomicHelper` is now redirected to return null
  (Guava falls back to its guarded helpers). `RedirectTransformer` accepts an `Object` receiver for forced shims whose owner class is package-private.
- **Now:** `Blocks` bootstrap passes. `Language.<clinit>` fails with an NPE in `InputStreamReader.fillBuffer`: `getResourceAsStream("/assets/minecraft/lang/en_us.json")` returns null. This is the
  classpath-resource item: game jar resources (lang, models, tags, data packs) need to be embedded or served through a virtual filesystem / `Class.getResourceAsStream` shim.

## Iteration 11 (Phase 1): classpath resources; Bootstrap passes
- **Resources:** `Class/ClassLoader.getResourceAsStream` (and `getSystemResourceAsStream`) are force-redirected to `web.shim.Resources`, which calls `globalThis.mcwebResource(path)` (returns `Int8Array|null`).
  The node harness serves it from `build/jar-extract` (`unzip 26.3.jar -d build/jar-extract`); the browser page will need a fetch/OPFS-backed equivalent. `MCWEB_TRACE_RES=1` logs lookups.
- **Logger recursion:** the game replaces `System.out/err` with `LoggedPrintStream` (logs via slf4j); `WebLogger` printed to `System.out`, recursing until OOM at the 2 GB default heap. It now writes to `console` via JSO.
- **Memory:** block-state/VoxelShape bootstrap is heavy in the unoptimized build; run node with `--max-old-space-size=8000` (about 30 s).
- **Debug aid:** `MCWEB_PAUSE_MS` in `run-node.cjs` is unreliable for stuck wasm; `node --prof` plus `--prof-process` worked to find hot code.
- **Now:** `Bootstrap` and `Language` pass. `ClientBootstrap.bootstrap` -> `VulkanFeatureSets` -> LWJGL `Platform.<clinit>` throws `LinkageError: Unknown platform: TeaVM`.
  Next: stub LWJGL platform/struct layer (or drop the Vulkan/OpenGL backends from the client bootstrap path) so `Main` proceeds toward window creation.

## Iteration 12 (Phase 1): LWJGL platform detection passes
- `System.getProperty(String)` is force-redirected (`java_lang_System.override_getProperty`): `os.name` reports `Linux` and `os.arch` `amd64` (TeaVM's `TeaVM` made `Platform.<clinit>` throw `LinkageError`); other keys go to `System.getProperties()`.
- `LinkageError: Unknown platform` is gone. Build 7.6 min.
- **Now:** `org.lwjgl.system.Library.loadSystem` throws `UnsatisfiedLinkError: Failed to locate library: liblwjgl.so`, and `MemoryUtil.ngetPageSize` is a native stub. Next: stub LWJGL's `Library`/`MemoryUtil` natives
  (or force-redirect `Library.loadSystem` to a no-op) so `Struct.<clinit>` and the Vulkan struct classes initialise.

## Iteration 13 (Phase 1): LWJGL natives, Vulkan bootstrap, DFU TypeToken; `Minecraft.<init>` reached
- **Shim registration:** new shims must also be listed in `spike/src/plugin/resources/webshim-classes.txt` (fully qualified `web.shim.*` names), otherwise they are silently ignored.
- `org.lwjgl.system.Library.loadSystem` (both overloads) is a no-op; `MemoryUtil.ngetPageSize/ngetCacheLineSize` return 65536/64. This only moved the failure to `MemoryAccessJNI.malloc`: LWJGL structs need real native memory.
- Rather than emulate native memory, `VulkanFeatureSets.bootstrap` is a no-op (the WebGPU backend replaces Vulkan). `ClientBootstrap.bootstrap` passes.
- Guava `TypeCapture.capture` (DFU's `new TypeToken<...>(){}`) needs generic-superclass reflection; force-redirected to return the anonymous class itself as the Type. Argument parsing passes. Caveat: DFU `isSubtypeOf` checks on these tokens may behave differently; revisit if DataFixer rewrites misbehave.
- **Now:** `Main.main` -> `new Minecraft` -> `DownloadQueue` -> `JsonEventLog.open` -> `FileChannel.open` throws (not implemented). The run also ends with a Node-level crash after the report (deep `Fiber.push`/`Arrays.copyOf` recursion, unexamined).
  Next: implement `FileChannel.open` over the virtual filesystem (or stub the event log), then continue through `Minecraft.<init>` toward window creation.

## Iteration 14 (Phase 1): event log, Gson TypeToken, SdlDebug; at SDL init
- `net.minecraft.util.eventlog.JsonEventLog` is shimmed (`open` returns a log with no channel; `write`/`close` are no-ops). It is diagnostic only. `Minecraft.<init>` passes `DownloadQueue`.
- Gson `TypeToken.getTypeTokenTypeArgument` has the same generic-superclass problem as Guava's. `web.shim.com_google_gson_reflect_TypeToken` maps `Options$1` to `List<String>` and falls back to the anonymous class for unknown tokens (add entries as they show up). `Options.<clinit>` and `new Options` pass.
- `SdlDebug.init` is a no-op (SDL log callback needs native function pointers).
- **Now:** `RenderSystem.initBackendSystem` -> `SDLInit.SDL_SetAppMetadataProperty` -> `MemoryStack.create` -> `MemoryUtil.<clinit>` -> `MemoryAccessJNI.malloc` (native). The whole SDL window/input layer
  goes through LWJGL native memory (`MemoryStack`, `MemoryUtil`, buffers, struct accessors). Decision needed: (a) emulate LWJGL memory over a wasm-heap/`ByteBuffer` backend, or (b) force-redirect the `RenderSystem`
  window/input entry points (`initBackendSystem`, `GLFW/SDL` window creation, event polling) to a JS-backed `Window` shim. (b) matches the WebGPU plan and is the smaller change; (a) is needed anywhere game code allocates `MemoryStack` buffers.

## Iteration 15 (Phase 1/2): window and input redirected to a JS-backed shim (option b)
- **Decision:** not emulating LWJGL native memory. The SDL window/input layer is replaced at two levels:
  - *Leaf SDL calls* (`SDLVideo`, `SDLMouse`, `SDLKeyboard`, `SDLClipboard`, `SDLTimer`, `SDLMisc`, `SDLError`, `SDLInit`, `SDLHints`, `SDLPlatform`) are force-redirected to `web.shim.org_lwjgl_sdl_*`, which call `web.shim.WebHost` (JSBody bridge to `globalThis.mcwebHost`).
  - *Struct-carrying game methods* are overridden whole: `RenderSystem.initBackendSystem` (returns a `performance.now` clock), `Window.createWindow/getActiveVideoMode/isExclusiveFullscreen/apply*Fullscreen*/setIcon/getPlatform`, `Monitor.tryCreate`, `TextInputManager.applyTextInputArea`, `InputConstants.isKeyDown`, and `SDLEventHandler.pollEvents/pumpEvents/flushInputEvents`.
- **Events:** `harness/web-host.js` turns DOM events into an SDL-numbered queue (types, scancodes, keycodes, `SDL_Keymod`, button ids). `SDLEventHandler` is replaced by a dispatcher that calls the same `KeyboardHandler`/`MouseHandler`/`Window` handlers the SDL path did, through `Minecraft.execute`.
- **MemoryStack:** `stackPush` returns null, `close` is a no-op, `mallocInt/mallocFloat` return heap buffers. Enough for the scratch buffers in the window/input code; any other `MemoryStack` user (byte buffers for textures, structs) still needs a real answer in Phase 3/5.
- **Access bridges (new build feature):** shim code cannot name private game members. A native stub in `web.shim.access.<Owner_with_underscores>` is rewritten at build time into the real call (`foo(Owner self, ...)` becomes `self.foo(...)`, `static_foo(...)` a static call; private targets use invokespecial). Used for `Window.onResize/onFramebufferResize/onMove/onFocus/onIconified/onQuitRequested/requestClose/updateFullscreenState`.
- **Web behaviour choices:** the canvas fills the viewport (requested window sizes are ignored in a page); fullscreen is always the browser's; exclusive display modes do not exist; window icon is skipped; IME composition rectangle is skipped; drag-and-drop file events are not delivered yet; clipboard reads return a cached copy (browser reads are async).
- Not yet done: key/pointer behaviour has not been exercised (no renderer, so no screen to drive).
- **Result (builds 46-47):** both builds succeed and all redirects resolve. `MonitorManager` needed `SDLVideo.SDL_GetDisplays` (one display, id 1) and `SDLStdinc.SDL_free` (no-op). `Minecraft.<init>` now passes monitor setup and fails at `GlBackend.loadLibrary` -> `GL.<clinit>` ("no OpenGL context management API"): backend selection/creation, i.e. the Phase 3 WebGPU seam. The Node-level `Fiber.push` recursion after the crash report is still unexamined.

## Iteration 16 (Phase 1/3): placeholder WebGPU backend; `new Window` passes
- `PreferredGraphicsApi.getBackendsToTry` is force-redirected to return only `web.shim.WebGpuBackend`; `VulkanBackend.checkBackendAvailable` returns null. `WebGpuBackend` no-ops `loadLibrary`/`unloadLibrary` and returns `WebGpuDevice` from `createDevice`.
- `WebGpuDevice` (Phase 3 stub): real `DeviceInfo`/limits/features and working samplers; `createBuffer` returns `WebGpuBuffer` (CPU `ByteBuffer`, `map` returns a view; no GPU mirroring yet). Surface, texture, texture view, pipeline, command encoder and query pool throw `UnsupportedOperationException`.
- `RenderSystem.initRenderer` (`SamplerCache`, `DynamicGpuData`) and `new Window` now complete; the crash report lists "Graphics Backend: WebGPU". Builds 48-49 (7-9 min).
- **Now:** `Minecraft.<init>` line 575 -> `GpuDevice.createSurface(window, vsync)` throws. Next: a `GpuSurface` over the canvas (acquire/present against the WebGPU context, even if it initially only clears), then the texture/encoder seam. The post-crash `Fiber.push` recursion is still unexamined.

## Iteration 17 (Phase 3): `GpuSurface` over the canvas
- `WebGpuSurface` (configure/acquire/present state machine; FIFO only) calls `mcwebHost.surfaceConfigure/Acquire/Present`; in a page the host configures the canvas's WebGPU context (device requested in `index.html`) and clears on present. Headless (node) it is a no-op. `blitFromTexture` still throws until textures/encoder exist.
- `createSurface` passes; build 50 (7 min). `Minecraft.<init>` now reaches `TextureManager.<init>` (line 615) and fails at `MissingTextureAtlasSprite.generateMissingImage` -> `NativeImage.<init>` -> `MemoryUtil.nmemAlloc` -> `MemoryAccessJNI.malloc` (native).
- **Next:** `NativeImage` needs a pixel store without LWJGL native memory: shim `NativeImage` (or `MemoryUtil.nmemAlloc/nmemFree` and the `getInt/putInt` accessors it uses) over a heap `ByteBuffer`, then continue to textures/encoder. The post-crash `Fiber.push` recursion is still unexamined.

## Iteration 18 (Phase 3): emulated native memory; `NativeImage` allocates
- `web.shim.NativeHeap` is a handle-table address space (`(blockId << 32) | offset` over Java byte arrays; 0 stays null). `org_lwjgl_system_MemoryUtil` force-redirects the ~25 methods the game uses
  (nmemAlloc/Calloc/Free, memAlloc/Calloc/Realloc/Free, memAddress, memByteBuffer/IntBuffer/Slice, memCopy/Set, get/put accessors, memASCII). Not covered: `getAllocator`, `memByteBuffer(IntBuffer)` (throws).
- Build 51 (9m43s). `MissingTextureAtlasSprite.generateMissingImage` and `NativeImage.<init>` pass.
- **Now:** `TextureManager.<init>` -> `DynamicTexture.<init>` -> `WebGpuDevice.createTexture` ("not implemented yet"). Next: textures, texture views, command encoder (buffer/texture copies, clear, render pass), then pipelines.
  `STBImage` decode (PNG) and the post-crash `Fiber.push` recursion are still pending.

## Iteration 19 (Phase 3): backend restructure, textures, encoder; `Minecraft.<init>` reaches `ByteBufferBuilder`
- `WebGpuDevice`/`WebGpuSurface` now implement the game's `GpuDeviceBackend`/`GpuSurfaceBackend`; `WebGpuBackend.createDevice` wraps them in `FrontendGpuDevice`, which supplies validation, NativeImage uploads and uniform-name resolution.
- New: `WebGpuTexture` (per-mip byte arrays, layers back to back), `WebGpuTextureView`, `WebGpuCommandEncoder` (eager CPU copies and clears for buffer/texture ops; 8-bit UNORM, float32 colour and D32/D16 depth clears only), `WebGpuRenderPass` (applies load-op clears, drops draws), `WebGpuTransientMemory`. `blitFromTexture` is a no-op; `compilePipeline` and timestamp queries still throw.
- `FrontendGpuDevice.<init>` builds a `PipelineBuilder` -> `GlslCompiler`; its shaderc callback and include-error structs are stubbed (`ShadercIncludeResultRelease.create` returns null, `CachedIncludeSource.createError` returns a null-pointer instance). Real shader translation replaces this later.
- Other stubs: `Library.createDeviceTracker`/`Library.init` (no OpenAL; `SoundEngine.loadLibrary` catches the failure), `DebugMemoryUntracker.untrack` (no-op), `Minecraft.userProperties` (offline defaults; the real one joins a future whose executor cannot run while the main thread blocks), `MemoryStack.malloc/calloc` (heap buffers).
- New shim classes must be listed in `src/plugin/resources/webshim-classes.txt` by hand, or the override is silently ignored.
- Builds 52-60. `Minecraft.<init>` went from `TextureManager` (line 615) to `GameRenderer` (685) and is now in `SectionBufferBuilderPack` -> `ByteBufferBuilder.<clinit>`.
- **Now:** `MemoryUtil.getAllocator` was overridden with the no-arg signature, but the game calls `getAllocator(boolean)`, so the override did not apply and `MemoryUtil.<clinit>` ran (JNI). Next: override `getAllocator(boolean)`; the `NativeHeap`-backed allocator and `NativeHeap.realloc` are already written. Expect more native stubs after it in `GameRenderer` / resource reload (`STBImage` decode, fonts).
- Still pending: shader translation (GLSL to WGSL) and `compilePipeline`, GPUTexture/GPUBuffer mirroring, real render passes and the surface blit, and the post-crash `Fiber.push` recursion.

## Iteration 20 (Phase 3): `getAllocator(boolean)` override; `Minecraft.<init>` reaches `loadCriticalShaders`
- Added `override_getAllocator(boolean)` to the `MemoryUtil` shim (the game calls the boolean overload; the no-arg one was never hit). `MemoryUtil.<clinit>` no longer runs. Build 61 (9m15s).
- `Minecraft.<init>` passes `GameRenderer` (line 685) and `SectionBufferBuilderPack`, and now fails at line 735: `loadCriticalShaders` -> `GameRenderer.preloadUiShader` -> `RenderSystem.getCompiledPipeline` -> `IllegalStateException: Failed to find or load pipeline minecraft:pipeline/gui`. `WebGpuDevice.compilePipeline` still throws, and `GlslCompiler`/shaderc is stubbed.
- Next: real pipeline compilation. Minimum: `compilePipeline` returning a placeholder `CompiledRenderPipeline` (valid flag, no GPU work) to keep `Minecraft.<init>` moving; then GLSL to WGSL translation.
- Noise: `/assets/.mcassetsroot` missing from classpath (assets come from the local folder, Phase 2); authlib `XMLHttpRequest is not defined` under node (offline anyway); `SystemReport` `UnsupportedOperationException`s (management beans).
- Still pending: `STBImage` decode, the post-crash `Fiber.push` recursion, GPU mirroring, real render passes.
