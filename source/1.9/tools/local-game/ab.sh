#!/usr/bin/env bash
# Interleaved A/B benchmark on this PC: A,B,A,B,... with the same world, spin path, length and HUD build.
# usage: ab.sh <setup> <world> <rounds> <labelA> "<propsA>" <labelB> "<propsB>"   (props: "k=v k2=v2", or "-" for none)
# Each round runs both sides once; use >= 5 rounds for decisions. Env SETUP_FILE=<json> uses a custom mod list.
# Env: BENCH_LENGTH (s, default 45), HUD_A / HUD_B (jar per side; default: snapshot of build/vesper-hud.jar),
#      RUN_ARGS_A / RUN_ARGS_B (extra run_local.py arguments for one side, e.g. "--exclude dynamic-fps --exclude particle-core")
# One test instance at a time (run_local.py enforces it); every run is archived under local-game/results.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; base="$(cd "$here/../.." && pwd)"
setup=$1 world=$2 runs=$3 la=$4 pa=$5 lb=$6 pb=$7
cache="${VESPER_DEV_CACHE:-$HOME/.cache/vesper-dev}"; batch="$cache/local-game/batches/$(date +%Y%m%d-%H%M%S)-$la-vs-$lb"
mkdir -p "$batch"
# Snapshot the HUD jar(s) so rebuilding during the batch cannot change what is measured.
cp "${HUD_A:-$base/build/vesper-hud.jar}" "$batch/hud-A.jar"; cp "${HUD_B:-$base/build/vesper-hud.jar}" "$batch/hud-B.jar"
win(){ cygpath -w "$1" 2>/dev/null || echo "$1"; }
common="vesper.bench.auto=25 vesper.bench.length=${BENCH_LENGTH:-45} vesper.bench.path=spin vesper.bench.quit=true"
run(){ local label=$1 jar=$2 props=$3 extra=$4; local args=(); for kv in $common; do args+=(--prop "$kv"); done
  [ "$props" = "-" ] || for kv in $props; do args+=(--prop "$kv"); done
  for attempt in 1 2 3; do   # invalid results (throttled, capped, no row) are repeated, at most 3 attempts
    set +e; py "$here/run_local.py" --setup "$setup" ${SETUP_FILE:+--setup-file "$SETUP_FILE"} --world "$world" --seconds 200 --label "$label" --hud "$(win "$jar")" "${args[@]}" $extra > "$batch/last.txt" 2>&1; rc=$?; set -e
    grep -E "benchmark:|Status|CRASH|Saved results|GPU|refus|skipping" "$batch/last.txt" | tee -a "$batch/log.txt" || true
    if [ $rc -eq 0 ]; then  # collect this batch's own valid rows (never older rows with the same label)
      d=$(sed -n 's/^Saved results to //p' "$batch/last.txt" | tail -1); g=$(sed -n 's/^Running .* in //p' "$batch/last.txt" | tail -1)
      [ -s "$batch/rows.csv" ] || head -1 "$(cygpath -u "$g" 2>/dev/null || echo "$g")/vesper-benchmarks.csv" > "$batch/rows.csv"
      cat "$(cygpath -u "$d" 2>/dev/null || echo "$d")/benchmark-rows.csv" >> "$batch/rows.csv"
    fi
    [ $rc -eq 3 ] || break; echo "  repeating $label (attempt $((attempt+1)))" | tee -a "$batch/log.txt"
  done; }
# ABBA order (A B, B A, A B, ...) so warm-up, clocks and thermal drift do not favour one side.
for i in $(seq 1 "$runs"); do echo "== round $i" | tee -a "$batch/log.txt"
  if [ $((i % 2)) -eq 1 ]; then run "$la" "$batch/hud-A.jar" "$pa" "${RUN_ARGS_A:-}"; run "$lb" "$batch/hud-B.jar" "$pb" "${RUN_ARGS_B:-}"
  else run "$lb" "$batch/hud-B.jar" "$pb" "${RUN_ARGS_B:-}"; run "$la" "$batch/hud-A.jar" "$pa" "${RUN_ARGS_A:-}"; fi
done
[ -s "$batch/rows.csv" ] || { echo "No valid runs in this batch." | tee "$batch/report.txt"; exit 1; }
py "$here/../benchmark_report.py" --compare "$la" "$lb" "$(win "$batch/rows.csv")" | tee "$batch/report.txt"
