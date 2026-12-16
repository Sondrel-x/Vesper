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
5. Run each setup **at least three times**, closing the game between runs.
6. Compare the medians:

   ```
   py tools/benchmark_report.py
   ```

   With no arguments the report scans Vesper profiles. Pass one or more
   profile folders or CSV files to narrow the search.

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

Repeat with label B for the second setup. Compare only runs on the same
hardware, world, position, initial facing and settings except for the one
change being tested. Use distinct labels because the report pools matching
labels across profiles. Unlabeled runs group by profile, preset and tuning.

```
py tools/benchmark_report.py --compare A B
```

Each column shows the median across runs. The comparison reports percentage
change from A to B and flags changes under 3% as within noise. This is a
rule of thumb. Missing metrics and percentages with a zero baseline are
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
