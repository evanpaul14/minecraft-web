#!/usr/bin/env bash
# Pass/fail check of the current build (mcweb-opt) after a game update. Needs the dev server: node harness/serve.cjs 8099
# (started here when nothing listens on :8099). Runs tools/session-long.sh (title -> existing bench world, which also exercises
# the new DataFixer upgrade path -> join -> walk -> inventory -> F2 -> save and quit -> reopen) and checks its markers.
set -uo pipefail
cd "$(dirname "$0")/../.."
VER=${1:-$(tr -d '[:space:]' < game-version)}
SRV=
if ! curl -s -o /dev/null http://127.0.0.1:8099/game-version; then node harness/serve.cjs 8099 > build/update/serve.log 2>&1 & SRV=$!; sleep 2; fi
trap '[[ -n $SRV ]] && kill $SRV 2>/dev/null' EXIT
[[ "$(curl -s http://127.0.0.1:8099/game-version)" = "$VER" ]] || { echo "FAIL: dev server reports another version (stale server on :8099?)"; exit 1; }
OUT=build/update/smoke-$VER.txt
tools/session-long.sh "smoke-$VER" mcweb-opt | tee "$OUT"
fail=0
chk() { grep -q "$1" "$OUT" || { echo "FAIL: missing '$1'"; fail=1; }; }
chk "M-play-done"; chk "M-done"; chk "Saving and pausing"
[[ $(grep -c "joined the game" "$OUT") -ge 2 ]] || { echo "FAIL: expected two joins (open + reopen)"; fail=1; }
grep -qE "WAIT timeout|died|drowned" "$OUT" && { echo "FAIL: wait timeout or player died"; fail=1; }
# anything under "-- errors:" is a failure (session-long.sh prints counted lines there)
if [[ -n $(sed -n '/^-- errors:/,$p' "$OUT" | tail -n +2 | grep -v '^$') ]]; then echo "FAIL: errors in the log (see $OUT, build/smoke-$VER.log)"; fail=1; fi
[[ $fail = 0 ]] && echo "SMOKE PASS $VER" || { echo "SMOKE FAIL $VER"; exit 1; }
