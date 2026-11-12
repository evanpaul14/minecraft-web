#!/bin/bash
# Downloads a Kaggle build (tools/kaggle/push.sh), runs wasm-opt on it and installs it as build/web/wasm-gc/mcweb-full.wasm,
# which the page loads by default (ahead of the local mcweb-opt.wasm; ?wasm=mcweb-opt picks the local build).
# Usage: tools/kaggle/fetch.sh [variant=full]   (an already-downloaded build/kaggle/<variant> is reused)
set -euo pipefail
cd "$(dirname "$0")/../.."
V=${1:-full}
USER_NAME=$(python3 -c "import json,os;print(json.load(open(os.path.expanduser('~/.kaggle/credentials.json')))['username'])" 2>/dev/null \
  || kaggle config view | awk '/username/ {print $NF}')
D=build/kaggle/$V
[ -f "$D/mcweb-$V.wasm" ] || kaggle kernels output "$USER_NAME/mcweb-build-$V" -p "$D"
[ -f "$D/mcweb-$V.wasm" ] || { echo "no mcweb-$V.wasm in $D (see $D/steps.log)"; exit 1; }
grep -m1 'sources:' "$D/steps.log" || echo "WARNING: $D/steps.log names no source commit (built without a push.sh stamp)"
W=build/web/wasm-gc
cp "$D/mcweb-$V.wasm" "$W/mcweb-$V.wasm"
IN=mcweb-$V sh tools/wasm-opt.sh "mcweb-$V-opt"
ln -f "$W/mcweb-$V-opt.wasm" "$W/mcweb-full.wasm"
echo "installed $W/mcweb-full.wasm from $V"
