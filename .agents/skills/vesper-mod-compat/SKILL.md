---
name: vesper-mod-compat
description: Solve mod crashes, conflicts, duplicates and missing dependencies in Fabric profiles.
---

# Mod compatibility

## Look before starting the game
`python3 scan_mods.py <mods folder>` ([file](examples/scan_mods.py)) finds duplicates, missing dependencies, declared `breaks`, and Sodium with VulkanMod. It only reads. A line marked CHECK has a version range it does not judge; Vesper's `source/1.9/src/Compatibility.java` does.

## When it crashes
1. `crash-reports/`, or `logs/latest.log`.
2. Find the **first** real error. Later ones follow from it.
3. "requires X": install X in the right version. "Mixin apply failed": two mods clash or one is for another version.
4. No clue: turn half of the mods off, start, repeat. Keep libraries. Work on a copy. Vesper does this in `source/1.9/src/Bisect.java`.
5. Write down which mod and why.

## Vesper's rules (Verified in `ConflictResolver.java`)
- Say how sure you are: **CONFIRMED** (declared, or same file), **SUSPECTED**, **REDUNDANT**.
- Fix by itself only when nothing is lost. Everything else is a question with a clear choice.
- Never delete a mod. Move it to `disabled-mods` and offer Undo.
- Compare by SHA-512 first, then mod id. Nested copies are normal.
- Respect `provides`: a mod can stand in for another id.
- Several version ranges in a list mean "any of these".
- Sodium and VulkanMod: never both.

More: [cases.md](references/cases.md)

## Testing
`scan_mods.py selftest`. Launcher: `ModScannerTest`, `ConflictPopupTest`, `RepairGuardTest`, `CrashDoctorTest`.

## Compatibility
Fabric mods with `fabric.mod.json`. Forge and NeoForge mods are reported as unreadable. Remove names, IPs and paths from a log before showing it to anyone.
