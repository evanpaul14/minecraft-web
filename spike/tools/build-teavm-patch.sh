#!/bin/bash
# Builds a patched teavm-core 0.16.0 (see teavm-patch/README.md) into build/teavm-repo as version 0.16.0-mcweb.
set -euo pipefail
cd "$(dirname "$0")/.."
VER=0.16.0-mcweb
G="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
JAR=$(find "$G/org.teavm/teavm-core/0.16.0" -name 'teavm-core-0.16.0.jar' | head -1)
POM=$(find "$G/org.teavm/teavm-core/0.16.0" -name 'teavm-core-0.16.0.pom' | head -1)
if [ -z "$JAR" ] || [ -z "$POM" ]; then
  echo "teavm-core 0.16.0 not in the Gradle cache yet; run 'gradle help' once with network access first." >&2; exit 1
fi
REPO=build/teavm-repo/org/teavm/teavm-core/$VER
OUT=build/teavm-patch-classes
mkdir -p "$REPO" "$OUT"
CP="$JAR:$(find "$G/org.teavm" -name 'teavm-interop-0.16.0.jar' | head -1):$(find "$G/org.teavm" -name 'teavm-relocated-libs-*0.16.0.jar' | tr '\n' ':')"
javac -nowarn --release 17 -cp "$CP" -d "$OUT" teavm-patch/src/org/teavm/backend/wasm/vtable/WasmGCVirtualTableBuilder.java teavm-patch/src/org/teavm/backend/wasm/generate/classes/WasmGCClassGenerator.java teavm-patch/src/org/teavm/backend/wasm/transformation/CoroutineTransformation.java teavm-patch/src/org/teavm/model/util/AsyncMethodFinder.java teavm-patch/src/org/teavm/runtime/Fiber.java
cp "$JAR" "$REPO/teavm-core-$VER.jar"
(cd "$OUT" && jar uf "../teavm-repo/org/teavm/teavm-core/$VER/teavm-core-$VER.jar" org/teavm/backend/wasm/vtable/*.class org/teavm/backend/wasm/generate/classes/WasmGCClassGenerator*.class org/teavm/backend/wasm/transformation/CoroutineTransformation*.class org/teavm/model/util/AsyncMethodFinder*.class org/teavm/runtime/Fiber*.class)
awk -v v="$VER" 'NR==12 && /<version>/ {sub(/0\.16\.0/, v)} {print}' "$POM" > "$REPO/teavm-core-$VER.pom"
echo "patched teavm-core written to build/teavm-repo ($VER)"

# teavm-classlib patches (as 0.16.0-mcweb; build.gradle.kts swaps it in for every configuration):
# - TSortedStreamImpl.estimateSize: sorted().toList()/toArray() over a sized source overflowed its array.
# - TTemplateCollections: Set.of/Set.copyOf/Map.of/Map.copyOf lookups scanned every element (no usable hash index).
# - TObject: in JSPI mode (Fiber.jspiMode) the sync monitor entry/exit use the blocking ones.
# - TFormatter: %% and %n consumed an argument, so later specifiers read past the argument array (F3 overlay crash).
# - TZipFile: deflated entries end with EOFException unless the raw inflater gets a dummy byte after the data.
CJAR=$(find "$G/org.teavm/teavm-classlib/0.16.0" -name 'teavm-classlib-0.16.0.jar' | head -1)
CPOM=$(find "$G/org.teavm/teavm-classlib/0.16.0" -name 'teavm-classlib-0.16.0.pom' | head -1)
CREPO=build/teavm-repo/org/teavm/teavm-classlib/$VER
COUT=build/teavm-patch-classlib-classes
mkdir -p "$CREPO" "$COUT"
# TObject also needs teavm-platform and the JSO jars.
XCP=$(find "$G/org.teavm" \( -name 'teavm-platform-0.16.0.jar' -o -name 'teavm-jso-0.16.0.jar' -o -name 'teavm-jso-apis-0.16.0.jar' \) | tr '\n' ':')
javac -nowarn --release 17 -cp "$OUT:$CJAR:$CP:$XCP" -d "$COUT" teavm-patch/src/org/teavm/classlib/java/util/stream/impl/TSortedStreamImpl.java teavm-patch/src/org/teavm/classlib/java/util/TTemplateCollections.java teavm-patch/src/org/teavm/classlib/java/util/TFormatter.java teavm-patch/src/org/teavm/classlib/java/util/zip/TZipFile.java teavm-patch/src/org/teavm/classlib/java/lang/TObject.java teavm-patch/src/org/teavm/classlib/java/nio/TByteBuffer.java teavm-patch/src/org/teavm/classlib/java/util/zip/TInflaterInputStream.java
cp "$CJAR" "$CREPO/teavm-classlib-$VER.jar"
(cd "$COUT" && jar uf "../teavm-repo/org/teavm/teavm-classlib/$VER/teavm-classlib-$VER.jar" org/teavm/classlib/java/util/stream/impl/TSortedStreamImpl*.class org/teavm/classlib/java/util/TTemplateCollections*.class org/teavm/classlib/java/util/TFormatter*.class org/teavm/classlib/java/util/zip/TZipFile*.class org/teavm/classlib/java/lang/TObject*.class org/teavm/classlib/java/nio/TByteBuffer.class org/teavm/classlib/java/util/zip/TInflaterInputStream.class)
# Version of the artifact itself only (the first <version> after <artifactId>teavm-classlib); dependencies stay on 0.16.0.
awk -v v="$VER" '/<artifactId>teavm-classlib<\/artifactId>/ {f=1} f && /<version>/ {sub(/0\.16\.0/, v); f=0} {print}' "$CPOM" > "$CREPO/teavm-classlib-$VER.pom"
echo "patched teavm-classlib written to build/teavm-repo ($VER)"
