# Building Vesper

## Private 2.2 RC checklist

Keep all artifacts private. During integration limit verification to compilation, unit and integration checks and review. Defer installer trials to isolated test users in the packaging phase. Never use the preview workflow as a private packaging shortcut. Manual runs can publish.

State of 2026-12-26. Done:

- [x] Java 21 for the gate, the benchmarks and the game (Zulu 21.0.13.1 for the test runs), see [JAVA-12111.md](JAVA-12111.md).
- [x] Sodium + Vesper engine (OpenGL) is the default. Players can also select VulkanMod + Vesper engine, with one engine switch per profile. Never both renderers: the player chooses before the start, and a mod file that cannot be checked stops it.
- Internal only until real starts and functional checks pass. Sodium + Lithium + Vesper engine (Vulkan) uses the same engine switch and jar. RenderBackend.internalVulkan is off in builds. The launcher checks vesper-vulkan.json before enabling this path and uses OpenGL without a successful device check. The preset policy is in resources/engine-vulkan.properties.
- [x] Functional gate: the owner's third run (run-20261226-113018) is accepted, with 0 holes measured. The bright square in the sky picture was the moon, a fault of the test. See tools/functional-gate/README.md.
- [x] Workflow for the private candidate, `.github/workflows/candidate-22.yml`: only by hand, no publishing step. Written and checked as text, never run.
- [x] Mobile scripts read the 2.2 HUD. Tested with made-up files, no app was built.
- [x] Update from 2.1 and previews, first start without internet and the way back to 2.1, on made-up data: tests/UpgradeTest.java. Its limits are in the [draft notes](../../RELEASE-2.2.md#not-tested).
- The launcher reads `backend.activeRenderer` in `vesper-engine.json` (`opengl`, `vulkanmod` or `engine_vulkan`). When Vesper falls back to OpenGL, `backend.fallbackReason` gives the first reason from `modules.vkgame.reasonsForOpenGl`.

Open. The owner's decisions and manual checks are in [rc/README.md](rc/README.md).

- [ ] Record the candidate commit, build inputs and platform scope with the [draft notes](../../RELEASE-2.2.md). Sodium is decided: it stays on desktop (2026-12-24) and mobile (2026-12-25). Resolve the [outstanding notices](../../THIRD-PARTY.md). Save a per-archive component list including nested jars and runtime licences.
- [ ] Apply rc/version-2.2.patch on the candidate branch (launcher 2.2, mobile 2.2.0). The list of all version places is in rc/README.md. Keep private identifiers outside the stable update feed. Record HUD 0.5.0 and engine metadata separately.
- [ ] Run candidate-22.yml and inspect its artifacts. For the public release later, write a separate 2.2 release workflow. release-21.yml compiles a source folder that no longer exists, and changing it on main starts the 2.1 publication.
- [ ] Run tools/test-launcher.sh and the runner's art-backed HUD and tools/build-engine.sh checks. Archive EngineCheck and CheckEngineJar results with the private bridge disabled. Verify combined versus split contents and the defaults per setup in AutoRules.java. Do not install both forms together.
- [ ] Benchmarks: not done yet, protocol in tools/bench-matrix/FROZEN.md. Until then no claim about speed. Before the release, measure the modules that are on by default: lightscan and entityvis (Sodium, VulkanMod), entityglow, regionscan and renderstack (Sodium). They are on because they are finished and reviewed, not because of a result. In past Intel Arc runs (bench-1218-124142-e3a7, analysis ai-1218-172559-a62a) each of the five had lower 0.1% lows than its baseline. The differences were not significant and the run order was distorted, so those runs show neither a loss nor a gain. taskbudget stays off by default because it changes when terrain packets are applied. entityglow stays off with VulkanMod because the outline check runs only once per entity there.
- [ ] Inspect the Windows x64 full setup and existing-install updater separately. build-release.sh compares the embedded HUD with the build output. Confirm runtime, packs, uninstall and missing-install behavior. Check arm64 and x64 DMGs against macos/package.sh. Track Linux packaging and updater support as missing before release. For mobile use native/package_content.py to compare staged and packaged files.
- [ ] Record signer identity and verification output per artifact. macos/package.sh uses ad hoc signing. Check Developer ID and notarization separately. Verify Windows Authenticode, Android APK and iOS provisioning and signatures where applicable. Record unsigned builds explicitly. tools/pack_launcher.py strips vendor signatures, so verify original inputs before merging.
- [ ] After signing, capture path, size and SHA-256 for every installer, app archive, launcher, embedded HUD, split jar and repair jar. Extract again and compare with the manifest. Check catalog downloads against SHA-512 independently. Retain hashes and logs with the private build.
- [ ] Exercise v2.1 src/ReleaseUpdates.java with offline fixtures. For simulated v2.2 metadata expect Vesper-Launcher-Setup-2.2-Windows-x64.exe or Vesper-2.2-macOS-{arm64,x64}.dmg, exact repository download URL and sha256 digest. Reject drafts, prereleases, wrong URLs and corrupt downloads. Never expose the RC to stable clients.
- [ ] Test clean installs and in-place upgrades from 2.1 and Preview 13 with the real installers, using disposable data. UpgradeTest only covers the launcher's part. Snapshot profiles, account references, worlds, settings and mods. Compare after update, cancellation and rollback. Record OS, previous version, hashes and recovery outcome. Keep actual public updater verification separate and pending authorization.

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
