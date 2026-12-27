#!/usr/bin/env bash
# Build Vesper Engine as its own Fabric mod, separate from the HUD, so Vesper's own performance technology can be
# installed, shipped and benchmarked on its own.
#   build/vesper-engine.jar        mod id vesper_engine: vesper/engine/** (modules) + vesper/render/** (Vesper Render)
#   build/vesper-hud-noengine.jar  the HUD/cosmetics/party mod without any engine code (pair it with vesper-engine.jar)
# The combined build/vesper-hud.jar from build-hud.sh is unchanged (what the launcher ships today).
# Usage: source/1.9/tools/build-engine.sh        (runs build-hud.sh first: same compile, same unit checks)
set -euo pipefail
mixed(){ if command -v cygpath >/dev/null; then cygpath -m "$1"; else printf %s "$1"; fi; }
base="$(mixed "$(cd "$(dirname "$0")/.." && pwd)")"
cache="$(mixed "${VESPER_DEV_CACHE:-$HOME/.cache/vesper-dev}/hud-1.21.11")"
sep=":"; case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) sep=";";; esac
bash "$base/tools/build-hud.sh" "$base/build/vesper-hud.jar"

work="$(mktemp -d)"; work_raw="$work"; work="$(mixed "$work")"; trap 'rm -rf "$work_raw"' EXIT
mkdir -p "$work/all" "$work/engine" "$work/hud"
(cd "$work/all" && jar xf "$base/build/vesper-hud.jar")
res="$base/hud/resources"
engine_mixins=$(cd "$res" && ls vesper-engine.mixins.json vesper-render*.mixins.json)
version=$(node -e 'console.log(require(process.argv[1]).version)' "$res/fabric.mod.json")

# Engine jar: its packages, its mixin configs, its own metadata.
mkdir -p "$work/engine/vesper"
cp -r "$work/all/vesper/engine" "$work/all/vesper/render" "$work/engine/vesper/"
for m in $engine_mixins; do cp "$work/all/$m" "$work/engine/"; done
node -e '
const [v,list]=[process.argv[1],process.argv[2].trim().split(/\s+/)];
console.log(JSON.stringify({schemaVersion:1,id:"vesper_engine",version:v,name:"Vesper Engine",
 description:"Vesper'"'"'s own performance engine: frame-budgeted terrain and light work, GUI world reuse, frame pacing and more. Every module can be switched off.",
 environment:"client",entrypoints:{client:["vesper.engine.EngineReport"]},mixins:list,
 depends:{fabricloader:">=0.18.0",minecraft:"1.21.11",java:">=21"},breaks:{},
 custom:{"vesper:modules":"see vesper-engine.json in the game folder after a launch"}}))' "$version" "$engine_mixins" > "$work/engine/fabric.mod.json"
rm -f "$base/build/vesper-engine.jar"; jar cf "$base/build/vesper-engine.jar" -C "$work/engine" .

# HUD without the engine: drop those packages, mixin configs and the engine entrypoint.
cp -r "$work/all/." "$work/hud/"
rm -rf "$work/hud/vesper/engine" "$work/hud/vesper/render"
for m in $engine_mixins; do rm -f "$work/hud/$m"; done
node -e '
const fs=require("fs");const m=JSON.parse(fs.readFileSync(process.argv[1]));const drop=new Set(process.argv[2].trim().split(/\s+/));
m.mixins=m.mixins.filter(x=>!drop.has(x));delete m.entrypoints;m.suggests=Object.assign({},m.suggests,{vesper_engine:"*"});
fs.writeFileSync(process.argv[3],JSON.stringify(m));' "$res/fabric.mod.json" "$engine_mixins" "$work/hud/fabric.mod.json"
rm -f "$base/build/vesper-hud-noengine.jar"; jar cf "$base/build/vesper-hud-noengine.jar" -C "$work/hud" .

java "$base/tools/CheckEngineJar.java" "$base/build/vesper-engine.jar" "$base/hud/sodium-vulkan"
# Checks: the split is clean in both directions, and the engine's own checks pass against the engine jar alone.
if grep -rlaE "vesper/(engine|render)/" "$work/hud" --include=*.class --include=*.json; then
  echo "HUD-without-engine still references engine classes (listed above); use reflection there." >&2; exit 1; fi
if grep -rlaE "vesper/(hud|cosmetics|party|wardrobe)/" "$work/engine" --include=*.class; then
  echo "Engine references HUD classes (listed above); the engine must stand alone." >&2; exit 1; fi
java -ea -cp "$base/build/vesper-engine.jar$sep$cache/loader.jar$sep$cache/libs/*" vesper.engine.EngineCheck
echo "Built $base/build/vesper-engine.jar ($(jar tf "$base/build/vesper-engine.jar" | wc -l) entries) and vesper-hud-noengine.jar ($(jar tf "$base/build/vesper-hud-noengine.jar" | wc -l) entries)"
