# 19.16 desktop preflight | ai-1228-081900-d916

2026-12-28 around 02:21 CST. Hold before launch. The development phase prohibits benchmarks. No runner authorization or GPU lock ownership verified. No policies changed or lock acquired.

- HEAD matched 3a5e82000312268677f7e185651b9a19397db91e. The local combined-work checkout lacked control/state, including builds/hud-3a5e820003-3a5e/vesper-hud.jar. Required SHA256 2511f420d257d8b8aa25d926428202f5459b1092ee786389229567a48e5096a4 remains unverified. Git refused access to the requirements branch under the sandbox identity. Approval request failed.
- Windows reported AC online. NVIDIA reported RTX 5060 at 37.76 C and 5% utilization once. This does not establish idle GPU or thermal clearance. Runner thresholds unavailable. javaw PID 62604 persisted across checks, so game-free state remains unknown.
- Cached fabric.mod.json entries confirmed sodium 0.8.12 and lithium 0.21.4 for mc1.21.11. source/1.9/tools/bench-matrix/analyze.py includes average_fps, low_1_percent and p99_ms. Offline analyzer tests could not start because the cached environment could not access Python 3.12. Capture readiness remains partial.

Provide the runner state and exact HUD to the isolated worker. Recheck hash, guards and exclusive access before authorized functional testing. Verify one window, actual presented frames, stable visuals and OpenGL fallback in a disposable offline world. Reject fallback as a Vulkan sample. Only after explicit benchmark clearance, record idle GPU and warm up both arms, then collect at least three matched pairs of OpenGL and Vesper engine_vulkan with identical JVM, scene, resolution and settings. Exclude VulkanMod. No game launched or performance results collected.
