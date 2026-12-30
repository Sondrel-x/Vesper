---
name: vesper-knowledge
description: Start here for any Vesper work - rules, target versions, code map, measured results, sources.
---

# Vesper knowledge base

Shared by all Vesper agents. Read only the file you need.

| Need | File |
| --- | --- |
| What is never allowed, and who decides | [rules.md](references/rules.md) |
| Versions, names, moving to 26.x | [versions.md](references/versions.md) |
| Where things are in the code | [codebase.md](references/codebase.md) |
| Lessons from benchmarks | [measurements.md](references/measurements.md) |
| What was checked for these skills, and how | [validation.md](references/validation.md) |
| Tutorials that are out of date | [outdated.md](references/outdated.md) |
| Docs and code used, and what was really read | [sources.md](references/sources.md) |
| Video catalogue by topic | [videos.md](references/videos.md) |

## Skills
| Task | Skill |
| --- | --- |
| Mod setup, events, keys, packets | vesper-fabric-client |
| Changing Minecraft's own code | vesper-mixins |
| Java, Gradle, tests, microbenchmarks | vesper-java-build |
| Launcher, login, downloads, updates | vesper-launcher |
| HUD, menus, text | vesper-gui-hud |
| OpenGL, Blaze3D, Vulkan | vesper-gl-vulkan |
| Is it the CPU or the GPU, and moving work | vesper-cpu-gpu-work |
| Threads, garbage collection, native memory | vesper-threads-memory |
| Stutter, 1% lows, input delay | vesper-frame-pacing |
| Making a modpack | vesper-modpack-builder |
| Mods for this computer | vesper-hardware-mods |
| Conflicts, crashes, dependencies | vesper-mod-compat |
| Modrinth API | vesper-modrinth-api |
| Capes, pets, emotes, bosses | vesper-cosmetics |
| Windows, macOS, Linux, phones | vesper-cross-platform |

## How to trust a line
- **Verified**: read in Vesper's code at commit `3a5e820`, in official docs, or run here. The source is named.
- **Assumption**: general knowledge or a sensible guess. Test it before relying on it.
- The code wins over these pages. If they disagree, fix the page in the same change.

## Keeping it useful
Add a fact only with its source and the version it holds for. Replace old facts, do not add a second version. Put details in `references/`, because only the descriptions are loaded all the time. Keep `.claude/skills` (Claude Code) and `.agents/skills` (Codex) identical.
