# Frozen 2.2 protocol

This supersedes the exploratory campaign. Integration permits tests and dry-runs only. Keep NO-BENCHMARKS intact.

## Freeze record

Copy this record into each machine's evidence folder and fill every pending item before live use. Do not substitute a laptop build or the gate rebuild. Transfer the published desktop jar unchanged.

| Input | Frozen value or evidence required |
|---|---|
| Engine and HUD source | 7e24bd19c3206a79ea8e91dcea79714c3177db2e |
| Tools commit | Pending runner commit of Integration 15 on codex/vesper-2.2-integrated after 7f1fce6. Record git rev-parse HEAD on both machines and require equality with state.toolsCommit |
| vesper-hud.jar | hud-7e24bd19c3-82ab, SHA-256 acb9956f8c360726e84b15e65f46c19ad2f50b73f402c102787a13e694562c5f |
| Player Java | 21.0.13.1 |
| World | Pending state.identity.worldSha256 per fixture, including loopback descriptor |
| Runtime | Minecraft 1.21.11 client, server where applicable, Fabric Loader, Fabric API, Sodium or VulkanMod. Record exact versions and each file SHA-256 with Get-FileHash before clearance. Pending archived manifest |
| Gate evidence folder | Pending absolute path to owner's archived gate results and retained jar. Record its raw hash and comparison output |

From this directory in PowerShell, point the paths at isolated test inputs. Compare the retained gate jar using the command below. ZIP timestamps, compression and order can differ. Require every entry name and payload to match. This never relaxes the raw SHA-256 check on either computer. Keep the jar immutable. The legacy identity.sourceCommit tracks the tools checkout.

```powershell
$jar = 'C:\VesperTest\vesper-hud.jar'
$sha = 'acb9956f8c360726e84b15e65f46c19ad2f50b73f402c102787a13e694562c5f'
py -3 -B compare_jars.py $jar 'C:\VesperTest\gate\vesper-hud.jar'
py -3 -B -m unittest discover
$world = 'C:\VesperTest\world'
$renderer = 'sodium'
$scene = 'normal'
function Invoke-FrozenPair($machine, $phase, $report, $omit) {
    $dir = "C:\VesperTest\$machine-$renderer-$scene-$phase-$omit"
    $plan = "$dir.json"
    $options = @()
    $flags = @()
    if ($phase -eq 'dry') { $flags += '--dry-run' }
    if ($phase -in 'A','B') { $options += @('--report',$report) }
    if ($phase -eq 'B') { $options += @('--omit',$omit) }
    py -3 -B frozen.py $renderer $scene @options | Set-Content -Encoding ascii $plan
    if ($LASTEXITCODE) { throw 'Invalid pair' }
    py -3 -B matrix.py --configs $plan --world $world --batch $dir --hud $jar --expect-hud-sha256 $sha @flags
    if ($LASTEXITCODE) { throw 'Matrix stopped' }
}
```

Run only the row for the current machine and approved step. Repeat per renderer and scene. Short means one discovery pair. Set $report to that cell's absolute valid on report and $module to one engaged ID for isolation.

| Step | Desktop | Laptop |
|---|---|---|
| Dry-run | `Invoke-FrozenPair desktop dry` | `Invoke-FrozenPair laptop dry` |
| Short after clearance | `Invoke-FrozenPair desktop short` | `Invoke-FrozenPair laptop short` |
| A after discovery review | `Invoke-FrozenPair desktop A $report` | `Invoke-FrozenPair laptop A $report` |
| B if indicated | `Invoke-FrozenPair desktop B $report $module` | `Invoke-FrozenPair laptop B $report $module` |

To pause, run `New-Item -ItemType File "$batch\STOP"` in another shell with $batch set to the absolute batch directory. The current arm finishes. Remove that marker and repeat the same command to resume saved slots. Before each arm matrix rejects failed process inventories, Java, Minecraft and recognized game names or installation paths. Process detection cannot identify every executable or prevent a later launch. Keep coordinator exclusivity and verify the machine is unused.

AutoRules.java requires lightscan and entityvis on both setups plus entityglow, regionscan and renderstack on Sodium. Require all five discovery scenes before A. Fly must prove lightscan and combat-hud must prove entityvis and applicable renderstack. Elsewhere only exact "awaiting light chunks" or explicit all-zero entityvis/renderstack counters while on qualify as no work. Review each named scene and no_work list in state.json. Missing defaults, failed modules and pending hooks invalidate discovery. No-work modules cannot be isolated there.


Frozen runs use the player Java 21 build (21.0.13.1). Matrix removes VESPER_TEST_JAVA from the runner environment so run_local uses its verified player archive. The far scene requires javac 21+ on PATH to compile its helper. Check the required build in dry-run output. Each state.json attempt and rows.csv row carries javaVersion from the runner banner. Missing evidence or another build including Java 25 disqualifies a row. Keep legacy batches separate. Only accept fresh engine reports with boolean finalReport=true.

### After owner clearance and freeze only

Keep the same Git HEAD, HUD jar and original template. state.json records sourceCommit, hudSha256 and worldSha256 (relative paths and file contents, or generated fixture ID, seed descriptor and server hash for loopback). Keep discovery reports in their original batch under `runs/<attempt>/vesper-engine.json`. Use an absolute batch path so the output directory recorded in `state.json` resolves from any working directory. The generator verifies the scene and valid discovery run there. The only permitted JVM engine override is `vesper.engine=on`, and any recorded file values must be `auto`.

Run independently on RTX 5060 desktop and Core Ultra 9 185H / Arc laptop. For each of sodium (OpenGL default) and vulkanmod (Vulkan), use only Fabric API and that renderer alongside identical frozen combined HUD jars. No native Vulkan or mesh bridge. Compare within a renderer. Hash all jars, module settings, template, options and Java arguments. Record OS, driver, resolution, heap, AC power mode, initial temperature band and background load. Hold these fixed, including uncapped foreground rendering, warmup, cache preparation and cosmetics. Restore isolated creative tester snapshots before each arm. Never access owner profiles.

Use normal for spin, fly for streaming, far for RD32 terrain traversal, combat-hud for entities, particles and GUI, multiplayer for loopback chunk churn and join (connection start to first playable frame, outside steady state). Use the fixtures in CAMPAIGN.md. Require visual parity screenshots and proof of creative survival, renderer, path and scenario activity. Before live use verify combat actions still work with master off and instrument both arms identically outside the engine for input and join timing. Never enable latencyprobe to rescue a control. Missing coverage stays undecided.

Require coordinator exclusivity and a successful process inventory before every arm, including before server startup. Defer on any owner game, competing test, unknown process state or active lock. Stop scheduling if the owner returns. Never terminate owner processes.

1. **Phase A discovery.** Start with one discovery pair per machine, renderer and scene. Only vesper.engine changes. Exclude pilots from inference. Archive both fresh vesper-engine.json files and verify all registered IDs match, every engine module is off in the control and on has reviewed defaults with engagement evidence. In either arm videosettings may be on or off with exactly `no settings screen built`. Check positive entityvis counters on both renderers and renderstack on Sodium in combat-hud. Check lightscan during chunk loading, regionscan during Sodium section cleanup and entityglow during Sodium world rendering. Review every refusal and flag failures. Reject overrides, stale evidence or unexplained differences.
2. **Phase A on/off.** Supply that exact untouched on report via --report PATH to frozen.py with the same renderer and scene. Freeze the resulting expected set before collecting 12 complete pairs in alternating AB/BA order. Use one matrix batch per comparison. Finish A across both setups before B. Complete the prescribed second look for undecided A cells with usable evidence first.

3. **Phase B isolation.** Only for a machine, renderer and scene where A is slower or still undecided, repair missing instrumentation before proceeding. Exclude videosettings because opening the screen is optional in both arms. For each remaining ID in the generated on arm's expect_on, regenerate with --report PATH --omit ID for another 12 pairs against full on. Only that switch changes. Reject cascades or fallback changes. Report inactive modules and reasons separately.
4. Resume with identical config, hashes and --batch directory using state.json. Retain raw logs, reports, screenshots, telemetry and failed attempts. Exclude interrupted pairs together and replace in the original order in a separate batch if necessary. Repeat for lost focus, thermal throttling, fixture drift or missing proof. Stop after two invalid replacements per slot for diagnosis. Crashes, disconnects and visual defects trigger review immediately and remain in the report. A native crash (JVM fatal log, fatal banner or Windows exception) stops the entire paired batch, including resume with fresh retries. Preserve the failed row and diagnose before a new batch. Restart affected comparisons on any build change.

### Preregistered analysis

Record mean and median FPS, 1% and 0.1% lows, frame time variance and p50/p95/p99/p99.9, stalls, GC, CPU/GPU load, peak RAM and VRAM (identify shared memory), software input-to-render p95, join duration and client processing jitter separately from RTT. Missing counters are unavailable. Report every adverse estimate by machine, scene, renderer and module, including uncertain signals.

Primary endpoints are mean FPS, both lows, p99 frame time, p95 input delay, peak RAM/VRAM and multiplayer join and jitter where applicable. Use one log ratio per complete round, control/full for throughput and full/control for costs. Positive means harm from enabling. Use paired Student t intervals on mean log ratios, exponentiate and subtract one. Reserve 5% family error across all planned primary contrasts including ablations on both machines and two looks (two-sided interval error 0.05 / (2 x contrast count), fixed after discovery). Zero or missing denominators and unreliable distribution assumptions stay undecided. Do not use exploratory analyzer labels for release decisions.

Slower if any lower bound exceeds +3%. Neutral only if every applicable interval lies within +/-3%. Beneficial if any upper bound is below -3% and all exclude material harm. Otherwise undecided. For undecided comparisons with usable telemetry add exactly 12 fresh balanced pairs once and recompute on all 24. No further looks. Never average away hardware-specific regressions. Send slower parts for isolation and disable/redesign review.

### Planning estimates, per computer

These are scheduling assumptions, pending authorized pilots. Allow 25 s warmup, 45 s capture, 12 s gap and 68 s desktop or 98 s laptop for launch, world restore, fixture setup, shutdown and cooling. That gives 150 or 180 s per attempt. The 200 s runner timeout is not capture time. Budget 100 MiB per attempt across both archives for logs, screenshots, reports and sampling, plus 20 GiB working space and room for world copies and crash dumps. Recalculate from discovery wall time and disk growth before expanding.

| Phase | Attempts | Desktop hours | Laptop hours | Retained GiB each | Question |
|---|---:|---:|---:|---:|---|
| Optional night | 80 | 3.3 | 4.0 | 7.8 | Can both setups complete all scenes? |
| A | 260 | 10.8 | 13.0 | 25.4 | Does enabling the engine hurt each setup? |
| B per part in one flagged cell | 24 | 1.0 | 1.2 | 2.34 | Does removing that part change the result? |
| B if all 35 comparisons qualify | 840 | 35 | 42 | 82.0 | Which parts warrant investigation? |

One night covers discovery plus three exploratory pairs per cell (use --rounds 3 on the locked plan). Screen for obvious failures and estimate noise only. No release verdict, equivalence, attribution or B selection. Reuse unchanged discovery only, exclude the exploratory pairs from inference.

A covers two renderers x five scenes x (one discovery + 12 measured pairs). For capacity only, five Sodium and two VulkanMod defaults across five scenes imply 35 possible B comparisons. Use the actual discovered counts. One flagged Sodium scene would cost 5 desktop or 6 laptop hours and 11.7 GiB at five parts. B costs zero if A clears every cell. Each second look adds 24 attempts per undecided comparison at the per-part rate above. If every comparison needs a second look add 45 desktop or 54 laptop hours and 105.5 GiB per machine. Failed replacements, separate validation runs and the optional exploratory pairs are extra.
