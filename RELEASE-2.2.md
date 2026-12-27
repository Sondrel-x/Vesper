# Vesper 2.2 · Private candidate notes

Draft of 2026-12-26 for the changes since stable v2.1. Nothing here is published. No packages have been built or installed for this draft.

## Where 2.2 stands

| Part | State |
| --- | --- |
| Functional gate | Passed after three runs by the owner. The bright square in the sky picture was the moon, a fault of the test. 0 holes were measured. |
| Benchmarks | Not done. There is no performance result for 2.2. |
| Updating from 2.1 and from previews | Tested with made-up profiles, see below. Not tested with the installers. |
| Vesper's own Vulkan renderer | Included in 2.2 with Sodium and Lithium. Hidden pending real starts and the functional gate. OpenGL remains available for recovery. |
| Installers, macOS and mobile packages | No candidate has been built or checked. The workflow for it is written but has never run. |

## Changelog since 2.1

* The launcher groups settings by task. Profiles can use different Java memory and garbage collection settings. The preset screen explains the suggested choices and offers an undo option.
* Import an existing instance into a new profile, export a Modrinth pack, or manage screenshots and themes from the launcher. Back up worlds before trying the candidate.
* In Preset options or when creating a profile, choose **Sodium + Vesper engine** (default, OpenGL) or **VulkanMod + Vesper engine** (requires a Vulkan 1.2 driver, no shaders or distant terrain).
* Vesper never starts the game with both Sodium and VulkanMod. If both would load, it asks which one to keep and switches the other off. If a mod file cannot be checked completely, the game does not start until you switch that file off or replace it.
* The **Vesper engine** switch in Settings is on by default for each profile. An earlier off choice stays off. Off turns off the whole engine. Only its settings screen in the game stays available. On by default does not mean faster.
* The mod manager checks for conflicts and offers repair options. The HUD includes Vesper Engine settings and diagnostics for the active setup.
* Minecraft 1.21.11 runs on Java 21. Vesper refuses to start it with Java 25, where its LWJGL version may crash.
* Mobile build selections drop BadOptimizations from defaults and OptiPainting Reloaded from optional content. This describes new packages only.

## Engine parts per setup

| Part | Sodium + Vesper engine | VulkanMod + Vesper engine |
| --- | --- | --- |
| videosettings, lightscan, entityvis | on | on |
| regionscan, renderstack, entityglow | on | off |
| taskbudget and every other part | off | off |

The reason for every part that is off is in `vesper-engine.json` and on the settings screen. With both renderers loaded, or neither, only the settings screen runs by default. A part that detects its own failure turns itself off for the session. `engine=off` in `config/vesper-engine.properties` does the same as the switch.

VulkanMod is a separate mod and not Vesper's own Vulkan renderer. See [output modes and limitations](source/1.9/hud/VULKAN-BACKEND.md). The private Sodium bridge is left out of normal builds.

## Updating from 2.1 or a preview

Vesper opens the profiles in place. Worlds, packs, game options, profile settings, accounts and outfits stay. The HUD updates itself: a start from Vesper always uses the HUD that comes with the launcher. "Play via Minecraft Launcher" replaces the installed HUD file and keeps the old one as a backup.

* A 2.1 profile gets Sodium + Vesper engine. A preview profile keeps its setup and its engine switch.
* Preset mods are replaced by the 2.2 versions. A preset mod you switched off or removed stays that way, also when its file has a new name. Until the first launch, Content can still show such a mod as on. If a preview already installed the new file and it is on, it stays on.
* Mods you added yourself keep their files and switches. This includes a preset file you replaced with your own under the same old name. If that makes two copies of one mod, the mod check before the launch keeps one and moves the other to disabled-mods.
* A few outfit pieces have a new design. Every 2.1 piece leads to a 2.2 piece.
* The first start works without internet. A preset then says which download is missing, leaves nothing half installed, and works on the next try.
* If a profile's settings are unreadable, the launcher leaves its files alone and keeps the other profiles available.

## Going back to 2.1

**Copy the whole Vesper data folder before you install the candidate. To go back, install 2.1 and restore that copy.**

Without the copy, 2.1 still opens your 2.1 profiles with their worlds, packs, options, settings and accounts, and starts with its own HUD. These limits are in the released 2.1 and cannot be fixed there:

* 2.1 leaves the 2.2 versions of renamed preset mods beside its own, for example two Fabric API files. Its launch check should then report "Multiple installed JARs" (read from the code, not run). Remove the newer file.
* Profiles made in 2.2 are not listed. Their folders stay untouched.
* "Play via Minecraft Launcher" refuses a HUD file installed by 2.2. Move it out of the mods folder.

## Not tested

UpgradeTest creates the 2.1 data with the released 2.1 launcher code. The preview data is written by hand. It does not cover:

* the installers, the in-app updater, cancelling an update and uninstalling
* real sign-ins, the Windows vault and the macOS Keychain
* real mods, real downloads and starting the game after an update
* importing an old `.sonder-client` folder
* a real preview installation
* macOS, Linux, Android and iOS

The HUD targets Minecraft Java 1.21.11. Sodium stays included, with its licence notice in the mobile apps (owner decisions of 2026-12-24 for desktop and 2026-12-25 for mobile). The desktop notice is still open. See the [inventory](THIRD-PARTY.md), the [private RC checklist](source/1.9/BUILD.md#private-22-rc-checklist) and [what the owner still has to decide](source/1.9/rc/README.md).
