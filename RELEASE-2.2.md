# Vesper 2.2 · Private candidate notes

This draft describes the source changes since stable v2.1. Packaging and upgrade checks are pending.

## Changelog since 2.1

* The launcher groups settings by task. Profiles can use different Java memory and garbage collection settings. The preset screen explains the suggested choices and offers an undo option.
* Import an existing instance into a new profile, export a Modrinth pack, or manage screenshots and themes from the launcher. Back up worlds before trying the candidate.
* In Preset options or when creating a profile, choose **Sodium + Vesper engine** (default, OpenGL) or **VulkanMod + Vesper engine** (requires a Vulkan 1.2 driver, no shaders or distant terrain). If both renderers are present, Vesper asks which to keep and disables the other before launch. If a mod file cannot be checked completely, Vesper does not start the game until you switch that file off or replace it.
* The **Vesper engine** switch in Settings is on by default per profile. An earlier off choice stays off. Off turns off the whole engine; only its settings screen in the game stays available. On by default does not mean faster. There are no conclusive results yet.
* The mod manager checks for conflicts and offers repair options. The HUD includes Vesper Engine settings and diagnostics for the active rendering setup.
* Mobile build selections drop BadOptimizations from defaults and OptiPainting Reloaded from optional content. This describes new packages only.

## Changes since Preview 13 and limits

If a profile's settings are unreadable, the launcher leaves its files intact and keeps other profiles available.

Both setups enable video settings, lightscan and entityvis. Sodium also enables regionscan, renderstack and entityglow. Task budgeting stays off in both. Every other module stays off, with the reason in `vesper-engine.json` and the settings screen. With both renderers loaded, or neither, only the settings screen runs by default. A module that detects its own failure turns off for the session. `engine=off` in `config/vesper-engine.properties`, or the switch in the settings screen, turns off everything except that screen. Terrain packet budgeting, upload budgeting, latency tracing and Vesper's own terrain rendering stay off.

Vesper's own Vulkan renderer is experimental and off. It is separate from VulkanMod. See [output modes and limitations](source/1.9/hud/VULKAN-BACKEND.md). The private Sodium bridge is excluded from normal builds.

The bundled HUD targets Minecraft Java 1.21.11. Sodium stays included, with its licence notice (owner decisions of 2026-12-24 for desktop and 2026-12-25 for mobile). No performance result or upgrade guarantee accompanies this draft. See the [inventory](THIRD-PARTY.md) and [private RC checklist](source/1.9/BUILD.md#private-22-rc-checklist).
