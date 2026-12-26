#!/usr/bin/env bash
# Build the Windows installer from this source tree.
#
# VESPER_VERSION    launcher version (default 2.2)
# VESPER_PREVIEW_ID when set, build an in-place updater for an existing install
#                   instead of a full installer (no runtime or packs inside).
#
# The pinned 1.6 installer still supplies binary inputs that are not in the
# repository yet: vendor JARs, the bundled Java runtime, the resource packs,
# installer artwork and the game manifests. Only those files are taken from it;
# every class, script and resource that exists here comes from this tree.
set -euo pipefail
root=$(pwd)
version=${VESPER_VERSION:-2.2}
out=$(mktemp -d)
src="$out/pack/source"
here="$root/source/1.9"
mkdir -p "$src" "$out/classes"
if [[ -n "${VESPER_BASE_EXE:-}" && -s "$VESPER_BASE_EXE" ]]; then cp "$VESPER_BASE_EXE" "$out/base.exe"
else curl -fLsS --retry 6 --retry-all-errors --retry-delay 10 https://github.com/Sondrel-x/Vesper/releases/download/v1.6/Vesper-Launcher-Setup-1.6-Windows-x64.exe -o "$out/base.exe"; fi
echo "68afed7107db052c3a216590e5d54828632b34da32e9c6c9c42d165d27e63a6d  $out/base.exe" | sha256sum -c -
7z x -y "$out/base.exe" "-o$out/base" >/dev/null
unzip -q "$out/base/Source.zip" 'vendor/*' 'resources/*' 'installer/Wizard.bmp' 'installer/SetupBanner.bmp' -d "$out/legacy"
# Binary inputs, renamed to Vesper names.
mkdir -p "$src/vendor" "$src/resources" "$src/installer"
for f in "$out/legacy/vendor/"*; do cp "$f" "$src/vendor/$(basename "$f" | sed 's/^sonder-/vesper-/')"; done
(cd "$out/legacy/resources" && find . -type f ! -name 'sonder*' -exec cp --parents {} "$src/resources/" \;)
cp "$out/legacy/installer/"*.bmp "$src/installer/"
bash "$here/tools/fetch-vendor.sh" "$src/vendor"
# Everything else comes from this repository.
cp -r "$here/." "$src/"
python3 - "$root/assets/vesper-logo.png" "$src/installer/Vesper.ico" <<'ICON'
import sys
from PIL import Image
Image.open(sys.argv[1]).convert('RGBA').save(sys.argv[2], sizes=[(n,n) for n in (16,24,32,48,64,128,256)])
ICON
(cd "$src/windows" && x86_64-w64-mingw32-windres -i vesper.rc -O coff -o rsrc_windows_amd64.syso)
javac -encoding UTF-8 --release 21 -proc:none -cp "$src/vendor/*" -d "$out/classes" "$src"/src/*.java
python3 "$here/tools/pack_launcher.py" "$src/windows/Vesper.jar" "$out/classes" "$src/resources" "$src/vendor"
javac --release 21 -proc:none -cp "$src/windows/Vesper.jar" -d "$out/tests" "$here/tests/GameJavaTest.java"
java -ea -cp "$out/tests:$src/windows/Vesper.jar" GameJavaTest "$src/windows/Vesper.jar" "$out/base/runtime/release"
(cd "$src/windows" && GO111MODULE=off GOOS=windows GOARCH=amd64 CGO_ENABLED=0 go build -trimpath -ldflags='-s -w -H windowsgui' -o ../VesperLauncher.exe .)
mkdir -p "$out/pack/upload"
cp -r "$out/base/packs/." "$out/pack/upload/"
cp "$out/base/"'$PROFILE/.sonder-client/game/libraries/net/fabricmc/intermediary/1.21.11/intermediary-1.21.11.jar' "$src/installer/"
(cd "$src" && zip -qr "$out/Source.zip" . -x VesperLauncher.exe windows/Vesper.jar installer/Source.zip 'vendor/*' 'installer/intermediary-*.jar')
cp "$out/Source.zip" "$src/installer/"
cp -r "$out/base/runtime" "$src/installer/runtime-input"
name=Vesper-Launcher-Setup-$version-Windows-x64.exe
sed -i "s@^OutFile .*@OutFile \"$root/$name\"@" "$src/installer/setup.nsi"
installer_flags=("-DVERSION=$version")
if [[ -n "${VESPER_PREVIEW_ID:-}" ]]; then
  installer_flags+=("-DPREVIEW_ID=$VESPER_PREVIEW_ID")
fi
(cd "$src/installer" && makensis "${installer_flags[@]}" -INPUTCHARSET UTF8 -V2 setup.nsi)
7z x -y "$name" "-o$out/verify" >/dev/null
cmp "$src/VesperLauncher.exe" "$out/verify/VesperLauncher.exe"
# Verify the nested game HUD that the installed launcher copies into profiles.
python3 - "$out/verify/VesperLauncher.exe" "$src/resources/vesper-hud.jar" <<'CHECKHUD'
import io, re, struct, sys, zipfile
from pathlib import Path
exe=Path(sys.argv[1]).read_bytes()
expected=Path(sys.argv[2]).read_bytes()
for marker in re.finditer(b'PK\x05\x06', exe):
    end=marker.start()
    size,offset=struct.unpack_from('<II',exe,end+12)
    if end<size+offset: continue
    try:
        with zipfile.ZipFile(io.BytesIO(exe[end-size-offset:end+22])) as archive:
            if 'Vesper.class' not in archive.namelist(): continue
            if archive.read('vesper-hud.jar')!=expected:
                raise SystemExit('Installed launcher contains a stale HUD')
            if any(n.lower().startswith('sonder') for n in archive.namelist()):
                raise SystemExit('Launcher archive still has legacy file names')
            break
    except zipfile.BadZipFile: continue
else: raise SystemExit('Embedded launcher not found')
CHECKHUD
if [[ -z "${VESPER_PREVIEW_ID:-}" ]]; then
  cmp "$src/installer/runtime-input/bin/javaw.exe" "$out/verify/runtime/bin/javaw.exe"
  zip -q -0 "Vesper-$version-Windows-x64.zip" "$name"
else
  test ! -e "$out/verify/runtime"
fi
