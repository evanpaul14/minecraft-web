#!/bin/sh
# Longer play session for a build (default: the page's default module): reopens the bench world (build/bench-template),
# walks back and forth holding jump (survival world without cheats: the spawn moves between runs and the player would
# sink and drown in the first lake), opens the inventory, takes an F2 screenshot, saves and quits to the title screen, reopens the world and walks again. Prints the
# checkpoints and the errors. Usage: tools/session-long.sh <run-name> [wasm]
set -e
cd "$(dirname "$0")/.."
NAME=$1; WASM=$2
rm -rf "build/bench-$NAME" && cp -R build/bench-template "build/bench-$NAME"
PROFILE="build/bench-$NAME" PAGE="harness/index.html${WASM:+?wasm=$WASM}" VP=1280,720 BOOT_FOR=TitleScreen CLICK_WAIT=300 \
  WAIT_FOR="SelectWorldScreen" CLICK="640,213" \
  POST="sleep=3;click=640,120;sleep=1;key=Enter;wait=joined the game;sleep=20;shot=join;hold=w+Space,25;hold=s+Space,50;hold=d+Space,30;hold=a+Space,30;hold=w+Space,20;key=e;sleep=3;shot=inv;key=Escape;sleep=2;key=F2;sleep=5;hold=s+Space,40;shot=walked;eval=console.log('M-play-done');eval=mcwebHost.wantRelative=true;eval=document.dispatchEvent(new Event('pointerlockchange'));wait=Saving and pausing;sleep=3;shot=pause;click=640,269;sleep=40;shot=title;click=640,213;sleep=3;click=640,120;sleep=1;key=Enter;wait=joined the game;sleep=30;hold=d+Space,30;shot=reopen;eval=console.log('M-done')" \
  node --max-old-space-size=4096 tools/cdp-run.cjs 300 "build/$NAME" > "build/$NAME.out" 2>&1 || true
rm -rf "build/bench-$NAME"
grep -E "wasm: |joined the game|drowned|died|was slain|fell|Saved screenshot|M-play-done|M-done|WAIT timeout|Saving and pausing" "build/$NAME.log" | cut -c1-200
echo "-- errors:"
grep -iE "EXCEPTION|\[jspi\]|SuspendError|RuntimeError|unreachable|stack overflow|Maximum call stack|worker failed|crash" "build/$NAME.log" | sort | uniq -c | sort -rn | head -20 | cut -c1-240
