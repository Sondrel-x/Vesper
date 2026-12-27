# Windows QA, 2026-12-27

Preview 19.4 at 79f13c4aef09f83f6f2bca8f79a643124a3686bc on codex/preview194-windows-smoke. Launch verification remains open.

## Observed

The bundled resources/vesper-hud.jar lacked PlayMenu. Default stage-engine.cjs plus a temporary title draw marker produced a HUD jar containing PlayMenu and its TitleMixin. JDK 21.0.12.1 reported an archive close exception during compilation despite emitting classes. No artwork was copied or baked.

PlayMenuTest passed with the HUD jar on its own classpath (launcher Look shadows the menu enum on a combined compile). It checked profiles, damaged settings, undo, 270600 sizes and 10242 layouts with extra buttons.

ModScannerTest stopped in duplicateSodium at line 114 and ConflictPopupTest at line 44. Both hit AccessDeniedException in ModActions.validate:244 resolving disposable paths. Neither establishes repair or rollback success.

## Pending

GUI execution approval failed before either start. No visual title, vanilla fallback, combat, or Vulkan window result. No disposable 19.3 installation identified for Nuit, XaeroLib/VulkanMod or updater rollback. No benchmarks, worlds or servers.

## Reproduction

From this directory run `powershell -NoProfile -File .\smoke.ps1` on an authorized Windows desktop with Java 21, Node and the populated vesper-dev cache. This unverified PowerShell adaptation uses the boot.py KnotClient approach and local-game manifest selection for 1.21.11 and Fabric Loader 0.20.1. It omits demo mode to allow Play. It uses only the instrumented HUD, separate offline homes, an empty asset index and both Vulkan probe flags off. The printed cache folder holds each run's launch.args, out.log and err.log.

Expect QA title Play=true then false on draw 100. Inspect the actual screens and secondary windows separately. Forced vanilla checks the session override only. The marker cannot certify pixels, automatic recovery or combat behavior.
