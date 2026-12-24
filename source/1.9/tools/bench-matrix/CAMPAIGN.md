# Vesper 2.2 campaign

During integration use only the offline planner and unit checks from this directory.

```
py -3 -B matrix.py --world offline --dry-run
py -3 -B -m unittest discover
```

The active file is `configs.json`. Files under `archive/` are historical fixtures only. Setup paths in fixtures resolve relative to the matrix directory. Historical Vulkan aliases point to the current isolated lineups.

The plan covers five rounds per scenario. Select one scenario per isolated template and batch with `--scenario`. Use normal terrain for normal, fly, menus, particles and soak. Far uses the RD32 template and passive traversal checks. Soak measures 600 seconds. Combat/HUD and multiplayer remain plan-only until the runner has isolated drivers and can verify scene evidence. The F3 overlay alone cannot establish combat. No production account, external server or owner world is part of this plan.

Each arm uses the same test HUD and engine jar for reporting. The vanilla and engine-off controls disable engine modules using the master switch. Engine-on enables taskbudget and frameclock only. FPS Boost is the comparison preset, pending measured selection. VulkanMod pairs use the catalog preset with Sodium and dependents excluded. Standalone Vulkan uses Fabric API and VulkanMod without preset extras. This repository has no separate standalone Vulkan renderer in the harness.

Each attempt requires a fresh screenshot during warmup. Validation-only batches remain separate. Resource sampling starts inside the lock. VRAM is a GPU-wide peak minus idle estimate when available. Missing telemetry is not zero. Analyze each scene with its declared control. The optional alternate baseline writes separate files.
