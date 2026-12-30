# A fair comparison

1. Is there a `NO-BENCHMARKS` file? Then stop.
2. Write down first which number decides.
3. Same world copy, path, settings, mods, Java, power mode. One change.
4. Require the change's counter to be above zero, and that terrain really loaded.
5. Shuffle or alternate the order (ABBA). Let the computer cool the same way.
6. At least 5 runs per side, better 8 to 10. With 4 the test can never reach p < 0.05.
7. Compare medians: `source/1.9/tools/benchmark_report.py --compare A B`.
8. Run A against A once. That difference is your noise.
9. Report everything that got worse, also memory and start time.
10. Under 3% on a laptop: treat as noise.

## Vesper's numbers
- 1% low: average FPS of the slowest 1% of frames, not the FPS of the 99th percentile frame. Other tools differ, so never compare across tools.
- Spread: standard deviation of the frame time in ms.
- Tuning on the same runs you report is cheating yourself. Confirm with fresh runs.
