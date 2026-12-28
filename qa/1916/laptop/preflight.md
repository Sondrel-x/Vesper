# Intel Arc 19.16 preflight, 2026-12-28 around 03:20 CST

Task ai-1228-081902-a916. The development phase prohibits benchmarks and the December 26 decision requires real starts and functional validation first. No game launch or capture. No performance results.

- HEAD 3a5e82000312268677f7e185651b9a19397db91e matched. VesperControl/state/control/state/builds/hud-3a5e820003-3a5e/vesper-hud.jar matched SHA256 2511f420d257d8b8aa25d926428202f5459b1092ee786389229567a48e5096a4.
- Laptop role permits benchmarks, NO-BENCHMARKS absent, control unpaused, travel mode off. Runner heartbeat 09:19:10 UTC reported idle. These checks do not lift the phase hold.
- AC online. No visible java*, Minecraft* processes or legacy .run.lock. Byte 0 of local-game/.gpu.lock locked and released successfully. Recheck before any launch.
- Thermal clearance unknown. WMI denied access (0x80041003). Last guardian.log entry was December 18. Python launcher inaccessible. Escalation requests for WMI and offline sampler, analysis and Vulkan startup tests failed approval. No guard changes.
- Offline inspection found cached Sodium 0.8.12 and Lithium 0.21.4 filenames for Fabric 1.21.11 and HUD classes BenchJoin, BenchWorld, BenchmarkSetup, Benchmark and BenchStats. BenchStats exposes average, low1 and p99Ms. Vulkan start.py accepts log evidence as well as framesShown, so require positive actual framesShown separately. Mod loading, idle GPU capture and end-to-end recording remain unverified.

After thermal clearance and launch authorization, use a disposable offline world with those mods and no VulkanMod. Verify one window, stable visuals, actual presentation and OpenGL fallback. Once measurement holds clear, capture idle GPU and warm both arms, then run at least three matched OpenGL and engine_vulkan pairs with identical JVM, scene, resolution and settings. Exclude fallback from Vulkan results. Retain raw samples for average FPS, 1% low FPS and p99 ms.
