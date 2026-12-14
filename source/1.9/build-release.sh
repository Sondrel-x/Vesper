#!/usr/bin/env bash
set -euo pipefail
root=$(pwd)
out=$(mktemp -d)
src="$out/pack/source"
mkdir -p "$src" "$out/classes"
curl -fLsS --retry 3 https://github.com/Sondrel-x/Vesper/releases/download/v1.6/Vesper-Launcher-Setup-1.6-Windows-x64.exe -o "$out/base.exe"
echo "68afed7107db052c3a216590e5d54828632b34da32e9c6c9c42d165d27e63a6d  $out/base.exe" | sha256sum -c -
7z x -y "$out/base.exe" "-o$out/base" >/dev/null
unzip -q "$out/base/Source.zip" -d "$src"
cp -r source/1.9/. "$src/"
/usr/bin/python3 "$src/windows/brand.py" "$src"
(cd "$src/windows" && x86_64-w64-mingw32-windres -i vesper.rc -O coff -o rsrc_windows_amd64.syso)
javac -encoding UTF-8 --release 21 -proc:none -cp "$src/vendor/*" -d "$out/classes" "$src"/src/*.java
python3 - "$out" <<'PY'
import io, re, sys, struct, zipfile
from pathlib import Path
root=Path(sys.argv[1]); src=root/'pack/source'
exe=(root/'base/SonderLauncher.exe').read_bytes()
for match in re.finditer(b'PK\x05\x06',exe):
    end=match.start()
    size,offset=struct.unpack_from('<II',exe,end+12)
    if end-size-offset<0:continue
    try: original=zipfile.ZipFile(io.BytesIO(exe[end-size-offset:end+22]))
    except zipfile.BadZipFile:continue
    if 'Sonder.class' in original.namelist():break
else:raise ValueError('Launcher archive missing')
updates={f.name:f for f in (root/'classes').glob('*.class')}
resources=src/'resources'
updates.update({f.relative_to(resources).as_posix():f for f in resources.rglob('*') if f.is_file()})
with zipfile.ZipFile(src/'windows/Vesper.jar','w',zipfile.ZIP_DEFLATED) as out:
    for info in original.infolist():
        if info.filename in updates or info.filename.lower().startswith('sonder'):continue
        data=original.read(info)
        if info.filename=='META-INF/MANIFEST.MF':
            data=data.replace(b'Main-Class: Sonder',b'Main-Class: Vesper')
            assert b'Main-Class: Vesper' in data
        out.writestr(info,data)
    for name,f in updates.items():out.write(f,name)
PY
(cd "$src/windows" && GO111MODULE=off GOOS=windows GOARCH=amd64 CGO_ENABLED=0 go build -trimpath -ldflags='-s -w -H windowsgui' -o ../VesperLauncher.exe .)
cp -r "$out/base/packs" "$out/pack/upload"
cp "$out/base/"'$PROFILE/.sonder-client/game/libraries/net/fabricmc/intermediary/1.21.11/intermediary-1.21.11.jar' "$src/installer/"
(cd "$src" && zip -qr "$out/Source.zip" . -x VesperLauncher.exe windows/Vesper.jar installer/Source.zip)
cp "$out/Source.zip" "$src/installer/"
cp -r "$out/base/runtime" "$src/installer/runtime-input"
name=Vesper-Launcher-Setup-2.1-Windows-x64.exe
sed -i "s@^OutFile .*@OutFile \"$root/$name\"@" "$src/installer/setup.nsi"
installer_flags=()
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
            break
    except zipfile.BadZipFile: continue
else: raise SystemExit('Embedded launcher not found')
CHECKHUD
if [[ -z "${VESPER_PREVIEW_ID:-}" ]]; then
  cmp "$src/installer/runtime-input/bin/javaw.exe" "$out/verify/runtime/bin/javaw.exe"
else
  test ! -e "$out/verify/runtime"
fi
zip -q -0 Vesper-2.1-Windows-x64.zip "$name"
