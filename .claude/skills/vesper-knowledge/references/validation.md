# What was checked, 2026-12-30

Linux container, Java 21, no real graphics card.

| Check | Result |
| --- | --- |
| Vesper `build-hud.sh` at 3a5e820 | Passed |
| Launcher tests: GpuRenderer, Tuning, Booster, PresetOptions, BackendTrial, LauncherWardrobe, ModScanner, ConflictPopup, RepairGuard, DamagedProfile, CrashDoctor, GameJava, Branding, RenderBackend | Passed. RenderBackendTest first failed because `user.home` was not a writable scratch folder |
| Fabric examples | Compile on 1.21.11 (Loom 1.14, Gradle 9.2.1, Loader 0.18.4, Fabric API 0.141.1) |
| Fabric examples in a real dedicated server | All mixins applied (`MixinEnvironment.audit()`), stopped at the EULA question as expected |
| Fabric examples in a real client on software rendering | All mixins applied, went on through texture loading |
| Plain Java examples | Self-tests pass with `-ea` |
| `pick_mods.py` against Vesper's own Java rules | Same answer for all 3,600 computers tried |
| `scan_mods.py` on real jars | Found the Sodium and VulkanMod clash |
| Python examples | Self-tests pass. Modrinth and pack examples also ran against the live API |

## Not checked
- Nothing was played in a world. The HUD element, key, packet and fluid widget were not looked at on screen.
- No FPS or latency was measured. No real GPU, Windows, macOS or phone was used.
- UpgradeTest, PresetTest and ThemeTest were not run.
- The live Sodium + engine setup was not started.

## Found on the way
Normal classes in the package named by `mixins.json` crash the game at start, although everything compiles. Only the real start showed it. Always start the game once.
