#!/bin/sh
# Page frame-rate benchmark: reopens the saved world in build/bench-template (as tools/bench-tick.sh), then profiles the page
# (main thread) for two segments: 45 s standing still while the view-distance chunks stream in (M0 -> M1; F1 is tapped twice
# first because the game caps players without input for 60 s at 30 fps), and 60 s walking forward with W held (M1 -> M2,
# new chunks mesh at the edge). Prints fps per segment from the [diag] frame lines and the
# top of each profile. Usage: tools/bench-fps.sh <run-name> [wasm=mcweb-spike] [jsflags]
set -e
cd "$(dirname "$0")/.."
NAME=$1; WASM=${2:-mcweb-spike}
rm -rf "build/bench-$NAME" && cp -R build/bench-template "build/bench-$NAME"
JSFLAGS="$3" PROFILE="build/bench-$NAME" PAGE="harness/index.html?wasm=$WASM" VP=1280,720 BOOT_FOR=TitleScreen CLICK_WAIT=600 \
  WAIT_FOR="SelectWorldScreen" CLICK="640,213" \
  PPROF="^log: M0$;^log: M1$;^log: M2$" \
  POST="sleep=3;click=640,120;sleep=1;key=Enter;wait=joined the game;sleep=10;key=F1;key=F1;eval=console.log('M0');sleep=45;eval=console.log('M1');shot=still;hold=w,60;eval=console.log('M2');shot=walk" \
  node --max-old-space-size=4096 tools/cdp-run.cjs 300 "build/$NAME" > "build/$NAME.out" 2>&1 || true
rm -rf "build/bench-$NAME"
grep -E "wasm: |joined the game" "build/$NAME.log" | head -3
node tools/fps-segments.cjs "build/$NAME.log" M0 M1 M2
for i in 1 2; do [ -f "build/$NAME-pprof$i.txt" ] && sed -n '1,2p;/== self ==/,+15p' "build/$NAME-pprof$i.txt"; done
