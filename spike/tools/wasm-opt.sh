#!/bin/sh
# Optimises the TeaVM output with binaryen's wasm-opt (TeaVM itself builds with optimization = NONE and fastGlobalAnalysis:
# see build.gradle.kts). Writes build/web/wasm-gc/<out>.wasm next to the original; load it with ?wasm=<out> on the page.
# Usage: [IN=mcweb-spike] tools/wasm-opt.sh [out=mcweb-inl] [passes]
# Default passes (iteration 51, ~8 min, ~4 GB RSS): inlining with one-caller inlining capped, then coalesce-locals.
#  - Uncapped one-caller inlining built an 8.6 MB function (V8 limit 7,654,321 bytes); inlining alone left one with 52,750
#    locals (V8 limit 50,000). tools/wasm-funcsizes.cjs checks both after every run.
#  - "-aimfs=30" (also inline every function up to 30 bytes) took 33 min for ~8% more; plain -O2 ran 15 min and wrote nothing.
# Function names are kept (-g) so CPU profiles and stack traces stay readable. Needs wasm-opt >= 120 (brew install binaryen).
set -e
cd "$(dirname "$0")/.."
OUT=${1:-mcweb-inl}
PASSES=${2:--ocimfs=2000 --inlining-optimizing --coalesce-locals}
IN=build/web/wasm-gc/${IN:-mcweb-spike}.wasm   # IN=mcweb-jspi for the JSPI build
t0=$(date +%s)
rm -f "build/web/wasm-gc/$OUT.wasm"
# TeaVM's WasmGC output: GC, reference types, exception handling, js-string builtins (plain imports to binaryen).
wasm-opt "$IN" -o "build/web/wasm-gc/$OUT.wasm" -g --enable-gc --enable-reference-types \
  --enable-exception-handling --enable-bulk-memory --enable-nontrapping-float-to-int --enable-sign-ext \
  --enable-mutable-globals --enable-multivalue --enable-tail-call $PASSES
ls -l "$IN" "build/web/wasm-gc/$OUT.wasm"
echo "wasm-opt $PASSES: $(( $(date +%s) - t0 )) s"
node tools/wasm-funcsizes.cjs "build/web/wasm-gc/$OUT.wasm" 3
