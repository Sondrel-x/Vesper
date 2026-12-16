# Vesper 2.2 Preview

A test build of the next Vesper release. It updates your existing Vesper
install in place: profiles, accounts, worlds and settings stay where they are.

## Performance
- **Optimal FPS is one tested stack.** On top of the core mods (Sodium, Lithium,
  FerriteCore, ImmediatelyFast, Entity Culling, More Culling, Dynamic FPS) it adds
  Sodium Extra, ScalableLux, ModernFix, Krypton and FastQuit. The 40-odd overlapping
  alternatives moved into an "advanced performance mods" drawer. The preset has an
  Undo button.
- **Java tuning.** Games now start with a tuned G1 collector and a fixed heap
  instead of Java's server defaults, which cuts collector pauses (the periodic
  frame spikes). ZGC and plain Java defaults are options per profile. Java 25
  profiles use compact object headers.
- **Memory recommendation.** "Recommend" next to Game memory picks a limit from the
  computer's RAM and the profile's mods (never more than half the RAM).
- Removed AsyncParticles (archived upstream) and the OptiPainting build made for
  1.21.10. Mobile no longer turns BadOptimizations on by default.

## Look and feel
- New default theme, **Nightfall**, in Vesper violet. Tide, Solstice, Ion and
  Custom themes are still there; built-in themes now tint every surface to match.
- Inter font, rounded cards, eased hover fades, smooth scrolling, a compact top
  navigation and focus rings that only show when you use the keyboard.
- The in-game HUD menu and wardrobe use your launcher theme colours, with rounded panels, hover fades and a short
  open animation.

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
1. Launch an existing profile. Does it still sign in and start?
2. Open Performance > Preset options and press Optimal FPS, then Undo.
3. Compare FPS and stutter with Java tuning on Balanced and on Java defaults.
4. Try a few headwear and halo pieces in the wardrobe (Right Shift > Wardrobe).
5. Switch between all five themes, including Custom.
6. Try Update all on a profile with Modrinth mods, and the Screenshots page.
