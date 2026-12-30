# Known cases

From Vesper's code at 3a5e820.

| Case | Answer |
| --- | --- |
| Sodium, Sodium Extra or similar beside VulkanMod | Leave all Sodium parts out. It can look like an engine bug |
| Gnetum and Exordium | Same job, keep one |
| Better Block Entities, FastChest Revived, OBE | Same job, keep one |
| Cull Leaves, Cull Fewer Leaves, OptiLeaves | Same job, keep one |
| FPS Reducer or IdleTweaks with Dynamic FPS | Overlap. Vesper warns, does not block |
| Better Block Entities, BadOptimizations | Some PvP servers may ban for them |
| A nested part wants Java 25 on Java 21 | Expected to be skipped when nested. Installed alone it stops the start |
| Broken line breaks in `fabric.mod.json` | Some real mods have them. Read leniently |
| Mixin into a C2ME class that is already loaded | Stops the game. Do not hook it |

## Solving dependencies
1. Start with the mods the player chose. 2. Add `required` ones, same version and loader. 3. Again for the new ones. 4. Check `incompatible` both ways. 5. No solution: name the two mods and the reason. Do not quietly pick an older version.
