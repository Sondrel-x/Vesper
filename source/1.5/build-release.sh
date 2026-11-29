#!/usr/bin/env bash
set -euo pipefail
root=$(pwd)
out=$(mktemp -d)
src="$out/pack/source"
mkdir -p "$src" "$out/classes"
curl -fLsS --retry 3 https://github.com/Sondrel-x/Vesper/releases/download/v1.4/Vesper-Launcher-Setup-1.4-Windows-x64.exe -o "$out/base.exe"
echo "cfc62f0a7413d5d1c3f7535fe452c80a3332bdd68d01fd30f05633835739e0b7  $out/base.exe" | sha256sum -c -
7z x -y "$out/base.exe" "-o$out/base" >/dev/null
unzip -q "$out/base/Source.zip" -d "$src"
cp -r source/1.5/. "$src/"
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
for n in ['discord-application-id.txt','sonder-hud.jar','catalog.tsv']:updates[n]=src/'resources'/n
with zipfile.ZipFile(src/'windows/Sonder.jar','w',zipfile.ZIP_DEFLATED) as out:
    for info in original.infolist():
        if info.filename not in updates:out.writestr(info,original.read(info))
    for name,f in updates.items():out.write(f,name)
PY
(cd "$src/windows" && GO111MODULE=off GOOS=windows GOARCH=amd64 CGO_ENABLED=0 go build -trimpath -ldflags='-s -w -H windowsgui' -o ../SonderLauncher.exe .)
cp -r "$out/base/packs" "$out/pack/upload"
cp "$out/base/"'$PROFILE/.sonder-client/game/libraries/net/fabricmc/intermediary/1.21.11/intermediary-1.21.11.jar' "$src/installer/"
(cd "$src" && zip -qr "$out/Source.zip" . -x SonderLauncher.exe windows/Sonder.jar installer/Source.zip)
cp "$out/Source.zip" "$src/installer/"
curl -fLsS --retry 3 https://cdn.azul.com/zulu/bin/zulu21.54.201-ca-jre21.0.13.1-win_x64.zip -o "$out/runtime.zip"
echo "888995f738298e22c34c3e4bf72230573360e4b63a19455ec76c0bf59235a972  $out/runtime.zip" | sha256sum -c -
unzip -q "$out/runtime.zip" -d "$out/jre"
mv "$out"/jre/* "$src/installer/runtime-input"
name=Vesper-Launcher-Setup-1.5-Windows-x64.exe
sed -i "s@^OutFile .*@OutFile \"$root/$name\"@" "$src/installer/setup.nsi"
(cd "$src/installer" && makensis -INPUTCHARSET UTF8 -V2 setup.nsi)
7z x -y "$name" "-o$out/verify" >/dev/null
cmp "$src/SonderLauncher.exe" "$out/verify/SonderLauncher.exe"
cmp "$src/installer/runtime-input/bin/javaw.exe" "$out/verify/runtime/bin/javaw.exe"
zip -q -0 Vesper-1.5-Windows-x64.zip "$name"
