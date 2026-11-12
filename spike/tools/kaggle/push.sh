#!/bin/bash
# Packs the game jars and the spike sources into a PRIVATE Kaggle dataset and starts one private kernel per build variant.
# Usage: tools/kaggle/push.sh [--no-data] [variant=gradle-args ...]
#   default variants: full="-PfullAnalysis"  aggr="-PfullAnalysis -PteavmOpt=AGGRESSIVE"
# Results: kaggle kernels output <user>/mcweb-build-<variant> -p build/kaggle/<variant>
# The dataset holds Mojang's game code: keep it private, never --public.
set -euo pipefail
cd "$(dirname "$0")/../.."
USER_NAME=$(python3 -c "import json,os;print(json.load(open(os.path.expanduser('~/.kaggle/credentials.json')))['username'])" 2>/dev/null \
  || kaggle config view | awk '/username/ {print $NF}')
DS=mcweb-build-inputs
STAGE=build/kaggle-stage
UPLOAD_DATA=1
# A marker unique to this upload: kernels must not start (or build) until the dataset version holding it is current.
# Without it, a kernel pushed right after `datasets version` mounted the previous version (jfull3 built old sources, 2026-11-11).
STAMP=stamp-$(git rev-parse --short HEAD)-$(date +%s).txt
[ "${1:-}" = "--no-data" ] && { UPLOAD_DATA=0; shift; }
VARIANTS=("$@")
[ ${#VARIANTS[@]} -eq 0 ] && VARIANTS=("full=-PfullAnalysis" "aggr=-PfullAnalysis -PteavmOpt=AGGRESSIVE")

if [ $UPLOAD_DATA = 1 ]; then
  rm -rf "$STAGE/data" && mkdir -p "$STAGE/data"
  MC="$HOME/Library/Application Support/minecraft"
  # Jars relative to the minecraft folder (build.sh rewrites classpath.txt to match).
  sed "s#^$MC/##" classpath.txt | grep -v '^$' > "$STAGE/jars.txt"
  tar -czf "$STAGE/data/mc-libs.tar.gz" -C "$MC" -T "$STAGE/jars.txt"
  tar -czf "$STAGE/data/spike-src.tar.gz" build.gradle.kts settings.gradle.kts clinit-sync-deny.txt classpath.txt \
    src teavm-patch tools/build-teavm-patch.sh build/teavm-repo
  cat > "$STAGE/data/dataset-metadata.json" <<EOF
{"title": "$DS", "id": "$USER_NAME/$DS", "licenses": [{"name": "other"}]}
EOF
  git log -1 --format='%H %s' > "$STAGE/data/$STAMP"
  ls -la "$STAGE/data"
  if kaggle datasets status "$USER_NAME/$DS" >/dev/null 2>&1; then
    kaggle datasets version -p "$STAGE/data" -m "update $(date +%F_%H%M)"
  else
    kaggle datasets create -p "$STAGE/data"   # private unless --public
  fi
  # The file listing is paged (max 200 per page): walk every page.
  has_stamp() {
    local tok="" out
    for _ in $(seq 1 30); do
      out=$(kaggle datasets files "$USER_NAME/$DS" --page-size 200 ${tok:+--page-token "$tok"} 2>/dev/null) || return 1
      grep -q "$STAMP" <<<"$out" && return 0
      tok=$(awk '/^Next Page Token = / {print $5}' <<<"$out")
      [ -n "$tok" ] || return 1
    done
    return 1
  }
  echo "waiting for the dataset version with $STAMP"
  ok=0
  for _ in $(seq 1 120); do
    if has_stamp \
       && kaggle datasets status "$USER_NAME/$DS" 2>/dev/null | grep -qi ready; then ok=1; break; fi
    sleep 15
  done
  [ $ok = 1 ] || { echo "dataset version with $STAMP not current after 30 min; not starting kernels"; exit 1; }
else
  STAMP=   # --no-data: build whatever the dataset holds
fi

for v in "${VARIANTS[@]}"; do
  name=${v%%=*}; args=${v#*=}
  K="$STAGE/kernel-$name"; rm -rf "$K"; mkdir -p "$K"
  cp tools/kaggle/build.sh "$K/build.sh"
  # Script kernels upload only the code file, so the shell script travels inside the Python one.
  python3 - "$K" "$name" "$args" "$STAMP" <<'PY'
import json, sys, pathlib
k, name, args, stamp = sys.argv[1:]
sh = pathlib.Path(k, "build.sh").read_text()
code = f'''import subprocess, pathlib
pathlib.Path("/tmp/build.sh").write_text({sh!r})
subprocess.run(["bash", "/tmp/build.sh", {name!r}] + {args.split()!r}, env=dict(__import__("os").environ, MCWEB_STAMP={stamp!r}))
print(open("/kaggle/working/steps.log").read())
'''
pathlib.Path(k, "run.py").write_text(code)
PY
  cat > "$K/kernel-metadata.json" <<EOF
{"id": "$USER_NAME/mcweb-build-$name", "title": "mcweb build $name", "code_file": "run.py", "language": "python",
 "kernel_type": "script", "is_private": true, "enable_gpu": false, "enable_internet": true,
 "dataset_sources": ["$USER_NAME/$DS"], "competition_sources": [], "kernel_sources": []}
EOF
  kaggle kernels push -p "$K"
done
