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
  ls -la "$STAGE/data"
  if kaggle datasets status "$USER_NAME/$DS" >/dev/null 2>&1; then
    kaggle datasets version -p "$STAGE/data" -m "update $(date +%F_%H%M)"
  else
    kaggle datasets create -p "$STAGE/data"   # private unless --public
  fi
  echo "waiting for the dataset to be ready"
  for _ in $(seq 1 60); do kaggle datasets status "$USER_NAME/$DS" 2>/dev/null | grep -qi ready && break; sleep 10; done
fi

for v in "${VARIANTS[@]}"; do
  name=${v%%=*}; args=${v#*=}
  K="$STAGE/kernel-$name"; rm -rf "$K"; mkdir -p "$K"
  cp tools/kaggle/build.sh "$K/build.sh"
  # Script kernels upload only the code file, so the shell script travels inside the Python one.
  python3 - "$K" "$name" "$args" <<'PY'
import json, sys, pathlib
k, name, args = sys.argv[1:]
sh = pathlib.Path(k, "build.sh").read_text()
code = f'''import subprocess, pathlib
pathlib.Path("/tmp/build.sh").write_text({sh!r})
subprocess.run(["bash", "/tmp/build.sh", {name!r}] + {args.split()!r})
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
