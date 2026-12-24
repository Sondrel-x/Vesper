# Preview 17: engine modules and renderer compatibility (Fabric 1.21.11)

For the existing-profile engine preset UI. Compatibility only: no game was started and nothing here says a module is faster.
Checked on `d86f563` (`codex/vesper-2.2-integrated`), compared with engine commit `e4855b57ec`.

"Allowed" means the startup gate (`Modules.state`) lets the module on with the catalog's pinned mods. It does not mean the
hook ran. Only `vesper-engine.json` (`modules.<id>.state`, `reason`, counters) from a real launch shows that.

## Fix first: the engine check fails on d86f563

`EngineCheck` stops with `backend: videosettings off under auto` (`BackendCheck.java:82`). `videosettings` is now on by
default, but `BackendCheck.modules()` still expects every module off. `build-hud.sh` runs `EngineCheck` last, so the build
fails too. Fix the three expectations in that loop, not the default:

```java
boolean video=m.id().equals("videosettings");
check(state(m.id(),stack).on()==video&&state(m.id(),stack,"renderer.backend=auto").on()==video,m.id()+" off under auto");
check(state(m.id(),stack,"renderer.backend=opengl").on()==video,m.id()+" off under opengl");
// ... and for renderer.backend=vulkan:
check(on==(video||r.modules().contains(m.id())),m.id()+" under vulkan: "+on+", row "+r);
```

With this change in a scratch copy, all of `EngineCheck` passed. It is not applied on this branch (the task owns only this file).

## Defaults

- Leave every module on `auto`. In all ten mod sets tested, `auto` turned on only `videosettings`.
- Leave `renderer.backend` unset (`auto`).
- Offer the opt-in modules below as "experimental, not measured", one at a time. Do not add an "all on" button.

## Modules that can be turned on, by renderer

| Module | Vanilla | Sodium | Sodium + Iris | Sodium + Nvidium | VulkanMod |
|---|---|---|---|---|---|
| `taskbudget`, `lightscan`, `entityvis`, `entityglow` | yes | yes | yes | yes | yes |
| `lightbudget` (needs ScalableLux) | yes | yes | yes | yes | yes |
| `regionscan`, `renderstack` | no | yes | yes | yes | no |
| `uploadbudget` | no | yes | yes | **no** | no |
| `cullreuse` | no | yes | **no** | **no** | no |
| `farbudget` (needs Voxy and its tuning) | no | yes | yes (1) | yes | no |
| `framepool` (needs three modules, below) | no | with Voxy | with Voxy (1) | **no** | no |
| `threadplan` (needs two pinned pools) | no | with C2ME or Voxy | with C2ME or Voxy | with C2ME or Voxy | no (2) |
| `vesperterrain`, `vesperhiz`, `entityocclusion` | yes | no | no | no | no |
| `particlewrite` | only without ImmediatelyFast and Particle Core | no | no | no | no |

(1) From the gate code; Iris with Voxy was not a tested set. (2) The launcher turns Voxy off with VulkanMod, leaving one pool at most.

Not presets, so keep them out of the normal UI:

- Observe only: `frameclock`, `latencyprobe`, `vkprobe`, `terrainbatch` (vanilla), `vkvisibilityprobe` (VulkanMod without Sodium).
- Test only: `vkdevice`, `vkterrain`, `sodiumbridge`, `terraincontract`.
- `environment` only makes the `environment.*` overrides count. A profile override can only switch hooks off.

## Dependencies and version pins

- `cullreuse`, `regionscan`: exactly Sodium `0.8.12+mc1.21.11`. `uploadbudget`: Sodium `0.8.12`. `renderstack`: Sodium `0.8.x`.
- `lightbudget`: exactly ScalableLux `0.1.6+fabric.c25518a`.
- `farbudget`: exactly Voxy `0.2.16-beta`, Sodium, no Distant Horizons, and `-Dvesper.adaptiveTerrain` above 0. The launcher
  passes that flag only when the profile's `extras` include `terrain` or `voxy-extra` and distant terrain tuning is on. A Voxy
  jar added by hand does not get it.
- `framepool`: `frameclock`, `uploadbudget` and `farbudget` must all be on. The UI has to set all four.
- `vesperhiz`: needs `vesperterrain` on.
- `threadplan`: two of Sodium `0.8.12+mc1.21.11`, C2ME `c2me-base` `0.4.0-alpha.0.28+1.21.11`, Voxy `0.2.16-beta`. C2ME's
  own pool is counted but never capped.
- An existing profile with a newer or older Sodium, Voxy or ScalableLux keeps loading; the pinned modules just stay off.

## Conflicts and traps

- **Sodium + VulkanMod:** Sodium declares `breaks: vulkanmod *`, so Fabric refuses to start. Never enable both.
- **Switching to VulkanMod** turns off Sodium, Iris, Voxy, LOD Server Support, Voxy Extra, Nvidium, Faster Shadow Mapper,
  Sodium Extra, Better Block Entities, Sodium Shadowy Path Blocks and Cull Fewer Leaves. The launcher does this only for
  managed profiles: `RenderBackend.read` treats a Custom profile as OpenGL, so check its jars yourself.
- **`renderer.backend=vulkan` is not VulkanMod.** It opens Vesper's separate terrain test window; the game stays on OpenGL. Do
  not connect the launcher's VulkanMod choice to it.
- **Iris blocks `cullreuse` when installed,** even with no shader pack active.
- **Optimal FPS adds Nvidium on supported NVIDIA cards.** That refuses `cullreuse`, `uploadbudget` and `framepool`.
- **Vanilla-only modules cannot run in a normal managed profile:** Sodium and ImmediatelyFast are core mods. `vesperterrain`,
  `vesperhiz` and `entityocclusion` need Sodium turned off; `particlewrite` also needs ImmediatelyFast off.
- **Sodium 0.8.12 also breaks** Iris `<=1.10.6`, Sodium Extra `<0.8.0` and More Culling `<1.6.0-beta.2`. Older profiles can
  hit this; use the catalog versions.
- **Cull Fewer Leaves breaks More Culling** (`*`), and More Culling is core.

## Writing the setting

- File: `<game>/config/vesper-engine.properties`, read once at start. Values are `on`, `off`, `auto`; use the ids above.
- Change only the lines you own. The same file holds `video.*` choices and the user's other keys. A partial file is fine.
- A `-Dvesper.engine.<id>` flag beats the file. The launcher source has no code that writes this file yet.
- `engine=off` turns off every module, including `videosettings`.
- After a launch, show `state` and `reason` from `vesper-engine.json`, not the switch the user picked. Mixins are optional
  (`defaultRequire: 0`), so a missed hook does not stop the game.

## If Preview 17 ships the e4855b57ec engine instead

- `vkdevice`, `vkterrain`, `sodiumbridge` and `renderer.backend` do not exist. Unknown keys are ignored and listed in the report.
- `videosettings` is off by default, and `video.*` lines are reported as unknown keys.
- The other modules' gate rules are the same in the diff. Only `d86f563` was run.

## What was run

- `build-hud.sh`: compiled, then stopped at the missing cosmetic artwork (expected in this worktree).
- `EngineCheck`: **failed** on the branch as is, passed with the scratch fix above.
- Scratch gate runner, all modules forced on: vanilla, vanilla + core mods, Sodium, Sodium + core mods, + Voxy, + Iris,
  + Nvidium, + Nvidium + Voxy, VulkanMod, and Sodium + VulkanMod. Distant terrain tuning was set. Mod lists and versions were
  simulated from the catalog, and the Sodium pin of `cullreuse`/`regionscan` and the `threadplan` pools were checked separately.
- Not run: the game, any benchmark, the launcher tests, or real jars together. Launcher and mod-metadata points come from
  reading `RenderBackend.java`, `PerformanceChoices.java`, `DistantTerrain.java`, `PresetMetadata.java` and `catalog.tsv`.
