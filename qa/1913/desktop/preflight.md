# RTX 5060 desktop preflight, 2026-12-28

Task ai-1228-065442-d913. HEAD and origin/codex/preview19-12-renderer both 0d602ab459cef2c7ada42e5e379c0848d514af46. No live start or benchmark. No performance results.

## Reproduction from worktree root

Use Python 3 with a working interpreter (the cached pyenv points at missing Python312, so I used the bundled Codex Python). The local build jar was absent. The runner artifact at the following path had SHA256 CE5319711E7EA73891008EA09F5B211F2F08A78F4DC2545DAFD423AA981829A3. The harness checks class names only. Confirm build provenance before live use.

    $hud = (Resolve-Path ../vc-build-0d602ab459/source/1.9/build/vesper-hud.jar).Path
    python -B source/1.9/tools/vulkan-start/start.py --sodium --hud $hud
    python -B -m unittest discover -s source/1.9/tools/vulkan-start -p test_start.py

Dry run verified pinned Java 21.0.13.1, 84 game files, link checks, HUD class presence and driver compilation. Both plans use MC 1.21.11, Fabric API 0.141.7, Sodium 0.8.12 and Lithium 0.21.4. STOP at Win32_Process CIM inventory (exit 1). javaw present, identity unknown. Approval request failed for elevated dry run. No safe clearance. Combined-work requirements branch read also denied by Git ownership and failed approval. Recheck that document in trusted runner context.

54 of 55 tests passed. Links.test_the_launcher_does_not_copy_it errored before testing protection. test_start.py:295 mocks mods with positional arguments only, run_local.py:677 passes hud by keyword. Update mock to accept hud and rerun in harness lane. EngineCheck left to artwork-equipped runner.

## Evidence and gates

nvidia-smi detected RTX 5060 driver 621.47, spot reading 36.84 C and 19.11 W. This establishes neither sustained thermal clearance nor Vulkan operation. Cached vulkan-start/*/result.txt on December 26 recorded Vulkan 1.4.357. At 16:30 result 5 before world entry, 17:51 result 0 without Sodium, 17:57 Sodium result 3 (picture comparison), 18:42 Sodium result 0 with 21 steps and clean exit but a mod shader warning. No attribution to this revision. Green builds and driver compilation cannot resolve runtime or picture regressions.

1. Use the interactive desktop runner with working CIM, no active game, exclusive runner/game locks and existing power and heat guards cleared. Keep isolated offline test user and seed-8675309 template. Append --run to the dry command only after clearance. Require two clean exits within 300 seconds each, all steps and 14 comparable pictures per arm including terrain.
2. Verify loaded mod versions, OpenGL control and actual Vulkan game presentation on RTX 5060 from fresh logs and vesper-engine.json modules.vkgame. Require shown frames and observe only the game window, no probe. Reject OpenGL fallback (retain reasonsForOpenGl), missing presentation, device loss or visual mismatch. Check safe OpenGL recovery separately. No current runtime verification.
3. bench-matrix/matrix.py:100-106,146-171 treats its Vulkan lineup as VulkanMod excluding Sodium. Do not substitute it. Require a guarded own-renderer pair with runtime checks above, identical scene, resolution, settings, frame cap, JVM and HUD. Separate validation smoke from timing. Warm up each arm then collect three paired runs alternating order, retain raw frame times and synchronized GPU utilization over identical idle intervals. Report per-run average FPS, 1% lows, frame p99 ms and idle GPU utilization with aggregation method. No second GPU in desktop scope.
