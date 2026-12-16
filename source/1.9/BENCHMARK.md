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
   python3 tools/benchmark_report.py
   ```

   It finds every Vesper profile on the computer and prints the median FPS,
   1% and 0.1% lows and frame-time spread per profile, preset and Java tuning.
   Pass a profile folder or a CSV file to look at just one.

## Reading the results

- Prefer the setup with better **1% and 0.1% lows** and lower spread, even if
  the average is a little lower: that is what feels smooth.
- Differences under about 3% are within run-to-run noise.
- Distant terrain costs GPU time and memory while it builds; benchmark it after
  the terrain around you has finished generating, and separately while flying
  if exploring is what you care about.
- The automated CI boot test only proves the mods load together. It does not
  measure FPS: real numbers need your real hardware.
