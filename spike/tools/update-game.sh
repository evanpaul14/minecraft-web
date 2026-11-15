#!/usr/bin/env bash
# Moves the port to another Minecraft version in checkable stages. Usage:
#   tools/update-game.sh <version> [--build] [--test] [--deploy] [--force]
#   tools/update-game.sh --rollback          back to the version before the last update (game-version in git, extracts kept in build/)
# Stages (each flag includes the ones before it; no flag = report only, nothing in the tree changes):
#   1 fetch   download the jar, the classpath's libraries, the asset index and missing asset objects (what the launcher does)
#   2 diff    build/update/<old>-<new>.md: classes the port names that are gone or changed, renderpearl API, shaders, libraries.
#             Stops here when something blocking changed, unless --force.
#   3 apply   (--build) game-version, classpath.txt, build/jar-extract, build/lib-extract; the Kaggle mcweb-full.wasm is parked
#             (it was built from the old jar; the page then falls back to mcweb-opt); gradle build of the module (~4 min, close Chrome)
#   4 test    (--test) tools/update/smoke.sh: title screen, existing bench world (DataFixer upgrade) opens, joins, walks, saves, reopens
#   5 deploy  (--deploy) tools/deploy-do.sh mcweb-opt, only after the test passed
# After a green run: commit game-version, then (optional) tools/kaggle/push.sh for a new full-analysis build.
set -euo pipefail
cd "$(dirname "$0")/.."
JDK25=${JDK25:-/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home}
MC=${MC_DIR:-"$HOME/Library/Application Support/minecraft"}; export MC_DIR=$MC
OLD=$(tr -d '[:space:]' < game-version)
BUILD=0 TEST=0 DEPLOY=0 FORCE=0 NEW=
for a in "$@"; do case $a in
  --rollback) ROLLBACK=1 ;;
  --build) BUILD=1 ;; --test) BUILD=1 TEST=1 ;; --deploy) BUILD=1 TEST=1 DEPLOY=1 ;; --force) FORCE=1 ;;
  -*) echo "unknown flag $a" >&2; exit 2 ;; *) NEW=$a ;; esac; done

if [[ ${ROLLBACK:-0} = 1 ]]; then
  PREV=$(git show HEAD:spike/game-version 2>/dev/null | tr -d '[:space:]' || true)
  [[ -n $PREV && $PREV != "$OLD" ]] || PREV=$(ls -d build/jar-extract.* 2>/dev/null | head -1 | sed 's#.*jar-extract\.##')
  [[ -n $PREV ]] || { echo "nothing to roll back to"; exit 1; }
  for d in jar-extract lib-extract; do [[ -d build/$d.$PREV ]] && { rm -rf build/$d; mv build/$d.$PREV build/$d; }; done
  # classpath.txt is rebuilt from classpath-artifacts.txt against the old version's JSON
  node -e "
    const fs=require('fs'),os=require('os'),path=require('path');const mc=process.env.MC_DIR,v='$PREV';
    const j=JSON.parse(fs.readFileSync(path.join(mc,'versions',v,v+'.json')));const m=new Map(j.libraries.filter(l=>l.downloads.artifact).map(l=>{const p=l.name.split(':');return [p[0]+':'+p[1]+(p[3]?':'+p[3]:''),l.downloads.artifact.path]}));
    const want=fs.readFileSync('classpath-artifacts.txt','utf8').split('\n').filter(s=>s&&!s.startsWith('#'));
    fs.writeFileSync('classpath.txt',[path.join(mc,'versions',v,v+'.jar'),...want.map(a=>path.join(mc,'libraries',m.get(a)))].join('\n')+'\n')"
  echo "$PREV" > game-version
  [[ -f build/web/wasm-gc/mcweb-full.$PREV.wasm ]] && mv build/web/wasm-gc/mcweb-full.$PREV.wasm build/web/wasm-gc/mcweb-full.wasm
  echo "rolled back to $PREV; rebuild with: JAVA_HOME=$JDK25 gradle generateWasmGC"; exit 0
fi

[[ -n $NEW ]] || { sed -n 2,3p "$0"; exit 2; }
[[ $NEW != "$OLD" ]] || { echo "already on $NEW"; exit 2; }
[[ -x $JDK25/bin/javap ]] || echo "warning: no JDK 25 at $JDK25: the diff has no signature checks and the build will fail (set JDK25=)" >&2

echo "== 1 fetch $NEW"; node tools/update/fetch-game.cjs "$NEW"
echo "== 2 diff $OLD -> $NEW"
mkdir -p build/update
REPORT=build/update/$OLD-$NEW.md
if JAVAP=$JDK25/bin/javap node tools/update/diff-game.cjs "$OLD" "$NEW" "$REPORT"; then :; else
  echo; echo "!! blocking changes (report: $REPORT)"
  [[ $FORCE = 1 ]] || { [[ $BUILD = 1 ]] && { echo "fix the shims/patches, or rerun with --force"; exit 1; }; }
fi
[[ $BUILD = 1 ]] || { echo; echo "report only. Next: tools/update-game.sh $NEW --build"; exit 0; }

echo "== 3 apply + build"
node tools/update/apply-version.cjs "$NEW"
[[ -f build/web/wasm-gc/mcweb-full.wasm ]] && mv build/web/wasm-gc/mcweb-full.wasm build/web/wasm-gc/mcweb-full.$OLD.wasm
rm -f build/web/wasm-gc/mcweb-opt.wasm
echo "(close Chrome and other heavy apps: the build needs ~8 GB)"
JAVA_HOME=$JDK25 gradle generateWasmGC 2>&1 | tee "build/update/build-$NEW.log" | tail -25
[[ -f build/web/wasm-gc/mcweb-opt.wasm ]] || { echo "build did not produce mcweb-opt.wasm: see build/update/build-$NEW.log"; exit 1; }
[[ $TEST = 1 ]] || { echo "built. Next: tools/update-game.sh $NEW --test"; exit 0; }

echo "== 4 smoke test"
tools/update/smoke.sh "$NEW"
[[ $DEPLOY = 1 ]] || { echo "passed. Next: tools/update-game.sh $NEW --deploy (or tools/deploy-do.sh mcweb-opt)"; exit 0; }

echo "== 5 deploy"
tools/deploy-do.sh mcweb-opt
echo "deployed $NEW. Commit game-version; optional: tools/kaggle/push.sh for a full-analysis build."
