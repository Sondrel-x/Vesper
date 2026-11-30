#!/usr/bin/env bash
set -euo pipefail
cd wardrobe-update
mkdir -p deps api/vesper/cosmetics wear-classes patch-classes
curl -fsSL 'https://piston-meta.mojang.com/mc/game/version_manifest_v2.json' > versions.json
curl -fsSL "$(jq -r '.versions[]|select(.id=="1.21.11").url' versions.json)" > mc.json
fetch(){ curl --retry 3 -fsSL "$1" -o "$2"; }
fetch "$(jq -r .downloads.client.url mc.json)" mc.jar
echo "$(jq -r .downloads.client.sha1 mc.json)  mc.jar" | sha1sum -c -
fetch 'https://maven.fabricmc.net/net/fabricmc/yarn/1.21.11+build.6/yarn-1.21.11+build.6-v2.jar' yarn.jar
fetch https://maven.fabricmc.net/net/fabricmc/intermediary/1.21.11/intermediary-1.21.11-v2.jar inter.jar
fetch https://maven.fabricmc.net/net/fabricmc/tiny-remapper/0.11.2/tiny-remapper-0.11.2-fat.jar tr.jar
unzip -p inter.jar mappings/mappings.tiny > inter.tiny
unzip -p yarn.jar mappings/mappings.tiny > yarn.tiny
java -jar tr.jar mc.jar deps/mc.jar inter.tiny official intermediary --ignoreConflicts
jq -r '.libraries[].downloads.artifact.url' mc.json | grep -E 'authlib|brigadier|datafixer|joml|slf4j-api|guava-[0-9]|fastutil|gson|annotations|jspecify' | (cd deps; xargs -P6 -n1 curl --retry 3 -fsSLO)
fetch https://maven.fabricmc.net/net/fabricmc/sponge-mixin/0.16.5+mixin.0.8.7/sponge-mixin-0.16.5+mixin.0.8.7.jar deps/mixin.jar
for lib in asm asm-commons asm-tree; do fetch "https://repo.maven.apache.org/maven2/org/ow2/asm/$lib/9.8/$lib-9.8.jar" "deps/$lib.jar"; done
echo 'package vesper.cosmetics; public class Wardrobe {public static String styleFor(java.util.UUID id){return null;}}' > api/vesper/cosmetics/Wardrobe.java
echo 'package vesper.cosmetics; public class Closet {public static String slot(String outfit,String group){return "";}}' > api/vesper/cosmetics/Closet.java
python3 headwear.py
javac -proc:none -cp 'deps/*' -d api api/vesper/cosmetics/*.java
javac -proc:none -cp 'deps/*:api' -d wear-classes HeadwearMixin.java Models.java
python3 art.py
javac -proc:none -cp 'deps/*' -d patch-classes Patch.java
for lib in asm asm-commons asm-tree; do (cd patch-classes; jar xf ../deps/$lib.jar); done
rm -rf patch-classes/META-INF patch-classes/module-info.class
jar cfe Update.jar Patch -C patch-classes .
cp -r ../source/1.5/windows native
python3 - <<'PY'
from pathlib import Path
p=Path('native/main.go');s=p.read_text().replace('_ "embed"','"encoding/binary"').replace('//go:embed Sonder.jar\nvar app []byte','')
needle='    sum := sha256.Sum256(app)'
assert s.count(needle)==1
s=s.replace(needle,'''    image, err := os.ReadFile(self)
    if err != nil { return err }
    if len(image)<40 {return fmt.Errorf("Incomplete Vesper installation")}
    end := len(image)-40
    length := binary.LittleEndian.Uint64(image[end+32:])
    if length==0 || length>uint64(end){return fmt.Errorf("Invalid Vesper installation")}
    app := image[end-int(length):end]
    sum := sha256.Sum256(app)
    if !bytes.Equal(sum[:],image[end:end+32]) {return fmt.Errorf("Damaged Vesper installation")}''').replace('"archive/zip"','"archive/zip"\n "bytes"')
p.write_text(s)
PY
(cd native; CGO_ENABLED=0 GOOS=windows GOARCH=amd64 GO111MODULE=off go build -trimpath -ldflags='-s -w -H windowsgui' -o ../VesperEntry.exe .)
convert ../assets/vesper-logo.png -define icon:auto-resize=64,48,32,16 Vesper.ico
bash test.sh
makensis -V2 update.nsi
7z t Vesper-Wardrobe-Fix-Windows-x64.exe >/dev/null
sha256sum Vesper-Wardrobe-Fix-Windows-x64.exe > SHA256SUMS.txt
