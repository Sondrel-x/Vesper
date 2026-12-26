# Before the private 2.2 candidate

State of 2026-12-26. Nothing in this folder is part of a build.

## Owner: decisions

1. **Which platforms?** Recommended: Windows and macOS first, mobile later. No workflow builds the 2.2 mobile apps, and their scripts look broken (see below).
2. **Fzzy Config.** Both mobile apps contain it by default. Its licence, section 2, prohibits distributing it or bundling it with code. Ask for written permission, or take it out together with Particle Core, the only catalog mod that lists it as required. Desktop only downloads it.
3. **Notices.** Decide who completes them before anything is handed out. Open in [THIRD-PARTY.md](../../../THIRD-PARTY.md):
   * the desktop launcher's own notices, its vendor jars and the Java runtimes
   * the 19 resource packs in the Windows setup, all with unknown licence
   * mobile: six mods without a notice (ferrite-core, moreculling, zfastnoise, iris, scalablelux, quick-pack) and seven not checked
   * desktop downloads whose project page says all rights reserved, for example simple-voice-chat, voxy and Xaero's maps
4. **Benchmarks.** Is a private candidate fine before they are done? They are needed before the public release.
5. **Version of the candidate.** With version 2.2 the candidate is not offered the final 2.2 by the updater. Everybody who tests it has to install the final version by hand. Recommended, because the candidate is then exactly what will be released.
6. **Signing.** The macOS app is signed ad hoc only and the Android app with a debug key. Keep that for private testing, or get certificates first?

## Owner: checks by hand

Use a test user or a copy of the data, never the only copy.

1. Windows, new PC or new user: full setup, first start, sign in, start both setups, uninstall.
2. Windows, on top of 2.1 and on top of a preview: update, then check profiles, accounts, mods, packs, outfit and one world. Cancel an update once.
3. Go back: install 2.1 and restore the copied data folder.
4. "Play via Minecraft Launcher" after the update.
5. macOS on Apple silicon and Intel: open the app, sign in, start the game.
6. Look at the standalone particles pictures of the functional gate, which its README leaves open.

## Work left before a build

* No 2.2 release workflow exists. `release-21.yml` still compiles `hud/src/sonder`, which is gone. A change to that file on main starts "Publish Vesper 2.1", so write a new one.
* Mobile: `mobile/build.py` and `mobile/native/desktop_content.py` read `source/1.9/resources/sonder-hud.jar`. The file is now `vesper-hud.jar`. Found by reading, not by running a build.
* UpgradeTest is in `tools/test-launcher.sh` but not in `preview-22.yml`. There it needs the tag v2.1 (`git fetch --tags`).
* The functional gate README still says that run-20261226-113018 fails and a new capture is needed. Add the run that passed.

## Version numbers

[version-2.2.patch](version-2.2.patch) is the version change as one separate commit. It is not applied. On the candidate branch run, from the repository root:

    git am source/1.9/rc/version-2.2.patch

The updated launcher code was compiled and passed UpgradeTest with version 2.2. `git am` itself and the mobile builds were not run.

| Place | Now | In the patch |
| --- | --- | --- |
| `source/1.9/src/ReleaseUpdates.java` (window title, updater, launcher_version) | 2.1.99, "2.2 Preview" | 2.2, "2.2" |
| `mobile/build.py` | 2.1.0 | 2.2.0 |
| `mobile/native/android.patch` | 2.1.0, code 10000003 | 2.2.0, code 10000004 |
| `mobile/native/prepare.py` (iOS) | 2.1.0, build 210 | 2.2.0, build 220 |

Change only when 2.2 is published, because they link to published files: `README.md` and `mobile/download/index.html`.

Leave as they are:

* `.github/workflows/preview-22.yml` and the "Preview" name in `installer/setup.nsi`: only for previews
* `RELEASE-2.2-preview.md` and `release-21.yml`: history
* the profile name "Vesper 2.1" and the `render-2.1` backup in `RenderCompatibility.java`: saved on players' computers
* the old names in `installer/installation.nsh`: they find earlier installations
* `distanthorizons <=2.1.99` and Sound Culling 2.1.0 in `PresetMetadata.java`: versions of other mods

Already 2.2: `build-release.sh`, `installer/setup.nsi`, `macos/package.sh`, `windows/vesper.rc` and the network user agent. The HUD has its own version, 0.5.0.
