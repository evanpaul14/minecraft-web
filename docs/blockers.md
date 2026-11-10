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

## Iteration 20 (Phase 3): `getAllocator(boolean)` override; placeholder pipeline
- Added `override_getAllocator(boolean)` to the `MemoryUtil` shim (the game calls the boolean overload). `MemoryUtil.<clinit>` no longer runs. Build 61.
- `WebGpuDevice.compilePipeline` returns a `WebGpuRenderPipeline` that records the `CreateInfo` and does no GPU work (build 62).
- `Minecraft.<init>` then failed at `loadCriticalShaders` with the shader source missing, not at `compilePipeline`: see iteration 21.

## Iteration 21 (Phase 2/3): vanilla pack from the jar index; shader translation (GLSL to WGSL)
**Resources.** The vanilla pack (`FixedPathPackResources`) finds the jar through NIO paths via `.mcassetsroot`, which a page cannot provide, so it was empty.
- `JarPack` serves the pack with id `vanilla` from `globalThis.mcwebResourceIndex()` (newline-joined list of every file in the jar; the node harness walks `build/jar-extract`) and `mcwebResource(path)`. Other packs keep their own code.
- **Redirects are matched at call sites by the owner named in the invoke instruction.** `FallbackResourceManager` calls `PackResources.getResource` through the interface, so a shim on `FixedPathPackResources` alone is never hit. The shim is therefore on `net.minecraft.server.packs.PackResources` (interface) and also `FixedPathPackResources` (direct callers such as `VanillaPackResources`). Shim code itself is not rewritten, so it may call the original method for non-vanilla packs.
- Also needed: `getNamespaces` (the manager only asks a pack for namespaces it reports; it was empty).
- Not done: built-in alternative packs (programmer art, ...) need their own roots in the index; today they fall back to the original, empty implementation.

**Shader translation (item 2).** `tools/shaderxlat` is a Rust crate on upstream `naga` 30.0.1 (`glsl-in`, `wgsl-in`, `wgsl-out`), built to `harness/shaderxlat.wasm` (`tools/shaderxlat/build.sh`, 1.9 MB).
- `GlslCompiler.compileToSpv` is overridden: includes are expanded in Java (`#include <ns:file>`, text kept in `ShaderIncludes` since `CachedIncludeSource` was a native struct), defines are passed through, and the Rust module returns WGSL plus the stage interface. `WebSpvModule` carries both in place of SPIR-V (`spv()` is empty) and implements the `Reflection` the frontend wants (spvc constants: uniform buffer = 1, sampled image = 7; base types int 7, uint 8, float 13, struct 15; decoration 14 = Flat; Component 31 must be absent).
- naga's GLSL frontend needs `#version 450` and explicit bindings, has no combined `sampler2D`, no texel buffers and no `gl_PointSize`. `rewrite.rs` is a token-level rewrite: `sampler2D X` becomes `texture2D X_t` + `sampler X_s` everywhere (globals, parameters of the four helper functions, call sites of `texture`/`textureLod`/`textureProj`/`textureGrad` vs `texelFetch`/`textureSize`); `isamplerBuffer CloudFaces` becomes a read-only storage buffer plus a `CloudFaces_fetch` helper; `gl_VertexIndex`/`gl_InstanceIndex` are cast to `int`; vertex-stage `texture` becomes `textureLod(.., 0.0)` (WGSL forbids implicit derivatives there); `gl_PointSize` assignments are dropped; `T[] x = T[](..)` gets its size from the initialiser; `layout(std140) uniform` blocks get `binding = N` in textual order.
- Reflection only lists resources the entry point actually uses (naga global-use info); the frontend rejects descriptors the pipeline did not declare.
- **Binding scheme:** the frontend assigns each descriptor a binding `b` (via the `Descriptor.binding(int)` setter). `WebSpvModule.wgsl()` rewrites the WGSL so a descriptor at `b` is `@group(0) @binding(2b)`, and the sampler paired with a texture is `2b+1`. The real `GPUBindGroupLayout` must use the same numbers.
- **Coverage:** 69 of 72 core/post shaders translate with no defines, and every emitted WGSL parses and validates again in naga's WGSL frontend. The other three need defines the pipeline supplies (`OIT_COEFF_COUNT`, `OIT_WAVELET_RANK`, `PORTAL_LAYERS`); `end_portal` and `oit_depth_bounds_cull` pass when given them. **Known gap:** the OIT (order-independent transparency) variants are not usable yet: dual outputs on one location (`BindingCollision`) and further undefined symbols. OIT is an optional transparency mode.
- Not verified: Tint (the browser's WGSL compiler) is stricter than naga (uniformity analysis, etc.). Compile a few of these with `device.createShaderModule` in Chrome before building real pipelines.
- `node tools/shaderxlat/sweep.cjs <jar-extract>/assets/minecraft/shaders [DEFINE[=VALUE]..]` runs the whole set through the wasm.
- Toolchain: Homebrew's rustc has no wasm32 std, and the official std rejects it (version string differs by the "(Homebrew)" suffix). `build/rust-sysroot` is the official rustc 1.99.1 + std for aarch64-apple-darwin and wasm32-unknown-unknown, unpacked from static.rust-lang.org/dist (sha256 checked); `build.sh` points `RUSTC` at it. Rebuild it the same way if `build/` is wiped.
- Build 63-65 (9-11 min each). Result: the critical shaders (`gui`, etc.) now compile through `compilePipeline`; `Minecraft.<init>` moved from line 735 to 748.

## Iteration 22 (Phase 3): PNG decode, `memRealloc` position, query pool
- `memRealloc` reset the position to 0, so any resource over 8 KB (`TextureUtil.readResource` grows its buffer) was overwritten from the start: "Bad PNG Signature" on `mojangstudios.png`. It now keeps the position (clamped), as LWJGL does.
- `org.lwjgl.stb.STBImage.stbi_load_from_memory` is replaced by `PngDecoder` (all colour types and bit depths, tRNS; interlaced PNG is rejected). Checked against `ImageIO` on all 3,964 PNGs in the game's assets: every size matches, every colour image matches pixel for pixel (grey images only have alpha compared, ImageIO colour-manages grey). `STBImageResize` and `STBImageWrite` are still native stubs.
- `createTimestampQueryPool` returns a pool whose values are all empty.

## Iteration 23 (Phase 2/3): `Minecraft.<init>` completes; resource reload runs; the game loop ticks at 60 fps
- **TeaVM bug: absolute `ByteBuffer.getLong(int)` / `getDouble(int)` (and, by the same code, `putLong(int,..)` / `putDouble(int,..)`) advance the buffer position by 8.** 1/2/4-byte accessors are fine. `PngInfo.validateHeader` reads `getLong(0)`, so `stbi_load_from_memory` saw position 8 and the decode failed ("not a PNG file"). Fixed in the `java_nio_ByteBuffer` shim (save/restore position). Found with `web.probe.BufProbe`.
- **Probe builds are quick** (`gradle generateWasmGC --offline -Pprobe=web.probe.<Class>`, 3-15 s, then `MCWEB_BUILD_DIR=probe node harness/run-node.cjs`). Use them to test single JDK/LWJGL behaviours instead of waiting for the 8-11 min full build. `PngProbe` reproduces the logo load; `BufProbe` the ByteBuffer positions.
- `RENDERPEARL_DEPTH_IS_ZERO_TO_ONE` is now always defined for shaders (the real `GlslCompiler.createBaseShaderOptions` defines it for 0..1 depth backends; WebGPU is one). `RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE` and `..._INSTANCE_INDEX_INCLUDES_BASE_INSTANCE` follow device hints this device does not set.
- `rewrite.rs` folds `const int N = expr;` (integers, `+ - * /`, parentheses, earlier consts, numeric defines) so `T arr[N]` works; naga cannot size an array from a local const. With that, **every pipeline the game precompiles compiles: 0 failures** (earlier the 32 `oit_*` pipelines failed).
- **ICU4J data** (time zones, bidi tables, ...) are classpath resources of `icu4j-78.3.jar` (62 MB unpacked). Without them the resource reload threw (`UBiDiProps` assertion, `ZoneMeta` NPE through `LocalTime` item properties, which also broke item models). The node harness serves them from `build/lib-extract` (`unzip icu4j.jar 'com/ibm/icu/*' -x '*.class' -d build/lib-extract`) after the game jar. Real delivery (bundling ICU data for the page) is Phase 2 work; trimming the data set is possible later.
- Node needs a bigger heap: the first run died with "Ineffective mark-compacts"; use `node --max-old-space-size=6144` (machine has 8 GB).
- **Result:** `Minecraft.<init>` returns and `Minecraft.run` ticks at ~60 frames per second. All 22 reload listeners finish (progress 1.0), the loading overlay is gone, and **the current screen is `AccessibilityOnboardingScreen`**, the first-launch screen (the empty `/game` dir has no `options.txt`). It stays there at 60 fps; nothing is visible because render passes drop their draws and textures are CPU-only. Found with `MCWEB_DIAG=1` (state trace every 600 frames from `web.shim.ReloadDiagnostics`) and `MCWEB_HOST_STATS=1` (host call counts every 5 s).
- Diagnostics shims kept: `PreparableReloadListener.reload` and `SimpleReloadInstance.of` redirects feed `ReloadDiagnostics` (which listener is still running); they only record. A `Minecraft.setScreenAndShow` redirect did not fire and was removed.
- Harmless noise still logged: `.mcassetsroot` missing, user properties / Realms flags (no network), Narrator (no text2speech), SoundSystem (no OpenAL), WIREFRAME pipelines (device feature off), `SystemReport` (management beans).
- Tooling note: `MCWEB_PAUSE_MS` (stack dump from a worker) does not fire while the main thread is inside optimised wasm, even with `--liftoff-only`. Use `MCWEB_HOST_STATS` and probe builds instead.

## Iteration 24 (Phase 3): real buffers, pipelines and render passes (build 73; compiles, NOT yet seen in a browser)
- **Host side (`web-host.js`)** now has handle tables for buffers, samplers, pipelines and a render-pass encoder. Java keeps the bytes; the GPU copy is a mirror.
  - Buffers: `WebGpuBuffer.sync()` creates the `GPUBuffer` on first use and uploads only the dirty range (extended by `map(write)`, `writeToBuffer`, `copyToBuffer`). Transient-memory buffers are one-frame: their GPU side is destroyed in `WebGpuSurface.present` (`WebGpuBuffer.endFrame`).
  - Textures: render targets (`USAGE_RENDER_ATTACHMENT`) are GPU-only (`gpuOwned()`): clears, `writeToTexture`, `copyBufferToTexture` and `copyTextureToTexture` go straight to the host. Other textures keep CPU bytes as source and push each modified region with `queue.writeTexture` (`uploadRegion`); creation uploads everything. Readback (`copyTextureToBuffer`) still reads the CPU bytes, so it is stale for render targets.
  - Pipelines: `WebGpuRenderPipeline` serialises the `CreateInfo` to JSON (WGSL for both stages, uniforms, vertex layouts, blend, depth, cull, topology, colour masks). The host builds the bind group layout (uniform at index b: WGSL binding 2b, sampler 2b+1, both stages) and the `GPURenderPipeline` lazily per (depth format, colour formats), because the create info does not carry attachment formats. Shader modules log Tint errors via `getCompilationInfo` as `[wgsl]`.
  - Render pass: `createRenderPass` builds a JSON spec (attachments, clear values, render area); `submitRenderPass` ends the pass and submits. `setUniform` syncs the buffer/texture then records the binding; the host builds the bind group at draw time. Scissor/viewport convert the GL bottom-left origin to WebGPU top-left.
- **Draw argument order** (from `GlRenderPass`/`GlCommandEncoder` bytecode): `drawIndexed(count, instances, firstIndex, baseVertex, firstInstance)`, `draw(count, instances, first, firstInstance)`. The earlier stub names were wrong.
- **Assumptions to check in the browser:** (1) the int passed to `setUniform` equals the index in `CreateInfo.uniforms` (and so equals the descriptor binding `PipelineBuilder` assigns); (2) the output is not Y-flipped (Vulkan-style clip space); (3) textures bound as `sampler2D` are all filterable float (depth and `r32float` textures would fail layout validation); (4) one-pass hazard: a buffer region rewritten after being bound but before the pass is submitted shows the later data.
- **Not supported yet:** multi/indirect draws, push constants (logged if a pipeline asks), triangle fans, texel buffers beyond a read-only storage binding, region clears of render targets (clears the whole mip), timestamp queries.
- **Verify:** `node harness/serve.cjs 8099`, open `http://localhost:8099/` in Chrome (WebGPU), watch the console for `[gpu]` and `[wgsl]` lines. Port 8080 was taken by another process on this machine.

## Iteration 25 (Phase 3): first browser run; the onboarding screen draws in Chrome (builds 78-80)
- **Driver (no Chrome extension):** `node spike/tools/cdp-run.cjs <secs> <out-prefix>` launches headless Chrome (WebGPU, Metal), loads `http://localhost:8099/harness/index.html` (not `/`: relative script URLs 404 there), collects console and exceptions into `<prefix>.log`, saves `<prefix>.png`, then pauses the debugger and appends the main-thread stack as `PAUSED STACK` (works on wasm-gc frames; this is how both hangs below were found). Take the screenshot before pausing.
- **The game loop never yielded to the browser.** `Minecraft.run` renders in a tight loop, so the page could not paint or answer CDP. `WebGpuSurface.present()` now ends with `Thread.sleep(1)` (a fiber suspension backed by setTimeout).
- **Cooperative threads can starve the render fiber.** `SoundEngineExecutor.run` spun in `managedBlock` (park returns at once) and delayed everything (DataFixer init 0 ms -> 18-33 s). Shim `net_minecraft_client_sounds_SoundEngineExecutor.override_run` returns at once. **Shim classes must also be listed in `src/plugin/resources/webshim-classes.txt`** or they are silently ignored (cost one 7-minute build). DataFixer init still takes ~18 s: other threads (background executors) probably still compete; check with the paused stack.
- **Host fixes (web-host.js, no rebuild needed):** uniform buffers are allocated and bound in multiples of 16 bytes (WGSL pads the struct: 12 -> 16, 140 -> 144); `samplerCube` bindings (detected as `texture_cube` in the WGSL) use `viewDimension: 'cube'` in the layout and a 6-layer cube view. After these, no `[gpu]`/`[wgsl]`/validation warnings. Counters: `[gpu] stats` every 120 frames (frames, blits, passes, draws, dropped).
- **Result:** the `AccessibilityOnboardingScreen` renders: logo, text, layout. About 12 passes and 160 draws per frame, 0 dropped.
- **Visible bugs:** (1) the panorama background is flat grey (cube draw produces nothing or the blur chain loses it); (2) button backgrounds and icon sprites from the GUI atlas show as garbage/wrong sprites (atlas texture regions, probably sprite upload or UV/atlas copy order); (3) the screen looks stretched in the harness page layout only (canvas CSS), not checked.

## Iteration 26 (Phase 3): both visible bugs resolved (host-side only, no rebuild)
- **Panorama is not a bug.** All six `textures/gui/title/background/panorama_N.png` (and the overlay) in the 26.3 jar are 1x1 solid-colour PNGs, so the flat grey-blue background is the correct output.
- **Garbage sprites = render targets were vertically mirrored relative to GL.** The atlas dump showed the whole GUI atlas upside down and bottom-aligned. The game's matrices and UVs assume GL/Vulkan render-target memory order (row 0 = clip y -1); WebGPU puts row 0 at clip y +1. The sprites are drawn into the atlas by `animate_sprite_*` passes, so they landed mirrored while the UVs expected GL layout. Fix, all in `web-host.js`:
  - `flipVertexY` rewrites every vertex WGSL entry point (wrapper `fn main_orig` + `@vertex fn main` that negates the position `y`); done in JS so the shader translator does not need a rebuild.
  - Viewport and scissor now use the API's y directly (the Vulkan backend passes it through unchanged); the old `h - y - h` conversion is gone.
  - `frontFace` is `cw` (the y negation flips winding); the surface blit samples `uv.y = (clipY + 1) / 2` (render targets are in GL memory order now, so the blit flips).
  - Result: buttons, icons and the logo draw correctly. Assumption 2 of iteration 24 (output not Y-flipped) was wrong; assumption 3 and the one-pass hazard did not show up (a temporary overlap detector for buffer ranges rewritten inside a pass found nothing).
- **Debug tooling (cdp-run.cjs):** `DUMP=<label regex> [DUMP_MIP=n]` reads back rgba8 textures to `<prefix>-tex<id>-...png` (labels are mostly empty, so use `^` and delete the many 16x16 sprite dumps; the GUI atlas is the 1024x1024 one). `EVAL=<js>` evaluates an expression in the page and logs the result.
- Still open: canvas looks stretched in the harness page layout (CSS, not checked); the other items listed under "Next".


### Iteration 27: depth-texture sampling (host side)
`pipeCreate` now builds the bind group layout per mask of depth-format bindings (`layoutFor`); `pipeInstance` is keyed by that mask too.
At `passReady`, bindings whose texture format contains "depth" get an `unfilterable-float` texture entry, a `non-filtering` sampler (shared nearest sampler),
and the pipeline is re-instanced and re-set if the mask changed. Onboarding screen unchanged (no regression); not yet exercised by a real depth-sampling shader
(needs in-world / post-effect frames). Depth-stencil formats would additionally need `aspect: 'depth-only'` views.

### Iteration 28: multi/indirect draws
`WebGpuDevice` reports all `DeviceFeatures` false (incl. multiDrawDirect*/indirect), and `FrontendRenderPass` throws or falls back before reaching the backend,
so these paths are unreachable. The `WebGpuRenderPass` stubs now throw instead of silently counting (takes effect on the next full Java build; not rebuilt).

### Iteration 29: STBImageResize / STBImageWrite / upcall registry
New shims: `org_lwjgl_stb_STBImageResize` (box filter down, bilinear up, interleaved u8), `org_lwjgl_stb_STBImageWrite` (PNG via stored-deflate, own CRC/Adler, delivered
through the callback), `org_lwjgl_system_Upcalls` (callback "addresses" are keys into a registry, so `STBIWriteCallback` constructs without native closures).
Build OK (5m25s); run reaches the Mojang loading screen and then resource reload (sounds: "audio is not available on the web yet" -> sound system disabled).
The new natives are not yet exercised at runtime (no screenshot/resize path hit); the loading screen is shown at the 70 s screenshot because the DataFixer init takes ~18 s.

### Iteration 30: DataFixer startup is CPU-bound, not starvation; shim list fix
- Paused stack at 10 s: main thread inside `BlockStateBase.initCache` / voxel-shape merges (real work in unoptimised, fiber-instrumented wasm), not a starved fiber. DataFixer's 18 s is the same kind of cost.
- `optimization = BALANCED` made it slower (31.5 s vs 18 s); `NONE` kept. (`SIMPLE` does not exist: levels are NONE/BALANCED/AGGRESSIVE.) AGGRESSIVE untried (build-time/OOM risk).
- Iteration 29's three shims were not in `webshim-classes.txt`, so they were ignored until now; added. TeaVM lacks `ByteArrayOutputStream.writeBytes`; STBImageWrite uses `write(b,0,len)`.
- Remaining idea for startup: avoid fiber instrumentation on hot pure-compute paths, or defer DataFixer optimisation.

### Iteration 31 (Phase 3 exit): title screen renders
- A plain longer run is enough: no rebuild. At ~150 s the onboarding screen is up (startup CPU-bound, DataFixer ~18 s); clicking Continue reaches the title screen (logo, splash, Singleplayer/Multiplayer/Realms, icons, version text). 3300+ frames, 0 dropped draws, no gpu/wgsl warnings. Panorama is flat because the assets are 1x1.
- `cdp-run.cjs` gained `CLICK="x,y;x,y"` and `CLICK_WAIT=<secs>` (CDP mouse events at page coords, then screenshot). Example: `CLICK="631,378" node tools/cdp-run.cjs 150 build/click`.
- Open: `UnsupportedOperationException` on "Failed to get system info for Memory (heap)" (warning only).
- Next: Phase 4 (click Singleplayer, create a world).

### Iteration 32 (Phase 4 start): Singleplayer hangs on "Preparing for world creation..."
- `CLICK="631,378;631,191"` (Continue, then Singleplayer) shows `GenericMessageScreen` ("Preparing for world creation...") and it never leaves it (checked for 350 s). The main thread is healthy (render loop, ~100 fps, 0 dropped draws; the paused stack is `Minecraft.runTick -> renderFrame -> FramerateLimiter`), and the resource reload is done (`reload.done=true`). So the world-creation preparation future (WorldLoader / datapack + registry load, started by `CreateWorldScreen.openFresh`) never completes, and no exception is logged.
- Suspect: inline executors (`ForkJoinPool`/`ThreadPoolExecutor` shims run tasks inline) plus a `join()`/`managedBlock`-style wait inside a task, or a continuation that needs an executor/tick task that is never queued. Not yet confirmed.
- The Continue click logs `ReportedException: mouseClicked event handler` ("Error executing task on Client"); non-fatal, cause not shown (wasm stack traces are `FakeClass.fakeMethod`).
- Tooling: `cdp-run.cjs` gained `PRE=<js>` (runs before page scripts), e.g. `PRE='globalThis.mcwebDiagnostics=1'` makes `ReloadDiagnostics` print `[diag]` (current screen, reload state) every 600 frames.
- No JDK 25 on this machine (javap fails on class version 69), so bytecode reading needs a JDK 25 install or a decompiler. Next: install JDK 25 and read `CreateWorldScreen.openFresh`/`WorldLoader.load`, or add probe logging in a shim and rebuild (about 6 min).

### Iteration 33 (Phase 4): world creation gets through to "Loading terrain..."
Found with `PAUSE_EXC=1 [EXC_MAX=n]` in `cdp-run.cjs` (pauses on every thrown exception after the last click, logs the top frames, resumes; known noisy ones are filtered). Each fix was one failure further down the Singleplayer -> Create New World path:
- `Module.getLayer()` returned null, so `JvmProfiler.<clinit>` NPE'd inside `Commands.<init>`, failing the WorldLoader future (the silent "Preparing for world creation..." hang). Now returns an empty `ModuleLayer`.
- `FileChannel.open` (DirectoryLock `session.lock`) threw. New `java.nio.channels.MemoryFileChannel`: in-memory contents per absolute path, locks always succeed, `map` unsupported. Not persistent; a real virtual filesystem (OPFS/IndexedDB) is still Phase 2 work, and region files will go through this too.
- `GZIPOutputStream.flush()` (level.dat) hit jzlib Z_BUF_ERROR (-5) when nothing was pending; stubbed to a no-op (`webshim-stubs.txt`).
- `MinecraftServer.initializeKeyPair` -> `Crypt.<clinit>` (Crypt is stubbed to throw) killed the integrated server thread; stubbed to a no-op (the in-memory connection never uses the key pair).
- Result: the integrated server starts and the client shows "Loading terrain...".
- Still throwing but non-fatal so far: `Files.delete`/`deleteIfExists` (DefaultFileSystemProvider), `Files.getFileStore` (low disk space check), `MessageDigest.clone` probe in Guava, `Class.getDeclaredConstructor` in Gson java.time adapters.
- Build setup: JDK 25 is at `/opt/homebrew/opt/openjdk@25` (not the default java_home); build with `JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home gradle generateWasmGC` (3.5-4 min).

### Iteration 34 (Phase 4): server fiber starves the render loop; click regression under investigation
- With the integrated server running, its fiber spins in `MinecraftServer.waitUntilNextTick -> BlockableEventLoop.managedBlock` because `LockSupport.park` returns at once; the render fiber starves (screenshot times out, paused stack is the server's `runDistanceUpdates`). Same family as the SoundEngineExecutor starvation in iteration 25.
- Fix tried: `LockSupport.park*` -> `Thread.sleep(1)` (variants saved only in the session scratchpad; reverted in the tree). Not verified, because from that build on the UI no longer reacted to clicks (see below), so the world-creation path could not be driven.
- **Regression (unexplained):** builds 89-91 (91 = same Java source as build 88, whose runs clicked through Continue -> Singleplayer -> Create New World) ignore clicks: the onboarding screen stays up. The host does receive and queue the events (`mcwebHost.push` log: 526 focus, 524 enter, 1024 move, 1025 down, 1026 up) and the queue drains, mouse position is inside the Continue button, no exception is thrown. Ruled out: `park` change (reverted, still broken), focus event timing (host now pushes 526 if `document.hasFocus()`), leftover Chrome processes on :9333, click x (631 and 640 both fail). Not yet checked: whether the game thinks the window is active, GUI/window size vs canvas size (the page document is ~40000 px tall because the log grows; canvas is 1254 px wide), machine load (load average ~3.8).
- Next: add a diag line (window active flag, window/framebuffer size, mouse x/y in GUI units) to `ReloadDiagnostics`; then retry the `park` yield fix only for non-main fibers.
- Tooling: `PAUSE_EXC`, `EXC_MAX`, `PRE`, `CLICK`, `CLICK_WAIT` options in `cdp-run.cjs`; `EVAL` can read `mcwebHost` (queue, mouse position).

## Iteration 35: click regression solved; starvation fix works
- Click "regression" was two bugs: (1) the default headless viewport is 577 px tall, so the 60vh canvas is 346 px and clicks at y=378 landed below it; use `VP=1280,720` in `cdp-run.cjs` (Continue 640,463; Singleplayer 640,213; Create New World 560,463). (2) The host never pushed an initial window-size event, so the game window stayed 854x480 and mouse positions were scaled by 1254/854; the host now pushes both size events on the first ResizeObserver callback.
- `LockSupport.park*` now sleeps 1 ms on non-main fibers; the render loop stays alive during terrain generation (screenshot works, progress bar shown on "Loading terrain...").
- Next: run longer (>5 min after the Create click) to see whether spawn preparation finishes and the world renders.

## Iteration 36: root cause of the stall at "Loading terrain"
- The server finished loading all 529 spawn chunks; the Create New World click handler then threw `NoSuchMethodException` from netty's `ReflectiveChannelFactory` (`Class.getConstructor` is unavailable in the WasmGC build for `LocalServerChannel`). Fix: `web.shim.io_netty_bootstrap_AbstractBootstrap.override_channel` builds the two local channels directly. (Superseded: iteration 37 replaces the whole Netty local connection.)
- Also stubbed `LevelLoadingScreen.extractChunksForRendering` (quadratic `GuiRenderState.hasIntersection` hogged the CPU); `ReloadDiagnostics` now prints server chunk counts; `cdp-run.cjs` gained `VP`, `SAMPLE`, `EXC_ALL`, `EXC_DEPTH`.
- Disk-full incident: every `cdp-run.cjs` run left a 100+ MB Chrome profile in `$TMPDIR` (78 of them, 12 GB). The driver now sweeps stale `mcweb-*` profiles at start and removes its own on exit/signal/crash.

## Iteration 37 (Phase 4): a player joins the integrated world; the world is not yet visible
State at the end of the night session (about 4 AM): create world -> integrated server starts -> 529 spawn chunks load -> in-memory client/server connection -> login -> configuration -> play -> "Player joined the game" -> the world renderer draws frames, no crashes, no mob/entity errors. The client is still on "Loading terrain..." (LevelLoadingScreen), with the server holding ~800 chunks loaded and thousands of queued chunk-source tasks: it is a throughput problem now (single JS thread), not a crash. Open question: does the queue drain and the loading screen close given enough time; see the last run notes at the end.

Fixes made this session (each is one layer of "Netty and the JVM assumptions do not hold in WasmGC"):
- **Connection:** replaced Netty's LocalChannel link with `web.shim.MemoryConnection` (a `Connection` subclass, packets passed as objects between two inboxes, handled when each side ticks; no serialization, so a side must not mutate a packet after sending it). `Connection.connectToLocalServer` and `ServerConnectionListener.startMemoryChannel` are redirected (`net_minecraft_network_Connection`, `net_minecraft_server_network_ServerConnectionListener`); `MemFuture` is an already-succeeded `ChannelFuture` for send listeners; `TypeParameterMatcher.find` returns a no-op matcher for `Connection`'s constructor. Vanilla `Connection` methods that use the Netty channel privately (`sendPacket`) are bypassed by overriding the public `initiateServerbound*` methods.
- **Netty bits that remain in use (buffers for chunk data):** `PlatformDependent.<clinit>` is skipped (stub) and `hasUnsafe`/`directBufferPreferred`/... answer "no"; `newMpscQueue*` return `ConcurrentLinkedQueue`; `ResourceLeakDetector.addExclusions` is a no-op; `AbstractBootstrap/Bootstrap/ServerBootstrap.channel` build local channels without reflection (kept, unused now).
- **Build plugin:** `castResult` no longer casts shim results to `ConcurrentHashMap$KeySetView` (TeaVM has no such class; the shim returns a `HashSet`).
- **Class init order:** TeaVM initializes classes lazily and does not initialize a class's superclass chain when the class is initialized, so `SynchedEntityData` ids (numbered per class on top of the superclass's last id) were wrong ("Data value id is too big", "Duplicate id value"). `ClassTreeIdRegistry.getLastIdFor/getCount/define` are reimplemented (`net_minecraft_util_ClassTreeIdRegistry`): own null-safe map, and the whole superclass chain is `Class.forName`d top-down before numbering. Other code that depends on JVM init order may be hit the same way.
- **Stubs:** `Crypt` stubs are per method now (its `<clinit>` must run for `GameProtocols`); `LevelLoadingScreen.extractChunksForRendering` is empty.
- **Scheduling:** inline executors and `CompletableFuture.exec` call `WebYield.maybe()` after each task (non-main threads, at most every 12 ms: `Thread.sleep(1)`), so world generation does not starve the render fiber.
- **Shims:** `java.util.ArrayDeque` replaced (TeaVM's iterator skips an element after `Iterator.remove()` and then returns null; particles crashed on it); `SDL_GetKeyFromScancode`/`SDL_GetKeyName` implemented for the US layout (tutorial hints crashed on the missing native SDL); `WebGpuRenderPass.setVertexBuffer(null)` is a no-op (clouds bind none).
- **Diagnostics left in the tree:** `[crash-report]` lines (cause chain printed from `CrashReport.forThrowable`, since wasm stack traces are `FakeClass.fakeMethod`), `[click-crash]` from the SDL event shim, `[diag]` server chunk counts, `[particle]`.

Tooling (`spike/tools/cdp-run.cjs`):
- `WAIT_FOR="re1;re2;..."` makes waits event-driven (boot ends at the onboarding screen; wait after click i ends when a console line matches re_i; an extra last entry waits for the end state, `FINAL_WAIT` secs). A full run to the world takes ~6-25 minutes instead of a fixed 30+. Example: `VP=1280,720 CLICK_WAIT=900 FINAL_WAIT=1200 WAIT_FOR="TitleScreen;CreateWorldScreen;Starting integrated minecraft server;screen=null" CLICK="640,463;640,213;560,463" node tools/cdp-run.cjs 300 build/run` (run from `spike/`).
- `VP=w,h` pins the viewport (canvas is 60vh); `PAUSE_EXC=boot|late|1`, `EXC_ALL`, `EXC_DEPTH`; `SAMPLE=n` samples stacks; the driver removes its Chrome profile and any stale Chrome on :9333 (this filled the disk once: 78 profiles, 12 GB).
- Reading a failure: find the crash-report/exception line, then `PAUSE_EXC=late EXC_ALL=1 WAIT_FOR="...;<failure text>"` and read the last non-noise `EXC-PAUSE` stacks before it.

Known non-fatal noise: `Files.delete/getFileStore/readAttributes`, `Class.getDeclaredConstructor` probes, SystemReport/oshi, Narrator, Realms/authlib network, "Couldn't save auto screenshot" (no file channels), "Destroyed texture used in a submit" (swapchain texture warning from the WebGPU backend; look at this when the world is visible).

Next: (1) see whether the chunk-source queue drains and the loading screen closes; if not, find what LevelLoadingScreen waits for (client chunk receipt vs server ticks) and reduce work (lower the integrated server's view/simulation distance first); (2) first screenshot of the world; (3) input in the world (pointer lock, WASD); (4) real virtual filesystem (OPFS/IndexedDB) so worlds persist; (5) audio.

Final run of the night (03:28-03:55, `FINAL_WAIT=1500`): the player joined, no crashes, no mob errors, but after 25 more minutes the client was still on `LevelLoadingScreen`; the server still had ~500-800 chunks loaded and a chunk-source backlog of ~1900-5500 tasks. So the queue does not drain in 25 minutes at the default view distance. Next step is to cut the work (integrated server view/simulation distance, e.g. 2-4 chunks) and to find out exactly what LevelLoadingScreen waits for (it closes when the player's chunk is received and the level load status reports ready).

### Iteration 38 (step 1 of the next-steps list: cut server work, find what the loading screen waits for)

- **What LevelLoadingScreen waits for:** the client's `LevelLoadTracker` goes WaitingForServer (needs the `LEVEL_CHUNKS_LOAD_START` game event, which `PlayerList.sendLevelInfo` sends unconditionally on join; no timeout) -> WaitingForPlayerChunk (the player's section must compile on the client, 30 s timeout) -> ClientLevelReady -> screen closes. So the client side only starts after the join.
- **Added:** `web.shim.net_minecraft_server_players_PlayerList` clamps view and simulation distance to 4 (the clamp works, but `IntegratedServer.tick` sees the mismatch against the options and logs "Changing view distance to 16, from 4" every tick: noisy, harmless). `[load]` diagnostics (`LevelLoadTracker` shim) and a `[diag] client` line (client chunk count).
- **Finding:** the long part is before the join. "Preparing spawn area" takes 190-330 s of world generation (biome noise, structures, DataFixer) on one JS thread; the clamp does not shorten it. After the join the page is still CPU-bound (samples show worldgen, chunk-packet decoding and section mesh work), and no `[load] tick` line (every 100 client ticks) appears within the 1-10 minutes observed after the join. Not yet known whether the client is stuck in WaitingForServer or WaitingForPlayerChunk.
- **Next:** reduce the spawn-prep radius (find the ticket radius behind the 529-841 chunks), print the tracker state on every client tick for a few ticks right after the join, and consider moving the server fiber's slice (`WebYield`, 12 ms) so the render loop gets more of the CPU.

### Iteration 39 (Phase 4): singleplayer server moved to a Web Worker

Goal: world generation must not freeze the page. The integrated server now runs in a second instance of the same wasm module in a Web Worker; the page only runs the client.

- **Boot:** the page compiles the module once (`WebAssembly.compileStreaming`) and posts it plus a copy of the resource bundle to `harness/server-worker.js` (`teavm-runtime.js` `load()` now accepts a `WebAssembly.Module`). The entry class is `web.shim.Boot`: `--mcweb-server` runs `web.shim.ServerWorker`, anything else the client `Main`. The worker bootstraps (registries, DataFixer) in ~15-25 s in parallel with client boot. Shared JS in `harness/res-bundle.js` (bundle install, `mcwebMakeNet` message queues).
- **World handoff:** `Minecraft.doWorldLoad` is redirected (`ServerLink.openWorld`): the client saves `level.dat`, writes the world gen settings (and game rules if given) as the integrated server would on its first save, sends every world file (VFS files and `FileChannel` memory files) to the worker, then a JSON `start` message. The worker loads the world like `WorldOpenFlows.loadWorldStem` (~14-22 s) and runs `web.shim.WorkerServer` (IntegratedServer without the `Minecraft` object: offline, one owner, owner exempt from keep-alive timeouts, view/simulation distance 4).
- **Connection:** `web.shim.WorkerConnection` serializes packets with the protocols' own `StreamCodec`s (no framing/compression/encryption), posts them via `mcwebNet`, and decodes/handles them when the owning side ticks. It mirrors the Netty pipeline's protocol switching (decoding pauses after a terminal packet until `setupInboundProtocol`) and bundling (`BundlerInfo.unbundlePacket` / `startPacketBundling`). The client end answers `isMemoryConnection()=false` (normal remote paths), the server end `true` (skips encryption and compression). Each link has a generation number; leaving the world sends `stop` and the worker saves and halts its server.
- **Build plugin:** access bridges can now read/write private fields: `field_get_<name>(Owner self)` / `field_set_<name>(Owner self, v)` in `web.shim.access.<Owner>` (used for `Minecraft.pendingConnection`).
- **Netty:** `ByteBufUtil.<clinit>` builds the default adaptive pooled allocator, whose recycler needs the MPSC queues our shim replaces (ClassCastException on the first packet encode). `Boot` sets `io.netty.allocator.type=unpooled`.
- **Particles:** the `[particle]` diagnostic itself trapped (`Object.getClass()` on a particle, "dereferencing a null pointer"). The shim now logs the exception chain and removes the failing particle instead of rethrowing.
- **Result (run w3):** create world -> worker loads it -> spawn prep -> login, configuration and play over the worker link -> "Player joined the game" -> client receives LEVEL_CHUNKS_LOAD_START and starts meshing sections. **The page kept ~59 fps on LevelLoadingScreen during the whole ~320 s spawn prep** (it froze before). The run then hit the particle trap above (fixed since).
- **ArrayDeque (root cause of the particle crashes):** the iteration-37 `java.util.ArrayDeque` shim was never in the build: TeaVM's class library wins over `java.*` shims for classes it already has (the wasm had TeaVM's `ArrayDeque$1/$2` iterators). TeaVM's iterator still returns null after `remove()`, which left null particles in `ParticleGroup`. The fix is `java.util.WebArrayDeque extends ArrayDeque` (overrides every method, never uses the superclass storage). The `ConcurrentLinkedQueue/Deque` and `LinkedBlockingQueue` shims now use it, and a forced constructor redirect (`web.shim.java_util_ArrayDeque.override__new`, typed factories so the build JVM never loads a `java.util` class) makes every `new ArrayDeque(...)` build one. The plugin now honours `override__new` even when TeaVM has the constructor, but never touches `super(...)` calls. **Check other `java.*` shims for the same problem: any shim of a class TeaVM already ships is silently ignored.**
- **Result (run w6): the world renders.** Create world -> worker spawn prep (~5 min) -> join -> `screen=null`, client level and player present, 25 chunks, terrain/HUD/hand drawn (`spike/build/w6-world.png`). Page fps: ~57 on LevelLoadingScreen early, ~29 later in loading, 17-21 in the world (headless Chrome, view distance 4). No crashes.
- **Not yet:** world persistence (the worker's saves live only in the worker's memory, the page's world list does not see them); pausing the worker server when the game is paused; the spawn-prep time itself (~320 s, one worker thread) is unchanged.
- Tooling: `cdp-run.cjs` flushes the log every 20 s during waits and saves `<prefix>-end.png` after the final wait. Worker console output appears in the page log with a `[server]` prefix; worker status messages as `[server-ctl]`.

### Iteration 40 (Phase 4): world creation 328 s -> 156 s; pause reaches the worker

Goal: shorten the wait from "Create New World" to being in the world, and pause the worker's server with the game.

- **Tooling:** `cdp-run.cjs` `WPROF="re0;re1;..."` CPU-profiles the server worker (auto-attached target) between consecutive log markers and writes `<prefix>-wprof<i>.txt` (top self/inclusive functions) and `.cpuprofile`. `POST="key=Escape;wait=re;sleep=s"` runs steps after the end state (a wait also sees lines since the previous step started, never the tool's own `POST` echo). Do not `pkill -f` with a pattern that matches a watcher's own command line (cdp-run's own `pkill -f remote-debugging-port=9333` kills any watcher whose command contains that text).
- **Profile of spawn prep (run p2, ~308 s):** (1) 97 s before "Selecting global world spawn": `ChunkGeneratorStructureState.generateRingPositions` (128 stronghold biome searches), which the JVM runs on background threads but our inline executors ran during `ServerLevel.<init>`; (2) 43 s world-spawn search (chunk generation); (3) 160 s generating the radius-3 PLAYER_SPAWN area. In every phase ~25% of samples are TeaVM fiber bookkeeping (`Fiber::isPresentAndSuspending/Resuming/current`) and ~4% `teavm@dummyInitializer`.
- **Strongholds in the background:** `java.util.concurrent.WebBackgroundExecutor`, a real background fiber, paced to ~1/5 of the CPU (after a task of d ms it sleeps 4d), held until a player is in the world (`WorkerServer` releases it). `TracingExecutor.forName("structureRings")` is redirected to it. `CompletableFuture.join/get` now wait (sleep loop) for an incomplete future while background work is pending, on non-main threads only; otherwise they still throw. `AbstractSpreadingStructurePlacement.isPlacementChunk` answers "no" at once for concentric-ring placements inside 2.75 * distance - 10 chunks (ring 0 radius >= 2.75d, biome nudge <= 112 blocks), so spawn chunks never wait. Measured (run t2): 128 tasks of 0.65-0.9 s each, finished ~10 min after the join, no waiters.
- **Spawn area:** `PrepareSpawnTask` loads a radius-3 PLAYER_SPAWN area and then `ServerLevel.waitForEntities(spawnChunk, 3)` on join (the second one cost 120 s in run t2 after capping only the first). Both are capped at radius 1 (`ServerChunkCache.addTicketAndLoadWithRadius` for PLAYER_SPAWN tickets, `ServerLevel.waitForEntities`); the rest loads after the join through view-distance tickets.
- **Pause:** `Minecraft.hasSingleplayerServer()` returns true while connected to the worker (`ServerLink.inWorkerWorld`), so `runTick` pauses the client on pause screens; its next call, `singleplayerServer.isPublished()`, is null-safe via an `IntegratedServer` shim (only `runTick` and `pauseGame` dereference it after the check). The override also sends `{type:pause, gen, paused}` to the worker on change; `WorkerServer.tickServer` mirrors `IntegratedServer.tickServer` (pause when the client is paused or no player is in; save once on entering pause; `tickConnection` only while paused; `forceGameTimeSynchronization` on resume). Verified (runs t1, t3): Escape -> PauseScreen -> "[worker] Saving and pausing game..."; Escape -> "[worker] resuming".
- **Result (run t3):** Create clicked -> worker has the world data 16 s -> spawn prep 77 s ("Time elapsed: 76736 ms") -> join 11 s -> first in-world frame 51 s later: **156 s** from Create to the world (w6: 328 s, t2: 280 s).
- **Still slow after the join (run t2 profile, 626 s after spawn prep):** chunk generation 61%, stronghold background 13%, server ticks 12%, idle 1.5%. Chunk generation runs inline on the server thread (inside `waitUntilNextTick`/`managedBlock`), so the server manages ~1-2 TPS while the view-distance area generates, and the first chunk reaches the client ~50 s after the join. The page drops to 3-5 fps while chunks stream in (not yet profiled).
- **Next:** move world generation off the server thread (a paced background fiber like WebBackgroundExecutor, so ticks and chunk sends interleave with generation); profile the page while chunks stream in; reduce TeaVM fiber overhead (~25% of all worker CPU).

### Iteration 41 (Phase 4): world generation off the server thread

Goal: the server kept ~1-2 TPS after the join because chunk generation ran inline on the server thread (run t2: 61% of worker CPU).

- **Where generation runs:** `ChunkMap` takes one `Executor` (the server's background pool, inline here) for its "worldgen" and "light" `ConsecutiveExecutor`s, both `ChunkTaskDispatcher`s and the ticket throttler. `net_minecraft_server_level_ChunkMap.override__new` passes `WebBackgroundExecutor.worldgen()` instead: a second background fiber (`WebBackgroundExecutor` now has instances; `busy()` ignores the waiting fiber's own executor so a fiber never waits on itself). Results reach the server thread through its `BlockableEventLoop` as on the JVM.
- **Noise fills must be async too (runs g1/g2):** with only `ChunkMap` moved, `createBiomes`/`buildTerrain` (`TracingExecutor.forName`) were still inline, so their futures completed at once and `ChunkGenerationTask.runUntilWait` never waited: one task generated a whole dependency pyramid (up to 521 s wall), starving ticks (36 s behind). Both names now go to the worldgen fiber (g3), so a task ends at its first async step.
- **Ordering (g3/g4):** queued fills made generation breadth-first (first client chunk 88 s after the join). The worldgen fiber has two queues: `ChunkMap`'s tasks first, heavy fills (`worldgenHeavy()`) FIFO only when the first is empty, so a near chunk resumes as soon as its fill finishes.
- **Scheduling (g4/g5):** a server that is behind ticks back to back without parking, and fibers are cooperative, so `WorkerServer.tickServer` now yields (`Thread.sleep(1)`) after every tick. Unpaced worldgen then ran one ~2.5 s fill between every two ticks: profile g5 (176 s after the join): worldgen 65% (noise/surface 42%, features 12%), stronghold search 17%, server thread 10% (~29 ms CPU per tick), 3-4 TPS. Now worldgen is unpaced before the join (spawn prep) and paced to ~1/2 of the CPU after it (sleep = task wall time, capped at 1 s: wall time overstates a task that yields inside). Tasks yield in 25 ms slices.
- **Result (run g6):** Create -> spawn prep 84 s -> join; first chunk 17 s after the join, 25 client chunks after 369 s, 44 after 780 s; ~20 TPS for the first ~2 minutes, then 4-5 TPS once 100+ chunks are loaded (tick 150-180 ms wall). g5 (unpaced) delivered chunks faster (25 after 231 s) but ran at 2-4 TPS throughout. Screenshot `spike/build/g6-end.png`: beach and hills rendered to the view distance.
- `[tps]` (worker, every 10 s: ticks per second, mean tick wall time, loaded chunks) and `[bg]` (per fiber: tasks, busy ms, queue sizes; tasks over 5 s) log lines.
- **Next:** the server tick itself is now the steady-state bottleneck (150-180 ms with ~150 chunks loaded): profile it (entity ticking, chunk ticking, random ticks, lighting) in a long run; page fps while chunks stream in; TeaVM fiber overhead; world persistence.

### Iteration 42 (Phase 4): TeaVM fiber overhead, server-due yielding, first-tick stalls

Goal: cut TeaVM's fiber bookkeeping (~25% of worker CPU) and the stalls right after the join.

- **Sync class initializers:** every static method of a class with a `<clinit>` calls its init check, so any initializer that can reach a suspension point in TeaVM's (imprecise) call graph made all its static methods async (`Mth.lerp` via `Mth.<clinit>` -> `Util.make` -> ... -> `Thread.sleep`). A patched `AsyncMethodFinder` (`spike/teavm-patch/src/org/teavm/model/util/`, built by `tools/build-teavm-patch.sh`) stops initializers of `net.minecraft.*` / `com.mojang.*` classes from propagating asyncness when the system property `mcweb.clinitSync` names a deny-list file (`spike/clinit-sync-deny.txt`, set in `build.gradle.kts`; delete that line to restore TeaVM's default). Build log: 3079 initializers cut, 113530 async methods remain. Safety net: the build plugin injects `web.shim.ClinitGuard.enter/exit` into those initializers and `ClinitGuard.check()` at the start of `Fiber.suspend`; a suspension inside one fails from JS naming the class (Java-side reporting recursed until stack overflow inside `Fiber.suspend`, run clinit2). Diagnostics: `MCWEB_ASYNC_REPORT=<file>`, `MCWEB_ASYNC_WHY=<substrings>`.
- **Result (run clinit4):** create -> spawn prep 72.5 s -> join -> world, no guard failure, deny list empty. Worker profile (join -> 950 chunks, 203 s): `Fiber::isPresentAndSuspending/Resuming/current/isSuspending/isResuming` still ~22.6% self, `teavm@dummyInitializer` 2.4%, idle 8.5%. So the cut removed far less bookkeeping than hoped: most of it comes from methods that are async for real reasons (monitors, call-graph paths not through initializers). Next lever: find which hot methods are still async (`MCWEB_ASYNC_WHY=Level.dimensionType,LevelReader.getMinY,...`).
- **Yield to the server only while it needs the CPU:** background fibers no longer sleep a fixed pace * busy; after a slice they yield while `WorkerServer.needsCpu()` (tick due and not in a tick, or tasks queued for the server or any level's chunk-system main-thread queue), up to the pace budget. A 1 ms yield per heavy task made every chunk-system hand-off cost a ~1.5 s fill (first tick after the join 41-76 s, runs pace1-pace5). The stronghold fiber now runs only while the worldgen fiber is idle.
- **First-tick stall:** `CatSpawner` -> `SpawnPlacements.isSpawnPositionOk` blocked the first tick until a far chunk was generated to FULL (41-112 s, profile pace6). Shim: on a server level an unloaded chunk is not a valid spawn position.
- **Natural spawning cost:** `NATURAL_MOB_SPAWNS` lookups (biome via fiddled zoom, per entity per tick) were ~40% of worker CPU with ~950 chunks (profile pace4). `EnvironmentAttributeReader` shim caches that one attribute per 4x4x4 cell for 30 s.
- clinit4 TPS: ~19-21 TPS with 841 chunks (tick 1-8 ms), 10-14 TPS once generation resumed past 920 chunks (tick ~58 ms).
- **Harness:** loading overlay with milestones and elapsed time on the page; `serve.cjs` redirects `/` to `/harness/index.html`. `tools/mem-sample.sh` samples headless Chrome RSS (clinit4: ~0.8-1.5 GB total).
- **Next:** find why hot leaf methods (`Level.dimensionType`, `LevelReader.getMinY`, `PalettedContainer.get`) are still async; profile the ~58 ms tick past 900 chunks; page fps while chunks stream in; world persistence.

### Iteration 43 (Phase 4): sync methods; fiber bookkeeping 23% -> 8%

Goal: find why hot leaf methods stayed async after iteration 42 (`MCWEB_ASYNC_REPORT` / `MCWEB_ASYNC_WHY` chains, reports in `spike/build/async-report{2..5}.txt`).

- **Chains:** (1) library initializers were still async (netty `DefaultPromise.<clinit>` reached via `Throwable.fillInStackTrace` overrides, ICU via `String.format`); (2) exception construction: `Throwable.<init>` -> `fillInStackTrace` -> `Class.getName` -> `StringBuilder.append(Object)` -> megamorphic `toString()` -> some lazy init that may block. So every method that can throw, and `String(char[], int, int)` (bounds-check exception), was async: `Holder$Reference.value`, `Level.dimensionType`, `getMinY`; (3) error messages: `Validate.inclusiveBetween` -> `String.format` -> `Formatter` (`SimpleBitStorage.get`, `PalettedContainer.get`), `"..." + obj` -> `toString()`.
- **Fix ("sync methods", patched `AsyncMethodFinder` + `RedirectTransformer.isSyncMethod`, keep the two in step):** initializers of every class except `java.*`, `javax.*`, `jdk.*`, `sun.*`, `org.teavm.*`, `web.*`; `Throwable` constructors; every `fillInStackTrace()` and `toString()` override; `Formatter.format`. Each is guarded by `ClinitGuard` enter/exit, now exception-safe (the plugin adds a catch-all handler to every block that calls `exit()` and rethrows). A deny-list line `pkg.Class.method` restores one method. Async methods: 147,940 (no cut) -> 110,450 (game initializers) -> 107,471 (all library initializers) -> 92,693 (exceptions) -> 81,840 (toString/format).
- **Still async (megamorphic `List.get`, `Object.equals`, slf4j logging on error paths):** `PalettedContainer.get` (via `GlobalPalette.valueFor` -> `IdMapper.byId` -> `List.get`), `Aquifer.computeSubstance` (`LegacyRandomSource.setSeed` -> `ThreadingDetector` -> logger), `TagKey.equals`. Next lever if needed: make logging sync, or devirtualize those call sites.
- **Result (run sync5, same scenario as clinit4):** spawn prep **34.8 s** (clinit4 72.5 s); join -> 950 chunks in **70 s** (203 s); worker profile: Fiber bookkeeping ~7.7% self + `dummyInitializer` 2.4% (was 22.6% + 2.4%), idle 10%; **20 TPS at 950 chunks, tick 9 ms** (10-14 TPS, 58 ms). After 10 more minutes: 17-19 TPS with 1225 chunks (tick ~50 ms), client 117 chunks, no guard failures, page ~10 fps headless, Chrome ~1.4 GB RSS.
- **Next:** profile the ~50 ms tick at 1200+ chunks; page fps while chunks stream in; world persistence.

### Iteration 44 (Phase 4): persistent worlds (IndexedDB); input after Escape

Goal: worlds and options survive a reload; fix input dying after Escape released the pointer lock.

- **Escape / pointer lock:** losing the lock pushed a window-unfocus (so the game pauses), but the browser window keeps its focus, so no focus event ever followed and the game stayed inactive (`Window.isFocused` false): clicks dropped, `MouseHandler.grabMouse` refused, keys ignored. The host now tracks the focus it reported and re-reports focus when the game releases the mouse (`setRelativeMouse(false)`, i.e. the pause screen opened) or on the next click/key. Not on mouse move: `Minecraft.pauseIfInactive` pauses only after 500 ms unfocused. Headless Chrome never grants pointer lock, so runs simulate the loss with `mcwebHost.wantRelative=true; document.dispatchEvent(new Event('pointerlockchange'))` (run p6: pause screen with active=true, Escape resumes).
- **Persistence (`harness/persist.js`, `web.shim.Persist`, `web.shim.PersistentFileSystem`):** one IndexedDB store, keys `vfs:<path>` (TeaVM file system) and `chan:<path>` (FileChannel memory files = region files), for `/game/saves/**` (not `session.lock`), `options.txt`, `servers.dat`, `hotbar.nbt`. Write-through: a wrapper around TeaVM's `VirtualFileSystem` (installed first thing in `Boot.main`; `TDefaultFileSystem` caches the instance) puts a file when a writing accessor closes, on create and on `adopt` (Files.move); deletes remove keys (a deleted directory: every key under it, plus its memory files). Memory channels put dirty files on `force`/`close`, after every `WorkerServer.saveEverything` and every 10 s in the worker loop (autosave/pause saves use flush=false, and chunk I/O can land after the call).
- **Who holds what:** the page loads every `vfs:` key before `main` (world list, options); the worker owns an open world. `ServerLink.openWorld` sends `begin{root}` first: the worker wipes its copy of that world, and `server-worker.js` holds later messages until it has queued the world's saved files from IndexedDB, then the page's files (newer where both exist). Worker file-system writes are also sent back to the page (`{t:'file', p:'vfs:|del:|delp:...'}`, applied in `hasSingleplayerServer` each frame) so level.dat/playerdata stay current there; region files stay in the worker and IndexedDB.
- **Bugs found on the way (all latent before; first time a world existed at boot):**
  - `MemoryFileChannel` threw plain `IOException` for a missing file; `DirectoryLock.isLocked` only catches `NoSuchFileException`, so a world without `session.lock` failed its summary. Now `NoSuchFileException` / `FileAlreadyExistsException`.
  - TeaVM classlib: `TSortedStreamImpl.estimateSize` returned the drained source's estimate (0 for a sized collection), so `sorted().toList()`/`toArray()` overflowed (`ArrayIndexOutOfBoundsException`, "Couldn't load level list"). Patched classlib `0.16.0-mcweb` (`teavm-patch/src/org/teavm/classlib/...`, built by `tools/build-teavm-patch.sh`, swapped in by `configurations.all` in `build.gradle.kts`). Affects every sorted stream in the game, not only the world list.
  - `Files.isRegularFile/exists/size/delete` did not see FileChannel memory files: `RegionFileStorage` checks `isRegularFile` before reading, so every saved region looked absent (chunks regenerated, 38 s spawn prep) and the cached absence then broke saving (`Chunk save failure ... NoSuchFileException r.-1.0.mca`). `java_nio_file_Files` now has `override_` versions that consult the memory files.
- **Result (runs p1, p6-p8, kept profile `PROFILE=build/prof-persist`):** create a world, play, pause -> reload the page -> options restored (onboarding skipped), world in the list, opening it loads 36 files / 6.1 MB from IndexedDB in 15 ms, **spawn prep 1.2 s** (fresh world: 38-45 s), player state restored (it had died in the previous run and came back on the death screen), no save failures, 0 IndexedDB write failures.
- **Tooling:** `cdp-run.cjs` `PROFILE=dir` keeps a Chrome profile (and its IndexedDB) between runs; POST steps `click=x,y`, `shot=name`, `eval=expr`. Diagnostic lines (`screen=... active=...`) need `PRE='globalThis.mcwebDiagnostics=1'` when no `WAIT_FOR` is given. The old `WAIT_FOR` entry "Starting integrated minecraft server" no longer appears (worker server): use `joined the game`.
- **Known gaps:** leaving a world and reopening it within seconds can race the worker's final save coming back to the page; a directory moved into the saves tree is not re-persisted (the game does not do this); storage quota/eviction is not handled beyond `navigator.storage.persist()`; no export/import of worlds yet.

### Iteration 45 (Phase 4): page fps, server tick at ~950 chunks, persistence gaps

Goal: the three items left from iteration 44: page fps while chunks stream in, the ~50 ms server tick, and the persistence gaps (reopen race, export/import, storage limits).

- **Tooling:** `cdp-run.cjs` `PPROF="re0;re1;..."` CPU-profiles the page's main thread between log markers, like `WPROF` for the worker (`<prefix>-pprof<i>.txt` / `.cpuprofile`). Markers at fixed times: `POST="sleep=60;eval=console.log('M0');..."` with `WPROF="^log: M0$;^log: M2$"`. An idle survival player dies at the first night (~5 min in, run f1); the server then unloads every chunk, so profile before that.
- **Page fps (runs f1-f3, headless):** the 3-10 fps from earlier iterations no longer reproduces: 24-29 fps for the whole time chunks stream in (iteration 43's sync methods already fixed most of it). The frame rate is quantized by vsync (a 17-33 ms frame shows at ~30 fps; ~25% of the main thread is idle waiting for the next frame), so it only moves once frames fit in 16.7 ms. Profile f1-pprof1 (first 120 s in the world): client tick 43% of all page time, of which `ClientLevel.animateTick` 30% (half of it `EnvironmentAttributes.AMBIENT_PARTICLES` biome lookups for ~1330 random blocks per tick), client entity ticking 9.5%; animated textures 6.4% (per-sprite `setPipeline` re-applies every uniform through a HashMap); world render only ~6%.
  - `AMBIENT_PARTICLES` is now cached per 4x4x4 cell like `NATURAL_MOB_SPAWNS` (`net_minecraft_world_attribute_EnvironmentAttributeReader`): animateTick 36.6 s -> 17.9 s per 120 s, client tick 51.5 s -> 38.8 s (f2). Same fps (vsync), more idle headroom; f3 26-30 fps.
  - Remaining per-frame cost is spread out (entity rendering vertex writes through `NativeHeap` ~3%, GUI, client entity AI); no single hotspot left for 60 fps.
- **Server tick at ~950 chunks (runs f2/f3, 60-180 s after the join, at night):** 12-17 TPS, tick 38-56 ms. Worker profile f2-wprof1: entity ticking is 51% of all worker CPU (`Mob.aiStep` / `Entity.move` collisions, `GoalSelector`), with fiber bookkeeping ~12% inside it. Chunk ticking 7%. It is vanilla mob AI running under TeaVM, not a stall.
  - TeaVM classlib bug: `Set.of`/`Set.copyOf`/`Map.of`/`Map.copyOf` (`TTemplateCollections.NElementSet` / `NEtriesMap`) had no usable hash index (the copy constructor packed the table densely; `Set.of` kept it 100% full), so every lookup miss scanned all elements. `Holder.Reference.is(TagKey)` (tag sets) was 5.2 s per 120 s of entity ticking. Patched (`teavm-patch/src/org/teavm/classlib/java/util/TTemplateCollections.java`, built by `tools/build-teavm-patch.sh`): dense element array for iteration plus an open-addressing index (power of two, <= half full). f3: `Holder.is` 5.2 s -> 1.1 s, `NElementSet.contains` 4.6 s -> 0.8 s. Probe `web.probe.CollProbe` compares against HashSet/HashMap (400 random rounds, duplicates, entrySet) and times 200k misses on a 1000-element set (29 ms). Map lookups were the same bug (`Map.get` on an empty `NEtriesMap` also divided by zero).
  - TPS in that window is about the same (f3 had more mobs; seeds differ per run). Next lever, if needed: fiber bookkeeping inside entity ticking, or fewer async methods on the movement path.
- **Reopen race:** leaving a world sends `stop`; the worker's final save takes 26-36 s here (runs f3, r1). The page used to drop the worker's `status` messages, so a world reopened in that window was wiped in the worker while the old server was still writing it, and the page's stale level.dat/playerdata overrode the final save. Now `index.html` passes `ctl` messages to the control queue, `ServerLink` tracks `stopPending` from `stop` until `status: stopped|failed` (files of the final save arrive before it, same queue), and `openWorld` defers: it shows a message screen and `runDeferredOpen` (once per frame from `hasSingleplayerServer`) opens the world when the worker has stopped, or after 2 minutes. The worker answers `stopped` to a `stop` with no server running. r1: reopened within ~6 s of leaving, waited 26 s at ~60 fps, then "sent 30 world files", spawn prep 2.1 s, 0 write failures.
- **Leaving went to the multiplayer screen:** `Minecraft.isLocalServer` is set by vanilla `doWorldLoad`, which `ServerLink` replaces, so the pause menu said "Disconnect" and `disconnectFromWorld` opened `JoinMultiplayerScreen`. `ServerLink.openWorld` now sets it (cleared by `Minecraft.disconnect` as before): "Save and Quit to Title" goes to the title screen. `SocialInteractionsScreen` then reads `getSingleplayerServer().getMotd()`: the `IntegratedServer` shim answers null-safely with the worker world's MOTD.
- **Export/import (`harness/worlds.js`, bar under the canvas):** export zips one world from IndexedDB (`vfs:` and `chan:` keys) in the desktop layout (`<world>/level.dat`, `<world>/region/r.x.z.mca`; stored entries); import reads stored or deflated zips (`DecompressionStream('deflate-raw')`, no zip64), finds the shallowest `level.dat`, maps `*.mca` to `chan:` and everything else to `vfs:`, picks a free folder name ("New World (2)"), and offers a reload (the game reads the saves list at boot). f2: export 32 files / 4.7 MB, import as "New World (2)", 0 write failures. Zip writer/reader cross-checked with Info-ZIP `zip`/`unzip -t`.
- **Storage limits:** the bar shows usage/quota and whether storage is persistent (`navigator.storage.persisted()`; headless Chrome: not persistent, quota 10 GB), and turns any `[persist] write failed` line (page or worker, e.g. QuotaExceededError) into a visible warning.
- **Known gaps:** a world exported while open misses up to ~10 s of region writes (the worker flushes every 10 s); import while a world is open writes to IndexedDB at once but shows only after a reload; zip64 (>4 GB) unsupported.

### Iteration 46 (Phase 5): audio on WebAudio, game assets outside the jar

Goal: sound. The game decodes Ogg with JOrbis (pure Java), so only OpenAL needed replacing; it turned out the sound files themselves never reached the game either.

- **OpenAL -> WebAudio (`harness/audio.js`, `mcwebAudio`):** an OpenAL 1.1 subset for the ~18 `AL10` calls `com.mojang.blaze3d.audio` makes (`web.shim.org_lwjgl_openal_AL10` -> `web.shim.WebAudio`). Buffers become AudioBuffers (8/16-bit, mono/stereo); a source is one AudioBufferSourceNode per queued buffer, scheduled back to back -> GainNode -> PannerNode (mono only, equal-power; stereo and relative-at-listener sources bypass it) -> master gain. `AL_SOURCE_STATE` and `AL_BUFFERS_PROCESSED` come from the AudioContext clock and `onended`, so the game's own `Channel.pumpBuffers`/`removeProcessedBuffers` streaming runs unchanged. Per-source distance model (none / linear with reference, max, rolloff), `AL_SOURCE_RELATIVE` (listener space -> world), pitch as playbackRate, pause keeps the offset, looping only for single-buffer sources. `alGetError` is always 0.
  - `Library.init/cleanup/isCurrentDeviceDisconnected/createDeviceTracker` overridden (no ALC): device "Web Audio", 247 static + 8 streaming channels (OpenAL Soft's split). Without `mcwebAudio` (worker, Node) `init` throws and sound stays off, as before.
  - The sound thread: `SoundEngineExecutor` is replaced (`override__new`) by a subclass whose `getRunningThread()` is the current thread, so `BlockableEventLoop.execute` runs sound tasks inline on the caller (client thread); the real thread still exits at once. No busy fiber.
  - Autoplay: the context resumes on the first pointer/key event. While it is suspended, one-shots are dropped (they would all fire on resume); streams and loops are scheduled and start on resume. `cdp-run.cjs` passes `--autoplay-policy=no-user-gesture-required`.
  - Test page `harness/audio-test.html` (`PAGE=harness/audio-test.html node tools/cdp-run.cjs 10 build/audiotest`, new `PAGE` option): streaming refill/unqueue, pause/resume, drain to STOPPED, looping, stop, one-shot end; a level meter on the master bus (`mcwebAudio.stats()`: peak, audibleMs) proves output in headless Chrome.
- **Build: access bridges for private nested types.** `Library.CountingChannelPool`/`ChannelPool` are private nested classes javac will not let shim code name (not even from the same package). Access stubs now keep `$` in the owner (`access.com_mojang_blaze3d_audio_Library$CountingChannelPool`), `_new(args)` becomes `new Owner(args)`, and receivers/field values typed Object in the stub are weak-cast back to the real type for WasmGC (`RedirectTransformer.rewriteAccessNew`, `weakCast`).
- **Assets outside the jar (`harness/assets.js`, `web.shim.WebAssets`):** the harness only ever supplied jar resources, so `sounds.json` and every `.ogg` (asset index objects) were missing: 1990 "Missing sound for event" warnings. The dev server now serves the local install's asset index and objects (`/mc-assets/index`, `/mc-assets/o/<hash>`; `MC_DIR` overrides the path; nothing is hosted). Boot fetches everything except `minecraft/sounds` and `minecraft/lang` (31 files, 16.7 MB: sounds.json, fonts, textures, realms) alongside the resource bundle and writes it to `/game/assets/<index key>`. The 4961 sound files (377 MB) get empty placeholders, so reload-time existence checks pass, and are fetched on demand: `SoundBufferLibrary.getCompleteBuffer/getStream` wait for `WebAssets.ensure(key)`, then run the vanilla method; `SoundEngine.tick` polls finished fetches into the file system.
  - The vanilla pack is served from the jar index (`JarPack`), so client lookups and listings now fall back to the installed asset keys (the jar's copy wins). No `--assetIndex`: that path builds a `LinkFileSystem`.
  - `sounds.json` is parsed through the anonymous `SoundManager$1` TypeToken: mapped to `Map<String, SoundEventRegistration>` in the TypeToken shim (the game has only this one and `Options$1`).
- **Streaming hitch:** JOrbis decodes a stream on the client thread whenever a buffer finishes; vanilla's four 1 s buffers made one 45-53 ms frame every second on the title screen (run a6). `Channel.attachBufferStream` is overridden to sixteen 0.25 s buffers (same 4 s lead against client stalls): run a7 has no periodic spikes, worst frame ~35 ms, 16 buffers queued, no drains.
- **Results:** title (a4): menu music streams for 80 s+, track fetched in 20 ms, no missing-sound warnings. Onboarding/title clicks (a5): UI click fetched once (57 ms) and played, 60 fps. In a new world (a9): 44 sounds from 24 on-demand files (9.5 MB, 441 ms total fetch time), up to 10 sources playing with one music stream; Escape pauses everything except music (9 -> 1 playing), resume brings them back.
- **Known gaps:** only English (other lang files are not fetched); static sounds decode with JOrbis on the client thread on first use (short files, not measured as a hitch); HRTF ("Directional Audio") is not used; the asset cache is not persisted (sounds are re-fetched each session from the dev server); sound files of the asset index are fetched from the local install via the dev server, so a deployment without it has no sound.

### Iteration 47 (Phase 5): screenshots, clipboard, fullscreen, resource packs

Goal: the rest of Phase 5 except fonts/images (already working through the jar and PngDecoder).

- **Screenshots (F2; world icons use the same path, not checked yet):** render targets live only on the GPU, so `copyTextureToBuffer` read stale CPU bytes. It now starts an async readback on the host (`texReadback`: copy to a MAP_READ buffer, `mapAsync`, padding rows stripped) and returns; `WebGpuCommandEncoder.pollReadbacks` (once per presented frame) copies finished ones into the Java buffer and runs the game's callback, so vanilla `Screenshot.takeScreenshot` runs unchanged one or two frames late.
  - Writing the PNG failed twice: `Files.newByteChannel` threw (now `WebFiles.open`: the whole file in memory, `Files.write` on close, so write-through persists it once), and `NativeImage.writeToChannel` builds an `STBIWriteCallback` whose interface initialiser needs MethodHandles (killed in the web build). `com_mojang_blaze3d_platform_NativeImage.override_writeToChannel` encodes the pixels directly. The PNG encoder now deflates (BEST_SPEED; a 1239x432 title screen is 35 KB instead of 2 MB stored).
  - `/game/screenshots/` is persisted (IndexedDB) but not preloaded at boot; the page shows the last 12 as thumbnails under the canvas (click downloads), and the chat link (Blaze3D.openPath -> `file:` URL) downloads too. Run s2: "Saved screenshot as 2026-11-10_01.44.55.png", 35733 bytes, correct orientation and colours.
- **Clipboard:** the game reads the clipboard synchronously on Ctrl+V, but browsers only hand out text in a `paste` event. `web-host.js` no longer cancels the paste shortcut; its key events are held until the browser's `paste` has updated the cached copy (150 ms fallback), then released. Writes still go to `navigator.clipboard.writeText`. The game believes it runs on Linux, so on a Mac Cmd is also reported as Ctrl (Cmd+C/V/X/A work in text fields). Run s5 (Create World name field, synthetic events): paste appended " from clipboard", Cmd+A/Cmd+C copied "New World from clipboard".
- **Fullscreen:** `host.fullscreen` was never updated outside headless, so the game never saw the browser's state; `fullscreenchange` now sets it before the window event. F11 is also handled inside the key handler (a trusted event; the game asks later from its frame loop, which browsers may refuse), requests without user activation are skipped instead of retried every frame. Headless Chrome refuses fullscreen even from a trusted key press ("not granted", probed on a bare page), so this was checked with `requestFullscreen`/`exitFullscreen` stubbed: F11 in, F11 out, game and host agree. Not yet seen in a headed browser.
- **Resource packs:** `/game/resourcepacks/` is persisted and preloaded. Three ways in: the page's "Import pack" button (writes into the folder, refreshes an open pack screen via an access bridge to the private `reload`), files dropped on the canvas (SDL `DROP_FILE`/`DROP_COMPLETE` -> `MouseHandler.onDrop`: the screen's own "add these packs?" dialog and copy), and "Open Pack Folder" (opens the page's file picker; picked files go through the drop path).
  - Opening the screen crashed: `PackSelectionScreen.Watcher.create` calls `newWatchService`, which TeaVM has as a throwing stub (UnsupportedOperationException, not the IOException vanilla catches). `Watcher.create` is now an `empty` stub returning null (the stub mechanism now returns null for object-returning methods).
  - Zip packs: TeaVM's `ZipFile` failed every deflated entry that needs the end-of-stream dummy byte a raw inflater wants (EOFException; pack.mcmeta happened to work, every PNG failed). Patched in `teavm-patch` (`TZipFile.ZipInflaterInputStream.fill` feeds one zero byte after the data), reproduced and verified with a probe build (6 entries, 0 failures).
  - Run s10 (fresh profile): drop redpack.zip -> confirm -> listed with its icon -> select -> Done -> `Reloading ResourceManager: vanilla, vanilla, file/redpack.zip`, buttons red; s11: after a page reload the pack is restored and applied at boot.
- **Known gaps:** fullscreen untested in a headed browser; Cmd-as-Ctrl also applies to Cmd+click; screenshots of the reload overlay or while the readback is pending land a frame or two late; folder packs dropped as directories are not supported (browsers give files, not folders); large packs are preloaded into memory at boot.

### Iteration 48 (Phase 5): languages, cached assets, world icons, title panorama, fullscreen in a real window

Goal: the gaps left by iteration 47: other languages, re-fetching assets every session, world icons, a headed-browser fullscreen check; plus the title-screen panorama (asked for during the iteration).

- **Languages (`harness/assets.js`, `WebAssets`, `JarPack`, `LanguageManager`/`Minecraft` overrides):** the language list is the `languages` section of the asset index's root `pack.mcmeta`, which boot skipped (root keys were filtered out), so only English was listed. It is now preloaded, and `JarPack.root` falls back to the installed asset keys (the vanilla pack reads its metadata from there, as desktop does). Lang files (142, 91 MB) are fetched on demand and get no placeholders: `LanguageManager.setSelected` starts the fetch (`WebAssets.selectLanguage`), and `Minecraft.reloadResourcePacks()` (started right after by the language screen) waits for it with `thenCompose`; `WebAssets.poll` installs the file and adds the key. A saved non-English language is preloaded by the page before boot (`lang:` from the persisted options.txt -> `mcwebAssets.preloadLang`). Runs l4-l6: search "deut" lists Deutsch; picking it fetches `de_de.json` (600 KB), reloads, title shows "Einzelspieler"; after a page reload the game boots in German (new world named "Neue Welt").
- **Asset cache:** every object fetched from `/mc-assets/o/<hash>` goes into the Cache API (`mcweb-assets-v1`, content-addressed, so never stale); the index is cached as an offline fallback. Run l1 (fresh profile) stored 34 objects; l2 (same profile) had 33 cache hits and fetched one new sound. `mcwebAssets.clearCache()` drops it.
- **Title panorama / menu background:** the jar's `panorama_0..5.png` and `panorama_overlay.png` are 1x1 placeholders; the real images are only in the asset index. `JarPack` let the jar's copy win; now the asset index wins for client resources (lookups and listings), as on desktop where the asset path is a later layer. Only 8 keys exist in both (the panorama files and `font/include/unifont.json`). The title screen and the blurred menu backgrounds now show the vanilla panorama (runs i3, fs2).
- **World icons:** vanilla `GameRenderer.tryTakeScreenshotIfNeeded` only runs with a non-null `getSingleplayerServer()`, which worker worlds never have, so icon.png was never written. `override_tryTakeScreenshotIfNeeded` does the same steps with the icon path `ServerLink` records at open (access bridges for the private fields, `takeAutoScreenshot`, and the static crop-and-write lambda via `static_lambda$takeAutoScreenshot$0`). Vanilla needs more than 10 rendered sections; with the clamped view distance and a spawn facing the sky that count stayed at 0-8 for 90 s (run i1), so after 20 s in the world with the meshing queue empty the icon is taken anyway. Run i2: icon taken 31 s in, `vfs:/game/saves/New World/icon.png` persisted; i3: shown in the world list.
- **Fullscreen in a real window:** `cdp-run.cjs` has `HEADED=1` (no `--headless`), `key=F1`..`F12`, and a raw `cdp=Method {json}` step. Even headed, Chrome refuses `requestFullscreen` from CDP input ("not granted", also on a bare page with a CDP click) until the window is brought to the front: `POST='cdp=Page.bringToFront;cdp=Emulation.setFocusEmulationEnabled {"enabled":true};...'`. Then (run fs6) F11 enters fullscreen (game window 1254x346 -> 1280x577, options `fullscreen:true`) and F11 leaves it (back to 1254x346, `fullscreen:false`).
  - Bug found on the way: when the browser refused, the host still reported success, so the game believed and saved `fullscreen:true` while the page stayed windowed (run fs1). `mcwebHost.setFullscreen` now returns false when no request can be made (no user activation) and `SDL_SetWindowFullscreen` / `browserFullscreen` pass that on, so vanilla `Window.setMode` takes its own failure path ("Couldn't enter fullscreen", request reset); a request refused later is reported as a leave-fullscreen event (`Window.updateFullscreenState`). A first attempt that only pushed the leave event made the game retry every frame (run fs4). Run fs5: each refused F11 fails once, the option stays false, the next F11 tries again.
- **Driving notes:** on the 26.3 title screen the left icon button is the Friends List, not Language; Language is under Options (`VP=1280,720`: Options 580,310, then Language 552,196; the list's search box has focus, so `key=` steps type into it).
- **Known gaps:** the icon fallback can capture a sky-only view; lang files are not preloaded for the worker (the server does not need them); the Cache API is not shown in the page's storage bar beyond the browser's overall usage.

### Iteration 49 (Phase 6): WebSocket relay and a socket connection; joining a local offline-mode server

Goal: the first Phase 6 step: reach a real (local, offline-mode) vanilla 26.3 server from the page: server-list ping and join.

- **Relay (`tools/ws-proxy.cjs`, attached to `harness/serve.cjs`):** `ws://<dev server>/mc-proxy?host=H&port=P` relays binary WebSocket messages to a TCP socket and back, unchanged (the game's own framing passes through). Dependency-free RFC 6455 server side (masking, 16/64-bit lengths, fragments, ping, close). Only loopback clients are accepted (it would otherwise be an open proxy on the LAN). TCP errors close the WebSocket with code 4000 and the reason ("Connection refused"). Checked with Node: 200 KB echo round trip, refused port.
- **Page (`harness/sockets.js`):** `mcwebSockets.open/send/poll/close`; events are queued per socket and polled by the client thread; sends before the socket is open are queued. Relay URL: the page's own server, or `?proxy=ws://.../mc-proxy`, or `globalThis.mcwebProxyUrl`.
- **Connection (`PacketConnection`, `SocketConnection`):** the packet logic of `WorkerConnection` (codecs, protocol switches, bundles, disconnect handling) moved into an abstract `PacketConnection`; `WorkerConnection` keeps only its transport (unchanged behaviour; singleplayer re-checked, run sp2). `SocketConnection` adds what the vanilla Netty pipeline adds: VarInt21 frames and zlib compression (`CompressionDecoder`/`Encoder` semantics incl. validation). Decompression happens when a queued frame is decoded, not when it arrives, so it starts exactly after the packet that enables it. Encryption is not implemented: a `ClientboundHelloPacket` (online-mode server) disconnects with a message saying only offline-mode servers work for now.
- **Wiring:** `Connection.override__new(PacketFlow)` makes ConnectScreen's `new Connection(CLIENTBOUND)` a `SocketConnection` (subclass `super(...)` calls are untouched); `Connection.connect` opens it and returns an already-succeeded future (no blocking: failures arrive as a close); `Connection.connectToServer` (server list pinger) likewise. `EventLoopGroupHolder.remote` returns the local holder (the KQueue/Epoll probes throw). The `throw Connection.connect` stub is gone; `ServerStatusPinger.pingLegacyServer` (raw Netty socket for pre-1.7 servers) is emptied.
- **Every connect and ping failed with a NullPointerException** from `ServerNameResolver.<clinit>`: `AddressCheck.createFromService()` (Mojang's server block list, `com.mojang.patchy`, fetched from the session server) throws in the browser. Shims: `AddressCheck.createFromService` allows every address (until the block list can be fetched through the relay), `ServerRedirectHandler.createDnsSrvRedirectHandler` returns `EMPTY` (no JNDI DNS; SRV records are not followed).
- **servers.dat did not survive a reload:** `Persist.apply` failed with `FileAlreadyExistsException: /game` (TeaVM's `createDirectories` throws for the game root itself), so files directly under /game could not be restored. Now ignored there.
- **Runs (vanilla 26.3 `server.jar` in `spike/build/mcserver`, `online-mode=false`, `white-list=false`; the 26.3 default `server.properties` has `white-list=true`):** mp8: the server list shows the MOTD, 0/20 and full ping bars (status + pong over the relay); mp10: Join Server -> compression threshold 256 -> in the world ("Player376 joined the game", 117 chunks, terrain/HUD rendered), connected for 75 s (keep-alives answered); mp11: chat reaches the server (`[Not Secure] <Player201> hellofromtheweb`).
- **Driving notes (VP=1280,720):** Title Multiplayer 640,237; warning screen checkbox 561,287, Proceed 560,313; server list: Add Server 735,437, Join Server 527,437, first entry 640,112; Add Server form: name box focused, `key=Tab` then type the address, Done 631,279. `key=Space` types nothing (no text in the CDP event).
- **Known gaps:** online-mode servers (encryption, Microsoft sign-in, session join); SRV records; the Mojang server block list; the relay resolves host names on this machine and connects anywhere it can reach (fine for a local dev server, not for hosting); LAN discovery stays off.
