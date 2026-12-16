#!/bin/bash
set -euo pipefail
cd "$RUNNER_TEMP"
mkdir Vesper.iconset disk
for n in 16 32 128 256 512; do
    for ratio in 1 2; do
        suffix=""
        if [ "$ratio" = 2 ]; then suffix=@2x; fi
        sips -z "$((n*ratio))" "$((n*ratio))" "$GITHUB_WORKSPACE/assets/vesper-logo.png" --out "Vesper.iconset/icon_${n}x${n}${suffix}.png" >/dev/null
    done
done
iconutil -c icns Vesper.iconset
modules=java.se,jdk.crypto.ec,jdk.unsupported,jdk.httpserver,jdk.zipfs,jdk.management,jdk.naming.dns,jdk.charsets,jdk.localedata,jdk.net,jdk.security.auth,jdk.security.jgss,jdk.jfr,jdk.attach,jdk.jsobject
jlink --add-modules "$modules" --strip-debug --no-header-files --no-man-pages --output runtime21
jpackage --type app-image --input stage/input --dest disk --name Vesper --app-version "${VERSION:-2.2}" \
    --mac-package-identifier io.github.sondrel-x.vesper --icon Vesper.icns \
    --runtime-image runtime21 --main-jar Vesper.jar --main-class Vesper
app=disk/Vesper.app/Contents
mv stage/packs "$app/Resources/"
"$JAVA25/bin/jlink" --add-modules "${modules%,jdk.jsobject}" --strip-debug --no-header-files --no-man-pages --output "$app/runtime25"
swiftc -O "$GITHUB_WORKSPACE/source/1.9/macos/VesperVault.swift" -o "$app/MacOS/VesperVault"
codesign --force --deep --sign - disk/Vesper.app
codesign --verify --deep --strict disk/Vesper.app
java="$app/runtime/Contents/Home/bin/java"
"$java" -version
"$app/runtime25/bin/java" -version
"$java" -cp "$app/app/*:stage/tests" MacSmoke
echo "Checking VesperVault"
printf 'sample' | "$app/MacOS/VesperVault" --protect > test.bin
test "$("$app/MacOS/VesperVault" --unprotect < test.bin)" = sample
"$app/MacOS/Vesper" > launcher.log 2>&1 &
pid=$!
echo "Waiting for the launcher to start"
for i in $(seq 1 30); do test -e "$HOME/Library/Application Support/Vesper/launcher.lock" && break; kill -0 "$pid" 2>/dev/null || break; sleep 1; done
cat launcher.log
kill -0 "$pid" || { echo "Launcher exited early"; exit 1; }
test -e "$HOME/Library/Application Support/Vesper/launcher.lock"
jcmd "$pid" Thread.print > threads.txt
grep 'AWT-EventQueue' threads.txt
kill "$pid"
ln -s /Applications disk/Applications
dmg="$GITHUB_WORKSPACE/Vesper-${VERSION:-2.2}${LABEL:-}-macOS-$ARCH.dmg"
# hdiutil sometimes reports "Resource busy" on CI Macs; try again after a pause.
for attempt in 1 2 3 4; do
  hdiutil create -volname Vesper -srcfolder disk -format UDZO -ov "$dmg" && break
  test "$attempt" = 4 && exit 1
  echo "hdiutil busy, retrying in $((attempt*10)) seconds"; sleep $((attempt*10))
done
hdiutil verify "$dmg"
shasum -a 256 "$dmg"
