---
name: vesper-cpu-gpu-work
description: Find whether CPU or GPU limits FPS, profile it, and spread work across frames.
---

# CPU and GPU work

## 1. Which side?
| Sign | Likely | Tool |
| --- | --- | --- |
| Smaller window, same FPS | CPU | JFR |
| Smaller window, much more FPS | GPU | RenderDoc, or the maker's profiler |
| Short freezes | Memory, locks, files, shader building | JFR with GC events |
| Mobs lag, FPS fine | Server tick | spark |

The window test is a hint. Turn vsync and the FPS limit off first.

## 2. Profile
Commands: [profiling.md](references/profiling.md). Look at the render thread first. The widest bar is where to work.

## 3. Choose
1. Remove the work. 2. Do it less often. 3. Spread it over frames. 4. Move it to a worker. 5. Move it to the GPU.

Moving to the GPU helps only if the GPU has time left and nothing has to be read back.

## 4. Spread it
[BudgetQueue.java](examples/BudgetQueue.java): a time budget per frame, order kept, nothing waits too long, counters included.

Learned in Vesper:
- A budget cannot split one big job. Cut the job smaller first.
- Delaying packets can make a hitch later. `source/1.9/hud/src/vesper/engine/TaskBudget.java` defers each packet once, plans below its 20 ms cap and switches itself off after the first overrun. It is off by default.
- uploadbudget is off: an earlier version made the worst stutters longer. See [measurements](../vesper-knowledge/references/measurements.md).

## 5. Prove it
Same scene, one change, counters above zero, then vesper-frame-pacing. No gain means remove it.

## Compatibility
Any version for the method. BudgetQueue: Java 21, one thread, self-tested, not run in the game.
