#!/usr/bin/env bash
# Compile the launcher and run the launcher unit tests that need no 1.6 base installer.
# Vendor jars (FlatLaf, Gson, Fabric Loader) are fetched once into ~/.cache/vesper-dev/vendor.
# UpgradeTest builds the released 2.1 launcher from the tag v2.1 (git fetch --tags).
# PresetTest uses the real mods in ~/.cache/vesper-dev/mods and downloads the preset's missing ones on every run.
# "preset_metadata.py ~/.cache/vesper-dev/mods --check" fetches the whole catalog, so that the optional ones are checked too.
set -euo pipefail
mixed(){ if command -v cygpath >/dev/null; then cygpath -m "$1"; else printf %s "$1"; fi; }
base="$(mixed "$(cd "$(dirname "$0")/.." && pwd)")"
mods="$(mixed "${VESPER_DEV_CACHE:-$HOME/.cache/vesper-dev}/mods")"
V="$(mixed "${VESPER_DEV_CACHE:-$HOME/.cache/vesper-dev}/vendor")"; mkdir -p "$V"
sep=":"; case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) sep=";";; esac
for u in https://repo1.maven.org/maven2/com/formdev/flatlaf/3.6.1/flatlaf-3.6.1.jar \
         https://repo1.maven.org/maven2/com/formdev/flatlaf-fonts-inter/4.1/flatlaf-fonts-inter-4.1.jar \
         https://repo1.maven.org/maven2/com/google/code/gson/gson/2.13.2/gson-2.13.2.jar \
         https://maven.fabricmc.net/net/fabricmc/fabric-loader/0.16.14/fabric-loader-0.16.14.jar; do
  [ -s "$V/$(basename "$u")" ] || curl -fsSL "$u" -o "$V/$(basename "$u")"
done
work="$(mktemp -d)"; raw="$work"; work="$(mixed "$work")"; trap 'rm -rf "$raw"' EXIT
javac --release 21 -proc:none -encoding UTF-8 -nowarn -cp "$V/*" -d "$work/c" "$base"/src/*.java 2>&1 | grep -v '^Note:' || true
# Placeholder scene images (the real ones come from the 1.6 installer in CI) so UI tests can load Look.
IMG="$work/img"; mkdir -p "$IMG"
printf 'import java.awt.image.*;class P{public static void main(String[] a)throws Exception{for(String n:new String[]{"court","pier","rail"})javax.imageio.ImageIO.write(new BufferedImage(8,8,1),"jpg",new java.io.File(a[0],n+".jpg"));}}' > "$IMG/P.java"
java "$IMG/P.java" "$IMG"; rm -f "$IMG/P.java"
tests="${*:-GpuRendererTest TuningTest BoosterTest PresetOptionsTest RenderBackendTest BackendTrialTest LauncherWardrobeTest ModScannerTest ConflictPopupTest RepairGuardTest DamagedProfileTest CrashDoctorTest GameJavaTest BrandingTest UpgradeTest PresetTest}"
for t in $tests; do javac --release 21 -proc:none -nowarn -cp "$work/c$sep$V/*" -d "$work/t" "$base/tests/$t.java"; done
for t in $tests; do
  if [ "$t" = PresetTest ] && [ -z "${TEST_ARGS:-}" ]; then set -- "$mods"; elif [ "$t" = UpgradeTest ]; then set -- "$base/../.."; else set -- ${TEST_ARGS:-}; fi
  java -ea -Dcrash.fixtures="$base/tests/crash-fixtures" -Djava.awt.headless="${HEADLESS:-true}" -cp "$work/t$sep$work/c$sep$base/resources$sep$IMG$sep$V/*" "$t" "$@"
done
echo "Launcher tests passed: $tests"
