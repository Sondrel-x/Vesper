## Frozen 2.2 protocol (supersedes the exploratory campaign in CAMPAIGN.md)

Integration is offline only. Keep NO-BENCHMARKS intact. From this directory in PowerShell, preview one discovery pair and check all ten with synthetic evidence in the tests.

```powershell
py -3 -B frozen.py sodium normal | Set-Content -Encoding ascii "$env:TEMP/frozen-pair.json"
py -3 -B matrix.py --world offline --configs "$env:TEMP/frozen-pair.json" --dry-run
py -3 -B -m unittest discover
```

### After owner clearance and freeze only

Keep discovery reports in their original batch under `runs/<attempt>/vesper-engine.json`. Use an absolute batch path so the output directory recorded in `state.json` resolves from any working directory. The generator verifies the scene and valid discovery run there. The only permitted JVM engine override is `vesper.engine=on`, and any recorded file values must be `auto`.

Run independently on RTX 5060 desktop and Core Ultra 9 185H / Arc laptop. For each of sodium (OpenGL default) and vulkanmod (Vulkan), use only Fabric API and that renderer alongside identical frozen HUD and engine jars. No native Vulkan or mesh bridge. Compare within a renderer. Hash all jars, module settings, template, options and Java arguments. Record OS, driver, resolution, heap, AC power mode, initial temperature band and background load. Hold these fixed, including uncapped foreground rendering, warmup, cache preparation and cosmetics. Restore isolated creative tester snapshots before each arm. Never access owner profiles.

Use normal for spin, fly for streaming, far for RD32 terrain traversal, combat-hud for entities, particles and GUI, multiplayer for loopback chunk churn and join (connection start to first playable frame, outside steady state). Use the fixtures in CAMPAIGN.md. Require visual parity screenshots and proof of creative survival, renderer, path and scenario activity. Before live use verify combat actions still work with master off and instrument both arms identically outside the engine for input and join timing. Never enable latencyprobe to rescue a control. Missing coverage stays undecided.

Require coordinator exclusivity and a successful process inventory before every arm, including before server startup. Defer on any owner game, competing test, unknown process state or active lock. Stop scheduling if the owner returns. Never terminate owner processes. These are runner prerequisites, not protections implemented by the generator.

1. Start with one discovery pair per machine, renderer and scene. Only vesper.engine changes. Exclude pilots from inference. Archive both fresh vesper-engine.json files and verify all registered IDs match, off has no active modules and on has reviewed defaults with engagement evidence. Review every refusal and flag failures. Reject overrides, stale evidence or unexplained differences.
2. Supply that exact untouched on report via --report PATH to frozen.py with the same renderer and scene. Freeze the resulting expected set before collecting 12 complete pairs in alternating AB/BA order. Use one matrix batch per comparison. For each ID in the generated on arm's expect_on, regenerate with --report PATH --omit ID for another 12 pairs against full on. Only that switch changes. Reject cascades or fallback changes. Report inactive modules and reasons separately. No fixed module roster.
3. Resume with identical config, hashes and --batch directory using state.json. Retain raw logs, reports, screenshots, telemetry and failed attempts. Exclude interrupted pairs together and replace in the original order in a separate batch if necessary. Repeat for lost focus, thermal throttling, fixture drift or missing proof. Stop after two invalid replacements per slot for diagnosis. Crashes, disconnects and visual defects trigger review immediately and remain in the report. Restart affected comparisons on any build change.

### Preregistered analysis

Record mean and median FPS, 1% and 0.1% lows, frame time variance and p50/p95/p99/p99.9, stalls, GC, CPU/GPU load, peak RAM and VRAM (identify shared memory), software input-to-render p95, join duration and client processing jitter separately from RTT. Missing counters are unavailable. Report every adverse estimate by machine, scene, renderer and module, including uncertain signals.

Primary endpoints are mean FPS, both lows, p99 frame time, p95 input delay, peak RAM/VRAM and multiplayer join and jitter where applicable. Use one log ratio per complete round, control/full for throughput and full/control for costs. Positive means harm from enabling. Use paired Student t intervals on mean log ratios, exponentiate and subtract one. Reserve 5% family error across all planned primary contrasts including ablations on both machines and two looks (two-sided interval error 0.05 / (2 x contrast count), fixed after discovery). Zero or missing denominators and unreliable distribution assumptions stay undecided. Do not use exploratory analyzer labels for release decisions.

Slower if any lower bound exceeds +3%. Neutral only if every applicable interval lies within +/-3%. Beneficial if any upper bound is below -3% and all exclude material harm. Otherwise undecided. For undecided comparisons with usable telemetry add exactly 12 fresh balanced pairs once and recompute on all 24. No further looks. Never average away hardware-specific regressions. Send slower parts for isolation and disable/redesign review.

### Planning allowances per machine

Assume 200 s capture plus 100 s startup, warmup and cooldown and 100 MiB retained per attempt. Each machine needs 10 x 26 = 260 attempts including discovery, about 22 h and 26 GiB plus 20 GiB working space. Add 2 h and 2.35 GiB per active module per scene and renderer, and the same per repeat block. Allow extra space for failed attempts and retained worlds. Rebudget from pilots before expansion. These are estimates only.
