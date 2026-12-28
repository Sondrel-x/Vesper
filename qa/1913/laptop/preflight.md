# Intel Arc preflight, 2026-12-28

HEAD and desktop-runner manifest hud-0d602ab459-0d60 both identify 0d602ab459cef2c7ada42e5e379c0848d514af46. The Control state copy of vesper-hud.jar contains vesper/engine/VkGame.class and its measured SHA-256 matches the manifest (ce5319711e7ea73891008ea09f5b211f2f08a78f4dc2545dafd423aa981829a3). No local source/1.9/build. Use the verified artifact directly.

Windows display registry reports Intel Arc Graphics 32.0.101.8991. AC online, laptop benchmarks enabled in project.json, control unpaused, cache NO-BENCHMARKS absent. No java/javaw process observed. The persistent .gpu.lock file exists. Ownership unverified. Require the harness to acquire its byte lock and check the legacy lock at launch. Thermal clearance unverified. No launch or samples. Python unavailable on sandbox PATH and access to the installed launcher directory denied. Host approval failed. Java 21 archive, driver compilation, links, disk and dependency checks remain pending.

## Isolated interactive runner

Cache contains seed-8675309, Sodium 0.8.12 and Lithium 0.21.4 for 1.21.11. From source/1.9/tools/vulkan-start with host Python, verified Java 21 and checksum-checked dependencies including Fabric API, run each step only after the previous passes. Retain existing power, heat and exclusivity checks.

    $hud = "$env:LOCALAPPDATA/VesperControl/state/control/state/builds/hud-0d602ab459-0d60/vesper-hud.jar"
    py start.py --hud $hud
    py start.py --hud $hud --sodium
    py start.py --hud $hud --run
    py start.py --hud $hud --sodium --run

Require offline VesperLocalTest in creative on disposable copies. Inspect all 14 picture pairs, terrain visibility/fade, settings, HUD, memory and crash markers. Confirm Arc device and a single game presenter throughout. Require OpenGL on control and actual Vulkan frames on candidate (vkgame shows the game with Vulkan and engine evidence). Reject probe windows, fallback, missing terrain or shader warnings. Verify recovery to OpenGL separately.

## Measurement gap

All 72 stock bench-matrix/configs.json rows lack vesper.engine.vkgame. VulkanMod rows select another renderer. The split HUD/engine paths also differ from this integrated artifact. Add paired runner support using the same verified HUD, no duplicate engine, Fabric API + Sodium + Lithium on both sides, with only the candidate enabling -Dvesper.engine.vkgame=on. Enforce presenter evidence per run. Exclude VulkanMod. Hold scene, path, resolution, graphics, focus, JVM, power and cooling constant. Discard one warmup per side then alternate three matched pairs. Save raw frame times and time-aligned Arc utilization for a fixed idle interval separately. Report average FPS, 1% low, frame p99 ms and idle GPU percent only for valid samples.

Local Control M15 task snapshot contains 65 done and 5 cancelled, none open. Queue state does not establish gameplay correctness. Roadmap checks still need candidate evidence for Sodium terrain and bounded uploads, one presenter, visual parity across game passes and settings, fallback, functional gate and matched measurements on Intel and NVIDIA. AMD and Linux untested here.
