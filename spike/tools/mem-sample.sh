#!/bin/sh
# Samples total RSS (MB) of the headless Chrome started by cdp-run.cjs every 10 s until it exits. Usage: tools/mem-sample.sh out.txt
out=$1; : > "$out"; sleep 20
while pgrep -f remote-debugging-port=9333 >/dev/null; do
  kb=0; for pid in $(pgrep -f 'mcweb-'); do r=$(ps -o rss= -p $pid 2>/dev/null); kb=$((kb + ${r:-0})); done
  top=$(for pid in $(pgrep -f 'mcweb-'); do ps -o rss= -p $pid; done | sort -n | tail -1)
  echo "$(date +%s) total_mb=$((kb / 1024)) largest_mb=$(( ${top:-0} / 1024 ))" >> "$out"; sleep 10
done
