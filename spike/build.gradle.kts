// TeaVM 0.16.0's WasmGC vtable builder crashes on interface-only hierarchies (see teavm-patch/README.md).
// Run tools/build-teavm-patch.sh once; it writes a patched teavm-core into build/teavm-repo.
buildscript {
    repositories { maven { url = uri(file("build/teavm-repo")) }; mavenCentral(); gradlePluginPortal() }
    configurations.classpath {
        resolutionStrategy.eachDependency { if (requested.name == "teavm-core") useVersion("0.16.0-mcweb") }
    }
}

plugins {
    java
    id("org.teavm") version "0.16.0"
}

repositories { maven { url = uri(file("build/teavm-repo")) }; mavenCentral() }

// Patched class library (teavm-patch/, built by tools/build-teavm-patch.sh), e.g. TSortedStreamImpl.estimateSize.
configurations.all {
    // teavm-core too: its org.teavm.runtime classes (the patched Fiber) are compiled into the module from this classpath.
    resolutionStrategy.eachDependency { if (requested.group == "org.teavm" && (requested.name == "teavm-classlib" || requested.name == "teavm-core")) useVersion("0.16.0-mcweb") }
}

// log4j-core / log4j-slf4j2-impl are replaced by a tiny slf4j provider (web.shim.log): the core pulls in
// JNDI, SSL, JMX, scripting, Disruptor and OSGi, none of which exist in a browser.
val droppedJars = listOf("log4j-core-", "log4j-slf4j2-impl-")
val gameCp = file("classpath.txt").readLines()
    .filter { it.isNotBlank() && droppedJars.none { d -> it.substringAfterLast('/').startsWith(d) } }
    .map { file(it) }

// JDK compat shims: java.* classes TeaVM's class library lacks. javac only accepts
// java.* sources when patched into their module, and allows one patched module per
// compilation, so each module gets its own source set.
val shims = sourceSets.create("shims") { java.srcDir("src/shims") }
tasks.named<JavaCompile>(shims.compileJavaTaskName) {
    options.compilerArgs.addAll(listOf("--patch-module", "java.base=" + file("src/shims").absolutePath))
}
// One source set per patched JDK module (javac allows a single patched module per compilation).
fun patchedModule(name: String, module: String, dir: String): SourceSet {
    val set = sourceSets.create(name) { java.srcDir(dir) }
    tasks.named<JavaCompile>(set.compileJavaTaskName) {
        options.compilerArgs.addAll(listOf("--patch-module", module + "=" + file(dir).absolutePath))
    }
    return set
}
val shimsUnsupported = patchedModule("shimsUnsupported", "jdk.unsupported", "src/shims-unsupported") // sun.misc.*
val shimsJfr = patchedModule("shimsJfr", "jdk.jfr", "src/shims-jfr")
val shimsSql = patchedModule("shimsSql", "java.sql", "src/shims-sql")
val shimsManagement = patchedModule("shimsManagement", "java.management", "src/shims-management")
val shimsDesktop = patchedModule("shimsDesktop", "java.desktop", "src/shims-desktop") // javax.sound.sampled

// Build-time TeaVM plugin that redirects missing JDK members to web.shim.* (see RedirectTransformer).
val plugin = sourceSets.create("plugin")
// Runtime-side implementations of those members; compiled to wasm with the game.
val webshim = sourceSets.create("webshim")
// web.shim code may use APIs that only exist in our java.base shims (e.g. Module.unnamed()).
tasks.named<JavaCompile>(webshim.compileJavaTaskName) {
    dependsOn(shims.classesTaskName)
    options.compilerArgs.addAll(listOf("--patch-module", "java.base=" + shims.output.classesDirs.asPath))
}

dependencies {
    "pluginCompileOnly"("org.teavm:teavm-core:0.16.0")
    "webshimCompileOnly"(files(gameCp))
    "webshimCompileOnly"("org.teavm:teavm-jso-apis:0.16.0")
    "webshimCompileOnly"("org.teavm:teavm-jso:0.16.0")
    "webshimCompileOnly"("org.teavm:teavm-core:0.16.0") // org.teavm.runtime.fs (web.shim.PersistentFileSystem)
    implementation(plugin.output)
    implementation(webshim.output)
    implementation(files(gameCp))
    implementation(shims.output)
    implementation(shimsUnsupported.output)
    implementation(shimsJfr.output)
    implementation(shimsSql.output)
    implementation(shimsManagement.output)
    implementation(shimsDesktop.output)
}

// Sync class initializers (TeaVM patch in teavm-patch/, guard in web.shim.ClinitGuard): read by the patched AsyncMethodFinder
// and by the build plugin, both in this JVM. Remove the line to restore TeaVM's default (every initializer may suspend).
// JSPI (default since iteration 53): blocking calls suspend the real wasm stack through JSPI instead of TeaVM's coroutine
// transformation (patched AsyncMethodFinder + org.teavm.runtime.Fiber, see teavm-patch/README.md). Nothing is async then,
// so the sync-initializer guards are off too. -Pcoroutines builds the coroutine variant (browsers without JSPI).
// The patch classes read these properties once per JVM: build A/B variants with --no-daemon.
val jspi = findProperty("coroutines") == null
if (jspi) {
    System.setProperty("mcweb.jspi", "1")
    System.clearProperty("mcweb.clinitSync")
} else {
    System.clearProperty("mcweb.jspi")
    System.setProperty("mcweb.clinitSync", file("clinit-sync-deny.txt").absolutePath)
}

teavm.wasmGC {
    mainClass = (findProperty("probe") as String?) ?: "web.shim.Boot"
    outputDir = layout.buildDirectory.dir(if (findProperty("probe") != null) "probe" else "web").get().asFile
    obfuscated = false
    // Fast analysis by default: precise analysis did not finish in 87 min on the 8 GB Mac (iteration 30).
    // -PfullAnalysis turns it on (big-memory machines, e.g. the Kaggle build in tools/kaggle/);
    // -PteavmOpt=BALANCED|AGGRESSIVE picks TeaVM's optimisation level (default NONE).
    fastGlobalAnalysis = findProperty("fullAnalysis") == null
    debugInformation = true
    sourceMap = false
    optimization = org.teavm.gradle.api.OptimizationLevel.valueOf((findProperty("teavmOpt") as String?) ?: "NONE")
}

// The mode only reaches TeaVM through a system property; make it a task input so switching it rebuilds the module.
tasks.named("generateWasmGC") { inputs.property("mcwebJspi", jspi) }

// binaryen post-pass after every module build (iteration 53: 31 s on a JSPI module, 148 -> 116 MB, see tools/wasm-opt.sh):
// writes mcweb-opt.wasm, which the page loads when there is no mcweb-full.wasm (falls back to mcweb-spike.wasm). Skipped, and a stale
// mcweb-opt.wasm removed, when wasm-opt is not installed, for probe builds, or with -PnoWasmOpt. Coroutine builds skip it
// unless -PwasmOpt (8 min and ~4 GB there, iteration 51). Up to date while mcweb-opt.wasm is newer than the module.
val wasmOpt = tasks.register("wasmOpt") {
    val dir = layout.buildDirectory.dir("web/wasm-gc").get().asFile
    onlyIf { findProperty("probe") == null }
    doLast {
        val out = File(dir, "mcweb-opt.wasm")
        val src = File(dir, "mcweb-spike.wasm")
        // The page loads mcweb-full.wasm (full-analysis Kaggle build, tools/kaggle/fetch.sh) ahead of this build.
        val full = File(dir, "mcweb-full.wasm")
        if (full.exists() && full.lastModified() < src.lastModified())
            logger.warn("wasmOpt: the page still loads the older mcweb-full.wasm by default; use ?wasm=mcweb-opt for this build, " +
                "or run tools/kaggle/push.sh full=-PfullAnalysis and tools/kaggle/fetch.sh full")
        if (out.exists() && out.lastModified() > src.lastModified()) return@doLast
        out.delete()
        val tool = listOf("/opt/homebrew/bin/wasm-opt", "/usr/local/bin/wasm-opt", "/usr/bin/wasm-opt").firstOrNull { File(it).canExecute() }
        val why = when {
            findProperty("noWasmOpt") != null -> "-PnoWasmOpt"
            tool == null -> "wasm-opt not installed"
            !jspi && findProperty("wasmOpt") == null -> "coroutine build, pass -PwasmOpt"
            else -> null
        }
        if (why != null) { logger.lifecycle("wasmOpt: skipped ($why)"); return@doLast }
        val p = ProcessBuilder("sh", "tools/wasm-opt.sh", "mcweb-opt").directory(projectDir).inheritIO()
        p.environment()["PATH"] = File(tool).parent + ":" + System.getenv("PATH")
        if (p.start().waitFor() != 0) { out.delete(); throw GradleException("wasm-opt failed") }
    }
}
tasks.named("generateWasmGC") { finalizedBy(wasmOpt) }
