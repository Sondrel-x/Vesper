---
name: vesper-frame-pacing
description: Reduce stutter and input delay in Vesper, and measure 1% lows and A/B tests honestly.
---

# Frame times and input delay

Players feel the slowest frames, not the average. Judge by 1% low, 0.1% low, p99.9 and spread.

## Stutter: usual causes
| Pattern | Look at |
| --- | --- |
| Regular, every few seconds | Garbage collection |
| While moving into new terrain | Chunk building, uploads, light |
| First time something appears | Shader or pipeline building, textures |
| Only near many players | Entities, cosmetics, name tags |
| Smooth numbers, uneven picture | Pacing, or vsync beating against an FPS limit |
| Only on a laptop | Heat, battery mode, wrong graphics chip |

## Pacing
`source/1.9/hud/src/vesper/render/pace/PaceClock.java`: a steady next deadline, sleep most of it, spin the last 0.25 to 2 ms. After a long frame start fresh, do not rush to catch up. No gain shown yet, so it stays optional.

## Input delay
- Less waiting between input and image: a frame limit a little below what the GPU can do keeps its queue empty. With VRR, a little below the refresh rate.
- Vsync adds delay when the GPU is the limit. The player chooses.
- `source/1.9/hud/src/vesper/engine/InputLatencyProbe.java` sees software time only. Never call that mouse-to-photon; that needs a camera or a sensor.
- **Allowed:** drawing sooner. **Never:** changing attack timing, input or packets, or showing a false ping.

## Measure
Follow `source/1.9/BENCHMARK.md` and `source/1.9/tools/bench-matrix/FROZEN.md`. Summary in [method.md](references/method.md). [frames.py](examples/frames.py) counts lows exactly as Vesper does.

## Testing
`source/1.9/hud/tests/PaceClockTest.java`, `source/1.9/hud/tests/BenchmarkStatsTest.java`, then a real A/B.

## Compatibility
Method: any version. No benchmark was run for this skill. Limiter advice is general knowledge (Assumption), test per computer.
