plugins {
    java
    id("org.teavm") version "0.16.0"
}

repositories { mavenCentral() }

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
val shimsUnsupported = sourceSets.create("shimsUnsupported") { java.srcDir("src/shims-unsupported") } // sun.misc.*
tasks.named<JavaCompile>(shimsUnsupported.compileJavaTaskName) {
    options.compilerArgs.addAll(listOf("--patch-module", "jdk.unsupported=" + file("src/shims-unsupported").absolutePath))
}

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
    implementation(plugin.output)
    implementation(webshim.output)
    implementation(files(gameCp))
    implementation(shims.output)
    implementation(shimsUnsupported.output)
}

teavm.wasmGC {
    mainClass = "net.minecraft.client.main.Main"
    outputDir = layout.buildDirectory.dir("web").get().asFile
    obfuscated = false
    // Fast feedback while the compat layer is incomplete: the build only needs to reach
    // the dependency-analysis errors, so skip precision and debug output.
    fastGlobalAnalysis = true
    debugInformation = false
    sourceMap = false
    optimization = org.teavm.gradle.api.OptimizationLevel.NONE
}
