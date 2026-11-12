#!/bin/bash
# Runs on a Kaggle CPU session (4 cores, 31 GB): full-analysis TeaVM build of the spike.
# Usage: build.sh <variant-name> [extra gradle args...]   e.g. build.sh full -PfullAnalysis
# Inputs come from the private dataset made by tools/kaggle/push.sh; outputs go to /kaggle/working.
set -uo pipefail
VARIANT=$1; shift
OUT=/kaggle/working
WORK=/tmp/mcweb
mkdir -p "$WORK" "$OUT"
log() { echo "[$(date -u +%H:%M:%S)] $*" | tee -a "$OUT/steps.log"; }

# Kaggle may or may not unpack archives in a dataset, and the mount path has changed over time: search for either form.
find_input() { find /kaggle/input -name "$1" 2>/dev/null | head -1; }
unpack() { # <archive name> <dest>
  local a; a=$(find_input "$1")
  if [ -n "$a" ] && [ -f "$a" ]; then tar -xzf "$a" -C "$2"; else
    local d; d=$(find_input "${1%.tar.gz}"); [ -n "$d" ] || { log "missing $1"; exit 1; }; cp -r "$d"/. "$2"/; fi
}
# The upload's marker (push.sh): refuse to build a stale dataset version.
if [ -n "${MCWEB_STAMP:-}" ]; then
  st=$(find_input "$MCWEB_STAMP")
  [ -n "$st" ] || { log "dataset is not the version with $MCWEB_STAMP (found: $(find /kaggle/input -name 'stamp-*' | head -3)); stopping"; exit 1; }
  log "sources: $(cat "$st")"
fi
log "unpacking inputs"
mkdir -p "$WORK/mc" "$WORK/spike"
unpack mc-libs.tar.gz "$WORK/mc"
unpack spike-src.tar.gz "$WORK/spike"

log "fetching JDK 25 and Gradle 9.8.2"
cd "$WORK"
curl -sSL -o jdk.tgz "https://api.adoptium.net/v3/binary/latest/25/ga/linux/x64/jdk/hotspot/normal/eclipse" && mkdir -p jdk && tar -xzf jdk.tgz -C jdk --strip-components=1
curl -sSL -o gradle.zip "https://services.gradle.org/distributions/gradle-9.8.2-bin.zip" && unzip -q gradle.zip
export JAVA_HOME=$WORK/jdk PATH=$WORK/jdk/bin:$WORK/gradle-9.8.2/bin:$PATH
java -version 2>&1 | head -1 | tee -a "$OUT/steps.log"

cd "$WORK/spike"
# Mac paths in classpath.txt -> the unpacked copy.
sed -i "s#/Users/evanpaul/Library/Application Support/minecraft#$WORK/mc#" classpath.txt
# -Xss: the default-mode (JSPI, fast analysis) build overflowed the default 1 MB thread stack on Kaggle's x86-64 JVM (2026-11-11).
echo "org.gradle.jvmargs=-Xmx26g -Xss512m -XX:+UseParallelGC" > gradle.properties
export MCWEB_ASYNC_REPORT=$OUT/async-report-$VARIANT.txt

# Memory every minute, top of the TeaVM thread's stack every 10 minutes (shows the phase if the session times out).
( while sleep 60; do echo "$(date -u +%H:%M) $(free -m | awk '/Mem:/ {print $3 " MB used"}')" >> "$OUT/mem-$VARIANT.log"; done ) &
( while sleep 600; do P=$(jcmd | awk '/GradleDaemon/ {print $1}' | head -1)
    [ -n "$P" ] && { echo "=== $(date -u +%H:%M)"; jstack "$P" | grep -A 12 -E '"(Daemon worker|Execution worker)' | head -40; } >> "$OUT/stacks-$VARIANT.log"
  done ) &

log "gradle generateWasmGC $* (variant $VARIANT)"
START=$(date +%s)
# 11.3 h cap so the session (12 h) still saves the logs if the build runs long.
timeout 40700 gradle --no-daemon --console=plain --stacktrace generateWasmGC "$@" > "$OUT/gradle-$VARIANT.log" 2>&1
RC=$?
log "gradle exit $RC after $(( ($(date +%s) - START) / 60 )) min"
grep -E "\[mcweb\]|BUILD|error|Exception" "$OUT/gradle-$VARIANT.log" | head -40 | tee -a "$OUT/steps.log"
W=build/web/wasm-gc
if [ -f $W/mcweb-spike.wasm ]; then
  cp $W/mcweb-spike.wasm "$OUT/mcweb-$VARIANT.wasm"
  [ -f $W/mcweb-spike.wasm.teadbg ] && cp $W/mcweb-spike.wasm.teadbg "$OUT/mcweb-$VARIANT.wasm.teadbg"
  ls -la "$OUT" | tee -a "$OUT/steps.log"
fi
kill %1 %2 2>/dev/null
exit 0
