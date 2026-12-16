#!/usr/bin/env bash
# Download vendor JARs that are not part of the pinned 1.6 inputs, verified by SHA-256.
# usage: fetch-vendor.sh <vendor-dir>
set -euo pipefail
dir=$1
mkdir -p "$dir"
fetch(){ # name url sha256
  curl -fLsS --retry 3 "$2" -o "$dir/$1"
  echo "$3  $dir/$1" | sha256sum -c - >/dev/null
}
# Inter UI font for the launcher (SIL Open Font License), packaged by FlatLaf.
fetch flatlaf-fonts-inter-4.1.jar https://repo1.maven.org/maven2/com/formdev/flatlaf-fonts-inter/4.1/flatlaf-fonts-inter-4.1.jar 053f7274d6489900e53d4ad397323440428733a41b7fe2f642daf3feb7c730e8
