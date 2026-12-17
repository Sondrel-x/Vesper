#!/usr/bin/env bash
# Vulkan vs Sodium quality/stability queue (fly, particles, 10-minute soak) plus the taskbudget engine A/B.
# Portable: works on any machine with the dev cache (run_local.py prepares it). Run from source/1.9 in Git Bash:
#   bash tools/bench-matrix/queue-quality.sh <path to a HUD jar with the fly scene> [machine-tag]
# Each run waits for a quiet PC (no other Minecraft, 10 min without input) and holds this machine's GPU lock, so
# two machines can run queues at the same time. Batches are named <name>-<machine-tag>; never compare across machines.
set -u
HUD="$1"; TAG="${2:-$(hostname | tr 'A-Z' 'a-z')}"
HERE="$(cd "$(dirname "$0")" && pwd)"; cd "$HERE/../.."
C="${VESPER_DEV_CACHE:-$HOME/.cache/vesper-dev}/local-game"
W="$(cygpath -w "$C/worlds/seed-8675309")"; H="$(cygpath -w "$HUD")"; FW="$C/worlds/seed-8675309-fly"
[ -d "$C/worlds/seed-8675309" ] || { echo "Make the seed world first: run_local.py --setup fps-boost --make-world 8675309"; exit 1; }
quiet(){ bash "$HERE/wait-quiet.sh"; }

if [ ! -d "$FW" ]; then
  quiet; echo "== pre-generating the flight route $(date +%H:%M)"
  py tools/local-game/run_local.py --setup fps-boost --world "$W" --hud "$H" --label fly-pregen --seconds 480 \
    --prop vesper.bench.auto=25 --prop vesper.bench.length=260 --prop vesper.bench.path=fly --prop vesper.bench.flySpeed=4 \
    --prop vesper.bench.quit=true --prop vesper.render=off 2>&1 | grep -E "Benchmark:|fly:|Status exited"
  grep -q "Vesper benchmark fly:" "$C/fps-boost/logs/latest.log" || { echo "PREGEN FAILED"; exit 1; }
  cp -r "$C/fps-boost/saves/vesper-local-test" "$FW"; rm -f "$FW/session.lock"
fi
run(){ # name config world rounds [extra matrix args]
  quiet; echo "== $1 $(date +%H:%M)"
  py tools/bench-matrix/matrix.py --configs "$(cygpath -w "$HERE/$2")" --world "$(cygpath -w "$3")" --hud "$H" --rounds "$4" \
    --gap 12 --batch "$(cygpath -w "$C/matrix/$1-$TAG")" "${@:5}"
}
run vk-fly configs-vk-fly.json "$FW" 5
run vk-particles configs-vk-particles.json "$C/worlds/seed-8675309" 5
run vk-soak configs-vk-soak.json "$C/worlds/seed-8675309" 3 --seconds 760
echo "== all done $(date +%H:%M)"
# Engine A/B (needs a HUD built from codex/engine-taskbudget or later):
#   run task-ab configs-taskbudget.json "$FW" 5
