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
// -Pjspi: blocking calls suspend the real wasm stack through JSPI instead of TeaVM's coroutine transformation (patched
// AsyncMethodFinder + org.teavm.runtime.Fiber, see teavm-patch/README.md). Nothing is async then, so the sync-initializer
// guards are off too. The patch classes read these properties once per JVM: build A/B variants with --no-daemon.
if (findProperty("jspi") != null) {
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

// -Pjspi only reaches TeaVM through a system property; make it a task input so switching it rebuilds the module.
tasks.named("generateWasmGC") { inputs.property("mcwebJspi", findProperty("jspi") != null) }
