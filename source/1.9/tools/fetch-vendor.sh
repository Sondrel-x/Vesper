#!/usr/bin/env bash
# Download vendor JARs that are not part of the pinned 1.6 inputs, verified by SHA-256.
# usage: fetch-vendor.sh <vendor-dir>
set -euo pipefail
dir=$1
mkdir -p "$dir"
cache=${VESPER_VENDOR_CACHE:-}
fetch(){ # name url sha256
  if [[ -n "$cache" && -s "$cache/$1" ]] && echo "$3  $cache/$1" | sha256sum -c - >/dev/null 2>&1; then cp "$cache/$1" "$dir/$1"; return; fi
  curl -fLsS --retry 6 --retry-all-errors --retry-delay 10 "$2" -o "$dir/$1"
  echo "$3  $dir/$1" | sha256sum -c - >/dev/null
  if [[ -n "$cache" ]]; then mkdir -p "$cache"; cp "$dir/$1" "$cache/$1"; fi
}
# Inter UI font for the launcher (SIL Open Font License), packaged by FlatLaf.
fetch flatlaf-fonts-inter-4.1.jar https://repo1.maven.org/maven2/com/formdev/flatlaf-fonts-inter/4.1/flatlaf-fonts-inter-4.1.jar 053f7274d6489900e53d4ad397323440428733a41b7fe2f642daf3feb7c730e8
