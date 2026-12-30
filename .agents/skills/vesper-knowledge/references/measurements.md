# Lessons from benchmarks

What the code itself says at 3a5e820 (`source/1.9/hud/src/vesper/engine/AutoRules.java`, `source/1.9/src/PresetOptions.java`):

| Idea | State |
| --- | --- |
| uploadbudget (cap uploads per frame) | Off. An earlier version made the worst stutters longer, the corrected one has no results yet |
| taskbudget, threadplan | Off, waiting for benchmarks |
| cullreuse, lightbudget, farbudget | Off, need a check in the game |
| Default-on modules | Finished and reviewed. Not a speed claim |
| Xaero's maps | "about 40% of FPS in Vesper's tests" |

## Lessons
- **Switched on is not working.** Require a counter above zero, or the run says nothing.
- With 4 runs per side the smallest possible p is 0.057. Use at least 5, better 8 to 10.
- Check that the scene really happened. Runs where the terrain never loads look like a huge win.
- Shuffle the order. Neighbouring tests share the computer's heat.
- A laptop's 0.1% low can swing widely with nothing changed.
- Many "regressions" come from the test setup, for example Sodium loaded beside VulkanMod.
