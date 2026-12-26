# Benchmarking Vesper presets on your own computer

Vesper never shows made-up FPS numbers. Every figure comes from frames your own
game rendered, recorded by the in-game benchmark.

## What is measured

Right Shift > **Benchmark** in a world records 60 seconds of real frame times
(after a 3 second warm-up) and saves one line to
`.minecraft/vesper-benchmarks.csv` in the profile folder:

| Column | Meaning |
| --- | --- |
| `average_fps` | Frames rendered divided by time |
| `low_1_percent` | Average FPS of the slowest 1% of frames (stutter) |
| `low_0_1_percent` | Average FPS of the slowest 0.1% of frames (big hitches) |
| `frame_time_spread_ms` | Standard deviation of frame times: lower means more even pacing |
| `tuning` | Java tuning used (balanced, low-latency, plain) |
| `preset` | The last preset applied in Preset options (optimal-fps, competitive, ...) |

The Performance page in the launcher shows the last five results.

## A fair comparison

1. Duplicate your profile (Profiles > More > Duplicate) so each setup has its
   own copy of the same world, mods and settings.
2. In each copy, open Preset options and apply the setup to test: for example
   **Optimal FPS** in one and **Competitive** in the other.
3. Keep the window size, render distance, FPS limit and VSync the same in both.
   For raw numbers set Max Framerate to Unlimited and VSync off.
4. Load the same world, stand at the same spot facing the same way (write the
   coordinates down from F3), wait 20 seconds for chunks to finish, then run
   the benchmark. Move along the same path if you want to test chunk loading.
5. Run each setup **at least five times**, closing the game between runs.
6. Compare the medians:

   ```
   py tools/benchmark_report.py
   ```

   With no arguments the report scans Vesper profiles. Pass one or more
   profile folders or CSV files to narrow the search.

Repeat **ABBA** blocks (A, B, B, A) to balance drift. Three blocks give six
runs per side. Superflat worlds do not represent normal terrain. For occlusion
tests pick ground at least 24 solid blocks deep and keep the start pose fixed.

## Optional scenes

Use `-Dvesper.bench.scene=f3`, `-Dvesper.bench.scene=particles` or
`-Dvesper.bench.scene=f3,particles` with any path in private singleplayer.
F3 is enabled after warm-up and restored on completion or cancellation.
Particles adds 200 client end rods per measured frame from seed 42, half
inside a 24-block sphere around the starting eye position and half 8?24
blocks below starting foot level. Faster runs request more particles per
second. Engine limits and particle lifetimes affect visible counts. Spawning
stops at the window boundary and existing particles expire naturally.
The final CSV column `scene` follows `menu_transitions` and is blank when
inactive. Use separate labels for different scenes and paths.

## Unattended runs

Add these JVM arguments and load the test world. The benchmark starts once,
20 seconds after the first in-world HUD frame. It warms up for 3 seconds,
records 60 seconds, then requests a clean shutdown after saving the row.

```
-Dvesper.bench.auto=20 -Dvesper.bench.length=60 -Dvesper.bench.path=spin -Dvesper.bench.label=A -Dvesper.bench.quit=true
```

Use whole seconds (auto >= 0, length > 0). Omit auto for manual starts or
quit to stay in the game. Spin turns the local player 18 degrees per second
at zero pitch, including warm-up. It restores the original view on completion
or cancellation in the same private world. Servers and worlds open to LAN
always use free movement, the default. Opening to LAN during spin cancels
the run without further rotation. Keep your hands off the controls during spin.

For inventory stalls, replace spin with `-Dvesper.bench.path=menus` in a
private singleplayer survival world. Use the same view and leave controls
alone. The camera does not rotate. Inventory opens at measurement start,
then closes and reopens on alternating two-second intervals. A delayed frame
delays the next switch. No new switch starts with less than 500 ms left.
Leaving, opening to LAN or changing screens cancels the run. Cleanup closes
only the benchmark inventory and does not count as a transition.

Each switch records the longest full HUD frame starting in its first 500 ms,
including freezes that end later. The appended CSV fields `menu_open_ms`,
`menu_open_max_ms`, `menu_close_ms`, `menu_close_max_ms` give the median
and maximum spike in milliseconds by direction. Missing directions are blank.
`menu_transitions` counts measured switches. All five are blank on other paths.
Use distinct labels for each setup. The report compares run medians.
Lower times are better. Check counts for comparable exposure.

Repeat with label B for the second setup. Compare only runs on the same
hardware, world, position, initial facing and settings except for the one
change being tested. Use distinct labels because the report pools matching
labels across profiles. Unlabeled runs group by profile, preset and tuning.

```
py tools/benchmark_report.py --compare A B
```

Each column shows the median across runs. The comparison reports percentage
change from A to B. For average FPS and 1% low it shows each range and a
two-sided permutation p-value for the absolute difference in run medians.
It enumerates every group assignment with up to ten runs on each side,
otherwise sampling 10,000 assignments with seed 42. Each metric is significant
only for p < 0.05 and an absolute change of at least 3%. Otherwise the report
says "inconclusive (overlapping runs)" even if ranges are disjoint. Missing metrics and percentages with a zero baseline are
unavailable. Old rows remain readable even under the original CSV header.

The appended fields record median instantaneous FPS, nearest-rank p99 and
p99.9 frame times in milliseconds, total GC count and collection time deltas
in milliseconds (count is in collections), frame-sampled mean and peak used
heap in MiB, label, actual path, render flags and Sodium version if installed.
With 1,000 frames p99.9 is the 999th fastest frame. A single worst hitch
appears in the 0.1% low even when that percentile misses it.

## Reading the results

- Prefer the setup with better **1% and 0.1% lows** and lower spread, even if
  the average is a little lower: that is what feels smooth.
- Differences under about 3% are within run-to-run noise.
- Distant terrain costs GPU time and memory while it builds; benchmark it after
  the terrain around you has finished generating, and separately while flying
  if exploring is what you care about.
- The automated CI boot test only proves the mods load together. It does not
  measure FPS: real numbers need your real hardware.

## Automated tester safety

For automated `--world` copies and `--make-world` seeds, run_local passes
`vesper.bench.testSave` alongside `vesper.bench.auto`. Before the scene timer starts,
the HUD checks VesperLocalTest, the actual save under the local-game setup directory
and a private integrated server. It sets the player to creative on the server thread
and waits for client confirmation. This applies to every scene, including quick-play
copies. Source saves, default world rules, cheats and ordinary profiles stay unchanged.

For a wet spawn the tester starts flying at Y = max(150, spawn Y + 24).
The last CSV fields are `gamemode,startInWater,died`. A rescued start records
`creative,true,false`. Death, losing creative or entering water during sampling aborts the attempt
without a timing sample. See status.txt and the runner log for the rejection.
New HUD matrix attempts require creative and no death. Analysis rechecks archived
rows and retains legacy short rows whose player status was never recorded.

Automated runs require --world or --make-world. The runner rejects an auto
timer without a managed save before launching. If a dry spawn falls into water
before sampling, the tester gets one rescue and restarts settling and warm-up.

--make-world saves the creative tester, potentially hovering after rescue.
A copy can therefore start airborne even when startInWater is false (no new
rescue). Keep these templates for benchmarks only. Rebaseline both arms on
the same template and verify matching starting positions and rescue status.
The creative HUD and inventory change the workload, and a Y=150 rescue
changes the view. Do not pool these results with older survival baselines.

## Mod conflict comparisons

For a controlled pair, the laptop runner can set `vesper.bench.label` to
`mod:<minecraft-version>:<fabric-id>@<mod-version>` for the one enabled
alternative in each run. Use the same profile, machine, scene, other mods
and settings for both alternatives. The label records the runner's choice.
The launcher cannot independently recover the active jar list from the CSV.

The conflict dialog reads the profile's `vesper-benchmarks.csv`. It requires
at least three runs per side with matching path, preset, tuning, flags,
Sodium, scene and backend. It withholds a recommendation when the comparison
is inconclusive, the winner has worse lows or spread, or matched groups disagree.
Unlabelled historical runs do not establish a mod preference.
