# Code map

Read at `3a5e820` (`codex/preview19-16-beta-validation`). Paths are in the Vesper repo.

## Launcher, Java 21 and Swing, `source/1.9/src/`
| Job | File |
| --- | --- |
| Profiles, safe saving, supported versions | `source/1.9/src/Engine.java` |
| Game files and starting the game | `source/1.9/src/Game.java` |
| All network access | `source/1.9/src/Net.java` |
| Sign-in and token storage | `source/1.9/src/Accounts.java` |
| Mod download and repair | `source/1.9/src/ModDownload.java`, `source/1.9/src/Catalog.java` |
| Packs in and out | `source/1.9/src/Modpack.java`, `source/1.9/src/ModpackExport.java` |
| Conflicts | `source/1.9/src/ConflictResolver.java`, `source/1.9/src/Compatibility.java`, `source/1.9/src/ModScanner.java`, `source/1.9/src/ModActions.java` |
| Crashes and undo | `source/1.9/src/CrashDoctor.java`, `source/1.9/src/Bisect.java`, `source/1.9/src/RestorePoints.java` |
| Hardware and presets | `source/1.9/src/Hardware.java`, `source/1.9/src/PerformanceChoices.java`, `source/1.9/src/PresetOptions.java`, `source/1.9/src/Tuning.java` |
| Sodium or VulkanMod | `source/1.9/src/RenderBackend.java`, `source/1.9/src/RenderCompatibility.java` |
| Pinned mods with SHA-512 | `source/1.9/resources/catalog.tsv` |

## HUD and engine mod, `source/1.9/hud/src/vesper/`
| Job | File |
| --- | --- |
| Module list, rules, safety | `source/1.9/hud/src/vesper/engine/Modules.java`, `source/1.9/hud/src/vesper/engine/AutoRules.java`, `source/1.9/hud/src/vesper/engine/ModuleGuard.java` |
| Check hook targets before mixing | `source/1.9/hud/src/vesper/engine/HookTargets.java`, `source/1.9/hud/src/vesper/engine/EngineMixinPlugin.java` |
| Budgets and threads | `source/1.9/hud/src/vesper/engine/TaskBudget.java`, `source/1.9/hud/src/vesper/engine/ThreadPlan.java` |
| Pacing | `source/1.9/hud/src/vesper/render/pace/PaceClock.java` |
| Cosmetics | `source/1.9/hud/src/vesper/cosmetics/Cosmetics.java`, `source/1.9/hud/src/vesper/cosmetics/Quality.java` |
| Own Vulkan renderer | `source/1.9/hud/VULKAN-BACKEND.md` |

## Launcher to mod
The launcher passes `-Dvesper.*` properties and files such as `config/vesper-engine.properties`. The mod answers with `vesper-engine.json`. Change both sides together.

## Default-on engine modules
videosettings, lightscan, entityvis (both setups), entityglow, regionscan, renderstack (Sodium only). On means finished and reviewed. It does not mean proven faster.

## Build and test
| Command | Does |
| --- | --- |
| `source/1.9/tools/build-hud.sh` | HUD and engine, compile and unit checks. Run `source/1.9/art/collection.py` first |
| `source/1.9/tools/test-launcher.sh [Test]` | Launcher tests. Run as a normal user, with `user.home` in a scratch folder |
| `source/1.9/tools/benchmark_report.py` | Compare benchmark CSVs, with `--compare A B` |
| `source/1.9/tools/local-game/run_local.py` | Isolated real game |
