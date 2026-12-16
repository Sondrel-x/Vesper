# Building Vesper

All builds run in GitHub Actions. `.github/workflows/preview-22.yml` builds a test
preview from the development branch; release workflows publish tagged versions.

## Previews

- Every push to the development branch builds the installers as workflow artifacts.
- Run the workflow by hand (Actions > Vesper 2.2 preview > Run workflow), or push a
  commit whose message contains `[prerelease]`, to also publish a numbered GitHub
  pre-release `v2.2-preview.NN` with direct download links:
  - `Vesper-2.2-Preview-NN.exe` updates an existing install in place (it refuses to
    run without one and ships no runtime, packs or app data).
  - `Vesper-2.2-Preview-NN-Full-Setup.exe` is for a new PC; DMGs for macOS.
- Preview numbers count up from the pre-releases already published.
- Pre-releases are never marked latest, and the in-app updater skips them, so the
  stable release and automatic updates are unchanged.

## Windows (Ubuntu runner)
`VESPER_VERSION=2.2 bash source/1.9/build-release.sh` from the repository root.
Needs Java 21, Go 1.24+, NSIS, p7zip, mingw-w64 and Pillow. Set `VESPER_PREVIEW_ID`
to build an in-place updater for an existing install instead of a full installer.

The script still takes some binary inputs from the pinned 1.6 installer (vendor
JARs, the bundled Java runtime, resource packs, installer artwork and game
manifests). Every class, script and resource that exists in this tree comes from
here. `tools/fetch-vendor.sh` adds JARs that are not in the 1.6 inputs (Inter font),
verified by SHA-256. `tools/pack_launcher.py` builds the self-contained launcher JAR.

## In-game HUD
CI remaps the 1.21.11 client to intermediary names and compiles every file under
`hud/src` against it with Fabric Loader, Sponge Mixin and MixinExtras, then packs
`hud/resources` and the baked art into `resources/vesper-hud.jar`. `hud/tests/FitCheck`
checks headwear, halo and pet placement.

## Wardrobe art
`python3 art/collection.py` bakes textures, meshes (VSM2 format: per-vertex normals
and colours) and thumbnails, and writes contact sheets to `art/previews/`.

## macOS
`macos/package.sh` on macos-15 runners: jlink Java 21 and 25, jpackage, Keychain
helper, ad hoc signing, a launch smoke test and a DMG. `VERSION` and `LABEL` set the
version and file name.

## Accounts
`resources/vesper-public.properties` holds Vesper's public Microsoft application ID.
Owners can override it with `VESPER_MICROSOFT_CLIENT_ID` (`SONDER_MICROSOFT_CLIENT_ID`
is still read). Refresh tokens are encrypted with DPAPI on Windows and the Keychain
on macOS.
