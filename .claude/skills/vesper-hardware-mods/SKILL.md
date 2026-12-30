---
name: vesper-hardware-mods
description: Choose performance mods, memory and settings for a specific computer the way Vesper does.
---

# Mods for this computer

The truth is in `source/1.9/src/Hardware.java`, `source/1.9/src/PerformanceChoices.java` and `source/1.9/src/GpuRenderer.java`. [pick_mods.py](examples/pick_mods.py) explains a pick:

`python3 pick_mods.py --threads 12 --ram 16 --gpu "NVIDIA GeForce RTX 5060" --vram 8192`

## Tiers (Verified)
| Tier | Needs |
| --- | --- |
| High | 8+ threads, 16+ GB, dedicated card with 6+ GB (or Apple Silicon with 16+ GB) |
| Entry | 4 or fewer threads, or under 8 GB, or integrated graphics with under 16 GB |
| Mid | Everything else |

## Picks (Verified)
- **Everyone:** the core set in `source/1.9/resources/catalog.tsv`, with Sodium, Lithium, FerriteCore, ImmediatelyFast and Entity Culling.
- **C2ME:** more than 4 threads.
- **Nvidium:** Optimal preset, NVIDIA card with mesh shaders, not on macOS.
- **Distant terrain:** 8 GB, 4 threads, dedicated card or Apple Silicon. Offered, never pushed.
- **Competitive:** the smallest set. Nothing a PvP server may ban for.
- **Memory:** see vesper-threads-memory.

## Rules
- The player's choice wins. Never lower quality or render distance without asking.
- Unknown hardware gets the general pick, not a guess.
- One mod per job: `PresetOptions.JOBS` lists the groups.
- A name is a hint. Ask the driver for the real feature, and fall back if the start fails.
- "Recommended" needs a measurement on similar hardware. Else say "fits this computer".

Adding a mod to the catalog: [adding.md](references/adding.md)

## Testing
`pick_mods.py selftest`, `test-launcher.sh TuningTest`, `GpuRendererTest`, `PresetOptionsTest`. Then one real start per tier.

## Compatibility
1.21.11 on Fabric, at 3a5e820. The script copies today's rules, so change it when the Java rules change.
