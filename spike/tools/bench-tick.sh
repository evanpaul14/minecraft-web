#!/bin/sh
# Server-tick benchmark: reopens the saved world in build/bench-template (a kept Chrome profile, see cdp-run.cjs PROFILE=)
# from a fresh copy, so every run starts from the same chunks and mobs; profiles the worker from 60 s to 180 s after the join
# and prints the [tps] lines. Usage: tools/bench-tick.sh <run-name> [wasm=page default: mcweb-full, else mcweb-opt]  (wasm: ?wasm= page parameter)
set -e
cd "$(dirname "$0")/.."
NAME=$1; WASM=${2:-}
rm -rf "build/bench-$NAME" && cp -R build/bench-template "build/bench-$NAME"
PROFILE="build/bench-$NAME" PAGE="harness/index.html${WASM:+?wasm=$WASM}" VP=1280,720 BOOT_FOR=TitleScreen CLICK_WAIT=600 \
  WAIT_FOR="SelectWorldScreen" CLICK="640,213" \
  WPROF="^log: M0$;^log: M2$" \
  POST="sleep=3;click=640,120;sleep=1;key=Enter;wait=joined the game;sleep=60;eval=console.log('M0');sleep=120;eval=console.log('M2');shot=end" \
  node --max-old-space-size=4096 tools/cdp-run.cjs 300 "build/$NAME" > "build/$NAME.out" 2>&1 || true
rm -rf "build/bench-$NAME"
grep -E "wasm: |joined the game" "build/$NAME.log" | head -3
grep -E "\[tps\]" "build/$NAME.log" | sed 's/.*\[tps\]/[tps]/'
