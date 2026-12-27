#!/usr/bin/env bash
# Build the Vesper HUD companion mod (vesper-hud.jar) locally, the same way preview-22.yml does,
# and run its unit checks. Works in Git Bash on Windows and on Linux/macOS.
# Needs: Java 21 (javac, jar), curl, node. Downloads public Mojang/Fabric/Maven artifacts once into
# $VESPER_DEV_CACHE (default ~/.cache/vesper-dev). Never bundles Minecraft: the JAR holds only Vesper code.
# Usage: source/1.9/tools/build-hud.sh [out.jar]     (default: source/1.9/build/vesper-hud.jar, untracked)
# Cosmetic artwork is baked by art/collection.py (needs Pillow+numpy); if it has not been baked
# locally, the baked files are copied from the committed resources/vesper-hud.jar.
set -euo pipefail
mixed(){ if command -v cygpath >/dev/null; then cygpath -m "$1"; else printf %s "$1"; fi; }
base="$(mixed "$(cd "$(dirname "$0")/.." && pwd)")"
out="${1:-$base/build/vesper-hud.jar}"; mkdir -p "$(dirname "$out")"; out="$(mixed "$out")"
cache="$(mixed "${VESPER_DEV_CACHE:-$HOME/.cache/vesper-dev}/hud-1.21.11")"
mkdir -p "$cache/libs"
sep=":"; case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) sep=";";; esac
get(){ [ -s "$2" ] && return 0; curl -fsSL --retry 6 --retry-all-errors --retry-delay 5 "$1" -o "$2.part"; mv -f "$2.part" "$2"; }
fabric=https://maven.fabricmc.net/net/fabricmc
get "$fabric/tiny-remapper/0.12.0/tiny-remapper-0.12.0-fat.jar" "$cache/remap.jar"
get "$fabric/intermediary/1.21.11/intermediary-1.21.11-v2.jar" "$cache/inter.jar"
get "$fabric/fabric-loader/0.18.4/fabric-loader-0.18.4.jar" "$cache/loader.jar"
if [ ! -s "$cache/game.json" ]; then
  curl -fsSL https://piston-meta.mojang.com/mc/game/version_manifest_v2.json -o "$cache/manifest.json"
  url=$(node -e 'const m=require(process.argv[1]);console.log(m.versions.find(v=>v.id==="1.21.11").url)' "$cache/manifest.json")
  get "$url" "$cache/game.json"
fi
get "$(node -e 'console.log(require(process.argv[1]).downloads.client.url)' "$cache/game.json")" "$cache/mc.jar"
node -e '
const g=require(process.argv[1]);const re=/^(com.mojang:(authlib|brigadier|datafixerupper)|org.joml:joml|it.unimi.dsi:fastutil|com.google.guava:guava:|org.slf4j:slf4j-api|com.google.code.gson:gson|org.lwjgl:lwjgl:|org.lwjgl:lwjgl-glfw:|org.lwjgl:lwjgl-opengl:)/;
const s=new Set();for(const l of g.libraries)if(re.test(l.name)&&l.downloads&&l.downloads.artifact)s.add(l.downloads.artifact.url);console.log([...s].join("\n"))' "$cache/game.json" |
  while read -r u; do get "$u" "$cache/libs/$(basename "$u")"; done
get "$fabric/sponge-mixin/0.17.0+mixin.0.8.7/sponge-mixin-0.17.0+mixin.0.8.7.jar" "$cache/libs/mixin.jar"
get "https://repo1.maven.org/maven2/io/github/llamalad7/mixinextras-common/0.4.1/mixinextras-common-0.4.1.jar" "$cache/libs/mixinextras.jar"
get "https://repo1.maven.org/maven2/org/ow2/asm/asm-tree/9.9/asm-tree-9.9.jar" "$cache/libs/asm-tree.jar"  # mixin config plugin API (compile only)
if [ ! -s "$cache/mapped.jar" ]; then
  (cd "$cache" && jar xf inter.jar mappings/mappings.tiny && mv -f mappings/mappings.tiny map.tiny && java -jar remap.jar mc.jar mapped.jar map.tiny official intermediary)
fi
work="$(mktemp -d)"; work_raw="$work"; work="$(mixed "$work")"; trap 'rm -rf "$work_raw"' EXIT
node "$base/tools/stage-engine.cjs" "$work/staged"
bash "$base/tools/sodium-compile.sh" "$base" "$work/sodium.jar"
find "$work/staged/src" "$base/hud/sodium-vulkan" -name '*.java' > "$work/sources.txt"
javac -proc:none --release 21 -encoding UTF-8 -nowarn -cp "$cache/mapped.jar$sep$cache/loader.jar$sep$cache/libs/*$sep$work/sodium.jar" -d "$work/classes" @"$work/sources.txt"
rm -f "$out"
jar cf "$out" -C "$work/classes" .
(cd "$work/staged/resources" && jar uf "$out" fabric.mod.json *.mixins.json assets)  # every mixin config, incl. new ones
if [ ! -d "$base/hud/resources/assets/vesper/cosmetics" ] && [ -s "$base/resources/vesper-hud.jar" ]; then
  mkdir -p "$work/baked" && (cd "$work/baked" && jar xf "$base/resources/vesper-hud.jar" assets/vesper/cosmetics)
  [ -d "$work/baked/assets" ] && jar uf "$out" -C "$work/baked" assets && echo "Cosmetic artwork copied from the committed vesper-hud.jar (not re-baked)."
fi
if ! jar tf "$out" | grep -q '^assets/vesper/cosmetics/catalog.json$'; then
  echo "No cosmetic artwork: hud/resources/assets/vesper/cosmetics is git-ignored and must be baked first." >&2
  echo "  Bake it with: py art/collection.py   (needs Pillow and numpy), or copy that folder from a checkout that has it." >&2
  exit 1
fi
if jar tf "$out" | grep -i sonder; then echo 'legacy names in HUD' >&2; exit 1; fi
java "$base/tools/CheckEngineJar.java" "$out" "$base/hud/sodium-vulkan"
echo "Built $out ($(jar tf "$out" | wc -l) entries)"
# Unit checks that need no running game.
mkdir -p "$work/tests"
javac -proc:none --release 21 -nowarn -cp "$out$sep$cache/libs/*" -d "$work/tests" "$base/hud/tests/FitCheck.java"
java -cp "$work/tests$sep$out$sep$cache/libs/*" vesper.cosmetics.FitCheck
javac -proc:none --release 21 -nowarn -cp "$out$sep$cache/libs/*" -d "$work/tests" "$base/hud/tests/WardrobePrefsCheck.java"
java -cp "$work/tests$sep$out$sep$cache/libs/*" vesper.cosmetics.WardrobePrefsCheck
for t in "$base"/hud/tests/*Test.java; do
  n=$(basename "$t" .java)
  pkg=$(sed -nE 's/^[[:space:]]*package[[:space:]]+([A-Za-z0-9_.]+)[[:space:]]*;.*/\1/p' "$t" | head -n 1)
  if [[ -n "$pkg" ]]; then n="$pkg.$n"; fi
  javac -proc:none --release 21 -nowarn -cp "$out$sep$cache/libs/*" -d "$work/tests" "$t"
  java -ea -cp "$work/tests$sep$out$sep$cache/libs/*" "$n"
done
java -ea -cp "$out$sep$cache/loader.jar$sep$cache/libs/*" vesper.engine.EngineCheck
echo "HUD unit checks passed."
# Reject stale UI bundles before publishing a desktop preview.
jar tf "$out" > "$work/preview.entries"
for entry in vesper/play/PlayMenu.class vesper/play/MenuLookScreen.class vesper/play/mixin/TitleMixin.class vesper/hud/Setup.class vesper/hud/mixin/FireMixin.class vesper/hud/mixin/ShieldMixin.class vesper-branding.mixins.json vesper-play.mixins.json; do
  grep -Fxq "$entry" "$work/preview.entries" || { echo "Missing $entry" >&2; exit 1; }
done
