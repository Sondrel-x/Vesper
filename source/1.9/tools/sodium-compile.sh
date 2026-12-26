#!/usr/bin/env bash
# Compile-only dependency. Never bundle Sodium classes.
set -eu
base="$1"
out="$2"
IFS=$'\t' read -r _ _ _ file digest url _ < <(awk -F '\t' '$2=="sodium"{print;exit}' "$base/resources/catalog.tsv")
cached="${VESPER_DEV_CACHE:-$HOME/.cache/vesper-dev}/mods/$file"
if [ -s "$cached" ]; then cp "$cached" "$out"; else curl -fsSL --retry 3 "$url" -o "$out"; fi
node -e 'const [file,expected]=process.argv.slice(1); if(require("crypto").createHash("sha512").update(require("fs").readFileSync(file)).digest("hex")!==expected)process.exit(1)' "$out" "$digest"
