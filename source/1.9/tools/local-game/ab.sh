#!/usr/bin/env bash
# Interleaved A/B benchmark on this PC: A,B,A,B,... with the same world, spin path, length and HUD build.
# usage: ab.sh <setup> <world> <runs> <labelA> "<propsA>" <labelB> "<propsB>"   (props: "k=v k2=v2", or "-" for none)
# Env: BENCH_LENGTH (s, default 45), HUD_A / HUD_B (jar per side; default: snapshot of build/vesper-hud.jar)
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
run(){ local label=$1 jar=$2 props=$3; local args=(); for kv in $common; do args+=(--prop "$kv"); done
  [ "$props" = "-" ] || for kv in $props; do args+=(--prop "$kv"); done
  for attempt in 1 2 3; do   # invalid results (throttled, capped, no row) are repeated, at most 3 attempts
    set +e; py "$here/run_local.py" --setup "$setup" --world "$world" --seconds 200 --label "$label" --hud "$(win "$jar")" "${args[@]}" > "$batch/last.txt" 2>&1; rc=$?; set -e
    grep -E "benchmark:|Status|CRASH|Saved results|GPU|refus|skipping" "$batch/last.txt" | tee -a "$batch/log.txt" || true
    [ $rc -eq 3 ] || break; echo "  repeating $label (attempt $((attempt+1)))" | tee -a "$batch/log.txt"
  done; }
for i in $(seq 1 "$runs"); do echo "== round $i" | tee -a "$batch/log.txt"; run "$la" "$batch/hud-A.jar" "$pa"; run "$lb" "$batch/hud-B.jar" "$pb"; done
py "$here/../benchmark_report.py" --compare "$la" "$lb" "$(win "$cache/local-game/$setup/vesper-benchmarks.csv")" | tee "$batch/report.txt"
