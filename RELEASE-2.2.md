# Vesper 2.2 · Private candidate notes

This draft describes Integration 6 source changes since stable v2.1. Packaging and upgrade checks are pending.

## Changelog since 2.1

* The launcher groups settings by task. Profiles can use different Java memory and garbage collection settings. The preset screen explains the suggested choices and offers an undo option.
* Import an existing instance into a new profile, export a Modrinth pack, or manage screenshots and themes from the launcher. Back up worlds before trying the candidate.
* Managed profiles have a rendering choice. OpenGL currently selects Sodium. VulkanMod is an optional alternative that leaves out conflicting mods, including Sodium and Iris. Check the profile summary before switching, especially if you use shaders or distant terrain.
* The mod manager checks for conflicts and offers repair options. The HUD includes Vesper Engine settings and diagnostics for the active rendering setup.
* Mobile build selections drop BadOptimizations from defaults and OptiPainting Reloaded from optional content. This describes new packages only.

## Changes since Preview 13 and limits

If a profile's settings are unreadable, the launcher leaves its files intact and keeps other profiles available.

The candidate adds engine controls for terrain work, frame timing and input diagnostics, plus checks on saved repair records. With Sodium or VulkanMod installed, the engine turns on the modules finished for that setup. Every other module stays off, with the reason in `vesper-engine.json` and the settings screen. With both renderers loaded, or neither, only the settings screen runs by default. A module that detects its own failure turns off for the session. `engine=off` in `config/vesper-engine.properties`, or the switch in the settings screen, turns off everything except that screen. Terrain packet budgeting, upload budgeting, latency tracing and Vesper's own terrain rendering stay off.

Vesper's own Vulkan output is a separate, disabled experiment. OpenGL still draws the game. Vulkan draws terrain in a test window or overlays the game on supported systems. Full overlay can hide menus and other missing content. See [output modes and limitations](source/1.9/hud/VULKAN-BACKEND.md). The private Sodium bridge is excluded from normal builds.

The bundled HUD targets Minecraft Java 1.21.11. Sodium inclusion awaits owner review. No performance result or upgrade guarantee accompanies this draft. See the [inventory](THIRD-PARTY.md) and [private RC checklist](source/1.9/BUILD.md#private-22-rc-checklist).
