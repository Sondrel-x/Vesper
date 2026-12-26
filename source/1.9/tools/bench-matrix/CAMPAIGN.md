# Vesper 2.2 campaign

Use [the frozen protocol](FROZEN.md) for the two renderer comparisons. The exploratory matrix below forces specific modules.

During integration use only the offline planner and unit checks from this directory.

```
py -3 -B matrix.py --world offline --dry-run
py -3 -B -m unittest discover
```

## Night recovery (after clearance)

The campaign requests system wakefulness during preparation and waits. A disturbed round waits 10 minutes before its first replacement and 40 before its second. The saved state timestamp counts time already spent waiting. Q, battery power and the deadline still stop night mode. The morning report includes cooldown history.

On Windows, before pausing Control the campaign starts a separate recovery process and registers it under the current user's Run key as VesperBenchResume-desktop or VesperBenchResume-laptop. The recovery process waits for the campaign lock to close, retries a pending resume and removes the sign-in entry. After power loss it runs at the next sign-in. Keep the checkout and Python installation available until recovery finishes. An existing manual pause is left alone. If recovery cannot run, use `vctl resume --machine desktop` or `vctl resume --machine laptop` for the affected machine.

The Sodium + Lithium + Vesper engine (Vulkan) setup is listed but inactive pending clearance and its own frozen templates.

The active file is `configs.json`. Files under `archive/` are historical fixtures only. Setup paths in fixtures resolve relative to the matrix directory. Historical Vulkan aliases point to the current isolated lineups.

The plan covers five rounds per scenario. Select one scenario per isolated template and batch with `--scenario`. Use normal terrain for normal, fly, menus, particles and soak. Far uses the RD32 template and passive traversal checks. Soak measures 600 seconds. Combat/HUD and multiplayer ignore the world argument. Both use a fresh flat creative loopback server per attempt. Future live runs require VESPER_BENCH_SERVER pointing to a matching vanilla server jar and VESPER_BENCH_EULA=accepted after prior acceptance. Server logs and saves remain under the test cache. Multiplayer teleports 160 blocks every five seconds with 21 husks per stop. Results describe local network handling only.

Combat/HUD uses 21 stationary husks, half-second particle bursts, two-second inventory transitions and inert hotbar changes every four seconds starting at second three. These scripted actions do not measure physical input latency. No production account, external server or owner world is part of this plan.

Each arm uses the same test HUD and engine jar for reporting. The vanilla and engine-off controls disable engine modules using the master switch. Engine-on enables taskbudget and frameclock. The modules that the engine turns on by default (AutoRules.java) are explicitly off in every arm, so this plan does not measure the 2.2 defaults; that needs its own arms. Combat/HUD additionally requires latencyprobe on both sides, so its controls leave the master enabled with optimization modules off. FPS Boost is the comparison preset, pending measured selection. VulkanMod pairs use the catalog preset with Sodium and dependents excluded. Standalone Vulkan uses Fabric API and VulkanMod without preset extras. This repository has no separate standalone Vulkan renderer in the harness.

Each attempt requires a fresh screenshot during warmup. Validation-only batches remain separate. Resource sampling starts inside the lock. VRAM is a GPU-wide peak minus idle estimate when available. Missing telemetry is not zero. Analyze each scene with its declared control. The optional alternate baseline writes separate files.
