# Adding a performance mod

1. A release for 1.21.11 on Fabric? Use `modrinth.py versions <slug>` from vesper-modrinth-api.
2. Licence allows linking? Fairness: could any server call it a cheat?
3. Does something in the set already do this job? Check `JOBS` in `source/1.9/src/PresetOptions.java` and `SAME_JOB` in `source/1.9/src/ConflictResolver.java`.
4. Read its mixins for overlap with Sodium, VulkanMod and the engine (`source/1.9/tools/interop-scan`).
5. Start with both setups: Sodium with engine, VulkanMod with engine.
6. Measure with vesper-frame-pacing. No gain, no entry.
7. Pin the exact file with its SHA-512 in `source/1.9/resources/catalog.tsv` (tab-separated: group, slug, project id, file, sha512, url).

## Detecting hardware
- Windows reports at most 4 GB of video memory in `AdapterRAM`. Vesper reads the driver's 64-bit value in the registry.
- AMD chips inside the processor report a small video memory. That is not a dedicated card.
- Virtual displays (Parsec, remote desktop) are not graphics cards.
- Laptops have two: ask Windows for the fast one before the start (`source/1.9/src/Gpu.java`).
- Every external command needs a time limit. Unknown is a normal answer.
