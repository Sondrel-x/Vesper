# Vesper 2.2 Preview

A test build of the next Vesper release. It updates your existing Vesper
install in place: profiles, accounts, worlds and settings stay where they are.

## Performance
- **OneClient 2.15's full 1.21.11 performance list.** Updated Fabric API,
  ImmediatelyFast, Entity Culling, C2ME, Gnetum, Ixeris and Voice Chat to the
  builds OneClient ships, and added Debugify, Very Many Players, Sodium Shadowy
  Path Blocks, Log Cleaner and Structure Layout Optimizer to Optimal FPS (the
  "Extended performance set" switch). Cull Fewer Leaves, Sciophobia and Faster
  Shadow Mapper (with shaders) are in the advanced drawer.
- **Per-OS fixes like OneClient:** Windows Priority Boost on Windows, macOS
  input fixes on Mac (plus GLA and Slipstream on Apple Silicon with macOS 15.4+
  when Optimal FPS is on), and the keyboard fix on Linux.
- Sodium stays on 0.8.12 because Voxy (distant terrain) doesn't accept newer
  builds yet. Polydium is left out: its licence forbids use in other clients.
  Tekst is left out because OneClient's build needs Polydium.
- Dependencies come from each jar's own fabric.mod.json, checked on every
  build, so a preset always installs what its mods need.
- **Optimal FPS is one tested stack** with an Undo button; the overlapping
  alternatives live in an "advanced performance mods" drawer.
- **Java tuning.** Tuned G1 by default (fewer collector pauses), ZGC or plain
  Java defaults per profile. **Recommend** next to Game memory picks a limit
  from your RAM and mods.

## Look and feel
- **Whole launcher reworked to feel clean and smooth**, with the navigation
  kept at the top: one calm background per theme, flat cards with a hairline
  edge, solid accent buttons and outline secondary buttons, text-only top
  navigation with a soft pill for the current page.
- **Settings are tidy rows**: a title, a short description and a switch or
  button on the right, grouped into Game, Profile, Worlds, Maintenance, Privacy.
- **Preset options** is a clean list with headings and one-line explanations
  (the spacing bug from Preview 01 is fixed).
- Dialogs, menus, sliders and progress bars follow your theme.
- Nightfall from Preview 01 is gone: Tide is the default again, and Solstice,
  Ion and fully custom themes with background images are unchanged.

## New in Preview 02
- **Ctrl/Cmd+K** jumps to search. Search boxes have a clear button.
- **Packs from Minecraft:** "From Minecraft..." copies resource packs and
  shaders from your normal .minecraft folder into a profile.
- **Launch from a shortcut:** `Vesper.exe --launch "Profile name"`.
- **Environment variables** for one profile or all profiles (Settings > Game).
- **Linux:** GameMode and MangoHud switches.
- Screenshots have an Open folder button.

## Cosmetics
- Headwear and halos are rebuilt with smooth surfaces: curves are resampled,
  tubes and gems have more sides, every part is shaded from a deep root to a
  light tip with a soft sheen, and gems glow (they ignore world lighting).
- Wing textures get light falloff, sunken outlines and lit upper edges.

## New tools
- **Duplicate profile** copies worlds, mods, packs and settings.
- **Crash help.** When Minecraft exits with an error, Vesper reads the new crash
  report and shows the mod Fabric suspects.
- **Shortcuts.** Ctrl/Cmd+, Settings · Ctrl/Cmd+Enter launch · Ctrl/Cmd+Shift+O
  logs · Ctrl/Cmd+1-4 pages.
- **Cleaned logs.** "Copy cleaned log" hides tokens, IP addresses, your username
  and home folder before you share a log.
- **Find a broken mod** (Settings > Maintenance) halves your own mods each launch
  until it finds the one causing trouble, then puts everything back.
- **World backups** (Settings > Worlds): back up all worlds to a zip and restore
  them next to the originals.
- **Mod browser** has sort, category and "works on the client" filters, and the
  Content tab has **Update all** for mods you added from Modrinth.
- **Import instance** (Home and Profiles) copies a Prism/MultiMC, CurseForge or
  Modrinth App instance folder into a new profile: mods, configs, packs, worlds.
- **Modpack export.** Export on a profile tile writes a Modrinth .mrpack that
  Prism, the Modrinth App and Vesper can import.
- **Screenshots page** with thumbnails, copy to clipboard and delete.
- **Themes** can be exported and imported as .vespertheme files, and built-in
  themes can be copied into Custom.
- **Benchmark.** Right Shift > Benchmark in a world records 60 seconds of real
  frame times and reports average, 1% low and 0.1% low FPS. Results (with the
  Java tuning used) show on the Performance page so you can compare settings.
- **Laptop mode** (Performance > Display, off by default): when you launch on
  battery it caps FPS at 60 and view distance at 8, and restores your settings
  next time you launch plugged in.
- **Dedicated GPU on Windows** is requested for Minecraft by default (Settings >
  Game).
- **First-run setup** asks for a theme and memory once.

## Under the hood
- Every file is Vesper-named in the source (no more Sonder.java or sonder.hud).
  Old `.sonder-client` data, `sonder.properties` profiles, `Sonder-HUD.jar` files
  and the old `sonderhud` mod ID are still recognised.
- The whole in-game HUD now compiles from source in CI (seven mixins used to ship
  from a checked-in binary), and each preview boots Fabric with it in a virtual
  display.

## Please test
0. Look over Settings and Performance > Preset options. Anything cramped or misaligned?
1. Launch an existing profile. Does it still sign in and start?
2. Open Performance > Preset options and press Optimal FPS, then Undo.
3. Compare FPS and stutter with Java tuning on Balanced and on Java defaults.
4. Try a few headwear and halo pieces in the wardrobe (Right Shift > Wardrobe).
5. Switch between Tide, Solstice, Ion and Custom.
6. Try Update all on a profile with Modrinth mods, and the Screenshots page.
