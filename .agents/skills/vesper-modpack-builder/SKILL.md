---
name: vesper-modpack-builder
description: Plan, build, lock, test and update a Fabric modpack, by hand or with a script.
---

# Modpacks

## Order
1. One sentence: what does the player do in this pack?
2. List the mods. For each: 1.21.11, Fabric, licence, client or server, what it needs. Before anything else.
3. Add content, then performance, then looks, then server tools. 3 to 5 at a time, start, save.
4. Balance. One overpowered item ends a survival pack.
5. Dedicated server with two players.
6. Lock exact versions, export, test the export on a clean profile.

## Build automatically
[build_pack.py](examples/build_pack.py) takes a short list, adds required libraries, refuses a mod without a release for the version, writes a lock file and a checked `.mrpack`:

`python3 build_pack.py pack.json out.mrpack --lock pack.lock.json`

It uses `modrinth.py` from vesper-modrinth-api, so keep both folders. To update: delete the lock, build, test, keep the new lock.

`packwiz` does the same with text files in git and can also export for CurseForge: [packwiz.md](references/packwiz.md).

## Recipes, loot, quests
- KubeJS and CraftTweaker tutorials: check for a 1.21.11 version first. KubeJS had none on Modrinth (2026-12-30). Datapacks do recipes, loot, tags and advancements in vanilla.
- Client configs affect one player. Common and server configs change the rules for everyone.

## Sharing
- Link to downloads, do not copy jars in, unless the licence allows it.
- The server pack has no client-only mods.
- Raise the version on every change. Back up the world first. Removing a content mod deletes its blocks from the world.

## Testing
`build_pack.py --check out.mrpack`, clean import in Vesper, server start, two players, one hour. The check copies the limits of `source/1.9/src/Modpack.java`.

## Compatibility
Fabric or vanilla packs only: Vesper's importer refuses other loaders. Checked: built twice from one lock with identical content against the live API. Not checked: the demo pack was not started.
