# Frozen 2.2 protocol

After clearance only, stage the verified HUD and manually pause Control if installed. Resume Control manually afterwards if appropriate. Replace COMMIT twice on both machines.

    $d="$HOME\.cache\vesper-dev\bench-COMMIT"; if(!(Test-Path "$d\source")){git -C "$HOME\Projects\Vesper" fetch -q origin; git -C "$HOME\Projects\Vesper" worktree add -q --detach $d COMMIT}; powershell -NoProfile -ExecutionPolicy Bypass -File "$d\source\1.9\tools\bench-matrix\bench.ps1" -Phase night -Until 08:00

This supersedes the exploratory campaign. Integration permits tests and dry-runs only. Keep NO-BENCHMARKS intact.

## Freeze record

Copy this record into each machine's evidence folder and fill every pending item before live use. Do not substitute a laptop build or the gate rebuild. Transfer the published desktop jar unchanged.

| Input | Frozen value or evidence required |
|---|---|
| Engine and HUD source | 7e24bd19c3206a79ea8e91dcea79714c3177db2e |
| Tools commit | Pending final tools commit based on 8a2ad0d. Record git rev-parse HEAD on both machines and require equality with state.toolsCommit |
| vesper-hud.jar | hud-7e24bd19c3-82ab, SHA-256 acb9956f8c360726e84b15e65f46c19ad2f50b73f402c102787a13e694562c5f |
| Player Java | 21.0.13.1 |
| World | Pending state.identity.worldSha256 per fixture, including loopback descriptor |
| Runtime | Minecraft 1.21.11 client, server where applicable, Fabric Loader, Fabric API, Sodium or VulkanMod. Record exact versions and each file SHA-256 with Get-FileHash before clearance. Pending archived manifest |
| Gate evidence folder | Pending absolute path to owner's archived gate results and retained jar. Record its raw hash and comparison output |


AutoRules.java requires lightscan and entityvis on both setups plus entityglow, regionscan and renderstack on Sodium. Attempt discovery first. Each cell needs its own valid discovery before A. Fly must prove lightscan and combat-hud must prove entityvis and applicable renderstack. Elsewhere only exact "awaiting light chunks" or explicit all-zero entityvis/renderstack counters while on qualify as no work. Review each named scene and no_work list in state.json. Missing defaults, failed modules and pending hooks invalidate discovery. No-work modules cannot be isolated there.


Frozen runs use the player Java 21 build (21.0.13.1). Matrix removes VESPER_TEST_JAVA from the runner environment so run_local uses its verified player archive. The far scene requires javac 21+ on PATH to compile its helper. Check the required build in dry-run output. Each state.json attempt carries javaVersion from the runner banner. Missing evidence or another build including Java 25 disqualifies a row. Keep legacy batches separate. Only accept fresh engine reports with boolean finalReport=true.

### After owner clearance and freeze only

Keep the same Git HEAD, HUD jar and original template. state.json records sourceCommit, hudSha256 and worldSha256 (relative paths and file contents, or generated fixture ID, seed descriptor and server hash for loopback). Keep discovery reports in their original batch under `runs/<attempt>/vesper-engine.json`. Use an absolute batch path so the output directory recorded in `state.json` resolves from any working directory. The generator verifies the scene and valid discovery run there. The only permitted JVM engine override is `vesper.engine=on`, and any recorded file values must be `auto`.

Run independently on RTX 5060 desktop and Core Ultra 9 185H / Arc laptop. For each of sodium (OpenGL default) and vulkanmod (Vulkan), use only Fabric API and that renderer alongside identical frozen combined HUD jars. No native Vulkan or mesh bridge. Compare within a renderer. Hash all jars, module settings, template, options and Java arguments. Record OS, driver, resolution, heap, AC power mode, initial temperature band and background load. Hold these fixed, including uncapped foreground rendering, warmup, cache preparation and cosmetics. Restore isolated creative tester snapshots before each arm. Never access owner profiles.

Use normal for spin, fly for streaming, far for RD32 terrain traversal, combat-hud for entities, particles and GUI, multiplayer for loopback chunk churn and join (connection start to first playable frame, outside steady state). Use the fixtures in CAMPAIGN.md. Require visual parity screenshots and proof of creative survival, renderer, path and scenario activity. Before live use verify combat actions still work with master off. Never enable latencyprobe to rescue a control. Missing coverage stays undecided.
## Start from this directory on each machine

During integration use only the first line. After clearance use -Phase night -Until 08:00 to resume across nights. The end time is the next occurrence in local time. The runner reserves seven minutes before starting each pair. Missing normal and RD32 templates use the isolated seed creator. Fly starts from a separate copy of normal. Server consent is stored in frozen-22/server-consent.txt. Pass -EulaAccepted only after accepting to change a previous no. The other lines are for separate approved steps after the hold ends.

```powershell
.\bench.ps1 -Phase check -DryRun
.\bench.ps1 -Phase check -EulaAccepted
.\bench.ps1 -Phase short -EulaAccepted
.\bench.ps1 -Phase A -EulaAccepted
.\bench.ps1 -Phase report
```

Use -EulaAccepted only to confirm existing acceptance of the server EULA. Alternatively set VESPER_BENCH_EULA=accepted in the calling environment. After consent (y or yes within 60 seconds), night mode downloads the official server using Mojang metadata and verifies its SHA-1. Use -Server for an existing copy. The fixture binds loopback only and the runner uses VesperLocalTest. Stage seed-8675309, seed-8675309-fly and seed-8675309-rd32 under local-game/worlds. Far requires the runner's RD32 marker. Supply -Jar or stage the published copy under %LOCALAPPDATA%\VesperControl\state. Compare against retained gate evidence with py -3 -B compare_jars.py PUBLISHED GATE before clearance. The dry run checks templates only. Check performs live input checks without launching. Leave NO-BENCHMARKS intact and wait for clearance.

Press Q in the console to pause at a pair boundary. Repeat the same line to continue. Inspect local-game/frozen-22 for state, archived attempts and summaries. Check screenshots, no_work, active defaults, combat with engine off, server logs, thermal stability and focus before accepting results. After clearance night mode starts A automatically for cells with valid discovery. Short uses four balanced pairs per cell to estimate noise. Keep these independent of A. The first valid on report locks the default roster. Permitted idle counters may change on later arms. The low-tail and average-stall heuristics remain in state as stutter flags. Independent disturbance and integrity checks still apply.

Night mode automatically resumes disturbed pairs. Failed pairs are also replaced. Open cells get another turn after the list. Resume excludes both arms of the affected round, keeps the old evidence and original status in excluded, and repeats that round in its original order. Two replacements maximum. An engine-on failure blocks a faster verdict pending review. See reasons.json, power.log and report.txt. Diagnose crashes, disconnects, visual defects and wrong Java before restarting. Archive the whole campaign and restart fresh after any input or tools change. Never edit evidence in place.

## Analysis and time budget

Four primary endpoints determine each computer, renderer and scene verdict. Use control/full for mean FPS and 1% low and full/control for p99 ms and peak sampled working set MiB. Positive means harm. paired.json gives lower, estimate and upper percentages from exponentiated paired mean log Student t intervals. Reserve two looks and 360 contrasts (two machines times four endpoints times ten A and up to 35 B cells). Two-sided error per interval is 0.05 / 720. Review log-ratio assumptions before accepting results. Treat unreliable comparisons as undecided.

Choose the first even n from 12 through 48 whose approximate 80% detectable increase is at most 3%, capped at 48. Use exp((corrected t critical + 0.842) times largest pilot log SD / sqrt(n)) minus one. Four pairs give uncertain noise estimates. Report the actual planning threshold even when above 3%. Slower if any lower bound exceeds 3%. Faster if any upper bound is below -3% and all exclude material harm. Speed verdicts use only FPS, 1% low and p99 frame time. No relevant speed difference requires all three intervals inside +/-3%. Report memory separately. Otherwise undecided. Missing, zero or constant ratios cannot establish equivalence. For an undecided complete first look add exactly n balanced pairs once and recompute on 2n. Run py -3 -B paired.py BATCH --planned N to inspect a locked cell. Review slower or persistently undecided cells for subsequent isolation using frozen.py --report PATH --omit ID, excluding videosettings and inactive modules.

Secondary control/full medians include 0.1% low, p99.9, GC, CPU, GPU, estimated VRAM, stalls and join time where supplied. Null means unavailable. The frozen HUD may lack stalls and joinMs. A stutter flag is separate from a stall count. Input latency is not measured. Keep latencyprobe off.

Planning only, per machine. Allow 25 s warmup, 45 s capture, 12 s gap and 68/98 s overhead for desktop/laptop. Short updates A estimates from local elapsed arm times.

| Stage | Arms | Desktop | Laptop |
|---|---:|---:|---:|
| Short | 80 | 3 h 20 min | 4 h |
| A first look | 240-960 | 10-40 h | 12-48 h |
| One additional look per undecided cell | 24-96 | 1-4 h | 1.2-4.8 h |

Reserve 100 MiB per arm plus 20 GiB working space and world copies.

## Desktop plan for three nights (local dates, pending clearance)

Budget 00:00 to 08:00 per session. These are estimates, with no measurements yet.
Each row covers normal, fly, combat/HUD, multiplayer and far in that priority order.
Complete discovery and the first look for the priority comparison before moving on.

| Night starting | Paired comparison | Discovery + minimum first look |
|---|---|---|
| 2026-12-30 | Sodium + Lithium + engine, Vesper Vulkan vs OpenGL | 6 h 40 min |
| 2026-12-31 | Sodium OpenGL, engine on vs off | 6 h 40 min |
| 2027-01-01 | VulkanMod, engine on vs off | 6 h 40 min |

This is a proposed order. The current launcher interleaves the two on/off setups.
Vesper Vulkan remains inactive pending coordinator clearance, functional validation
and a matching frozen renderer pair. Do not use VulkanMod as its substitute.
The coordinator must stage the approved pair and select the comparison per night
before using this schedule. Keep builds and settings identical within each pair.

At 150 seconds per arm, five scenes times (4 discovery + 12 first-look pairs)
times two arms gives 160 arms per night. Three minimum first looks take 20 h
including discovery, leaving 4 h total for setup, waits, replacements and the
seven-minute end guards. At the launcher's conservative 180 seconds per arm
allow 8 h plus overhead per night, so start earlier than midnight.
At 48 first-look pairs per scene allow 21 h 40 min per comparison at 150 seconds.
An extra look adds 1 to 4 h per undecided scene. Night one can finish all five
first looks at minimum counts with modest overhead. If noise or interruptions
consume the margin, continue the priority comparison first and defer lower
priority work. Never shorten a locked sample or promise a verdict by morning.
