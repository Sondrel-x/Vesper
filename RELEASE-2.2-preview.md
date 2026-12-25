# Vesper 2.2 Preview

A test build of the next Vesper release. It updates your existing Vesper
install in place: profiles, accounts, worlds and settings stay where they are.

## Setups and the Vesper engine
- **Two setups to choose from**, in Preset options and when you create a profile: "Sodium + Vesper engine" (the
  default, OpenGL) and "VulkanMod + Vesper engine" (Vulkan). If a profile contains both Sodium and VulkanMod,
  Vesper asks which one to keep before the game starts, and does not start it with both. The other one is turned off and
  stays in the profile folder. If a mod file cannot be checked completely, Vesper tells you before the launch. With "Play
  via Minecraft Launcher" the last check is when that launcher opens; mods you add after that are not checked.
- **One "Vesper engine" switch per profile**, in Settings. It is on by default. Off turns the whole engine off and leaves
  your mods and other settings alone. If you already turned it off in `config/vesper-engine.properties`, it stays off.
  On by default does not mean faster: there are no benchmark results for that yet.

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

## New in Preview 13
- **VulkanMod rendering (beta, opt-in per profile).** Profile options now have a Rendering backend choice: OpenGL with
  Sodium (default) or VulkanMod. On our test PC (RTX 5060, Ryzen 5 5600G) FPS Boost on VulkanMod averaged 1564 FPS
  against 545 on Sodium, with 78% higher 1% lows and the same settings and picture, at about 1 GB more memory and 1.3 s
  longer startup (5 runs each). It is one PC, and other graphics cards and drivers may differ, so it stays off unless you
  choose it, and the benchmark advisor recommends it only from your own runs on both. With VulkanMod, Sodium and mods
  that need it, shaders, distant terrain and Nvidium are turned off (the options show why). It needs a graphics driver
  with Vulkan 1.2. If a launch crashes in VulkanMod, the crash dialog offers "Switch back to OpenGL".
- **FPS Boost no longer turns on Gnetum.** Measured, it cost about 7% average FPS with no gain in the lows (5 runs each).
  It is still in the advanced drawer for heavy HUDs. Windows Priority Boost stays: removing it lowered FPS and the 1% lows.
- Benchmarks record which rendering backend they ran on.

## New in Preview 12
- **Friends and parties.** A new Friends & party card on Home: add friends by Minecraft name, see who is online and
  where, invite friends to a party, and press **Join** to launch straight into the party leader's server. The leader can
  hand over leadership or remove members. Your server is shown to friends only if you turn that on (party members always
  see the leader's server). Sign-in proves your Minecraft account through Mojang, like joining a server; your Microsoft
  login never goes to Vesper. Your friends list is stored on your computer. Until the Vesper service update goes live,
  the card says friends and parties aren't available yet.
- **Faster for everyone, even with Vesper Render off.** Vesper's own game hooks now load only when their feature is on.
  Measured on the FPS Boost preset in a particle-heavy test: +9% average FPS and +11% on the 1% lows (RTX 5060, same world, 9 runs).
- Pause and options menus reuse the last world image while the game is paused (pixel-identical, about 60–80% higher FPS
  in those menus) when Vesper Render is on. An optional "menus" mode does the same behind the inventory.
- When a launch fails, the launcher explains why and offers one safe fix (with a restore point). Crashes inside Java itself
  now get Java advice instead of "update your graphics driver".
- The Performance page lists recommendations based only on benchmarks you ran yourself.
- Xaero's maps and Iris stay optional in new profiles and show what they cost (the maps cost about 40% of FPS in our tests).
- The standard preset no longer leaves both language loaders off.
- Particle culling from Preview 11 is now off: measured, it skipped no particles (Minecraft 1.21.11 already culls them itself).

## New in Preview 11
- Vesper Render (still off by default) now also refreshes the F3 debug text 4 times a second instead of every frame.
  (This note originally also said it skips particles you can't see; measurements showed it skipped none, and Preview 12 turns it off.)

## Fixed in Preview 10
- Emotes work again (wave, cheer, dance, facepalm). In Preview 06 to 09 they did nothing in game.

## New in Preview 09
- Nvidium (GPU terrain rendering) is picked automatically by Optimal FPS on NVIDIA graphics cards that support it (RTX and GTX 16 series). It stays off in Distant Terrain and Competitive.
- If a crash points at Nvidium, the crash dialog offers "Turn off Nvidium" for that profile.
- Vesper Render milestone 1 (off by default): a checkbox under Choose mods. For now it only checks what your GPU supports and changes nothing you see. If a launch with it on fails, Vesper turns it off.

## New in Preview 08
- Profiles: new profile cards with Play, Mods and More, the selected profile outlined, and when you last played each one.
- Account page rebuilt: all your saved Microsoft accounts in one list, switch with one click, add an account, and a short profile note instead of the large empty box.
- Mods page: a cleaner header bar.
- Intel Mac build is back (its startup check now waits for the launcher instead of a fixed 10 seconds).

## New in Preview 07: the redesign begins
- New top navigation: a floating pill with Home, Profiles, Mods, Performance, Wardrobe and Settings. Your account sits at the top right; click it to switch accounts, add an account, or open Account, Screenshots and Themes.
- The tabs now work while a game is launching (Ctrl+1 to 4 and Ctrl+, too).
- New Home page: a large hero for the active profile with Play, a profile switcher on the arrow next to Play, an account slot between the profile and the right edge (switch or add accounts), and cards for performance, recent worlds and screenshots.
- Jump back in: Play next to a recent world starts Minecraft straight into that world.
- New Performance page: this computer (processor, graphics, memory, display), the two presets side by side, real benchmark results, every performance mod in one searchable list with on/off switches, and a Smoothness card.
- Distant terrain FPS protection: Max FPS, Refresh rate, Custom target or Terrain quality. Distant terrain workers back off below the target and come back above it, with a margin so they do not flip back and forth.
- "Use this preset" opens Preset options with that preset picked, so you can review it before anything changes.

## New in Preview 06
- **Rebuilt cosmetics and wardrobe** from the cosmetics work (see the wardrobe
  notes in the cosmetics thread). Performance presets now also set cosmetic
  render quality: Optimal FPS, Distant Terrain and Competitive each pick a
  lighter cosmetic budget, and your outfits stay as they are.
- Until the wardrobe service is redeployed, full outfits and emotes from 2.2
  only sync as 2.1-compatible outfits; emotes show locally.

## Fixed in Preview 05
- **"Vesper could not access ... being used by another process."** When a mod
  file is held open (usually by a Minecraft that is still running, or a virus
  scan), Vesper now waits and retries, then leaves that file out of this launch
  instead of stopping, and tries again next time. If a profile can't launch
  without it, the message says plainly to close the open Minecraft window.

## Fixed in Preview 04
- **"Multiple installed JARs provide ..." on launch.** When Vesper updated
  preset mods to newer versions, the old copies could stay next to the new ones.
  Vesper now cleans this up automatically before launch: it keeps the version
  the preset wants (or the newest) and moves the extras to `duplicate-mods` in
  the profile folder, so nothing is deleted. Auto-fix does the same first, and
  presets no longer leave old versions behind when a mod updates.
- Error dialogs no longer show a blank button.

## New in Preview 03: performance booster rebuild
- **Vesper reads your hardware**: CPU and threads, memory, every graphics chip
  with its video memory and whether it's integrated or dedicated, OS, Java,
  display refresh rate and whether it's a laptop. Settings > This computer shows
  it with a suggested preset. Nothing leaves your computer.
- **Optimal FPS adapts to it.** For example, C2ME stays off on 4-thread CPUs
  where it costs more than it gives, and Distant Terrain warns first on
  integrated graphics or under 8 GB of memory.
- **Optimal FPS + Distant Terrain is its own tuning.** Each launch sizes Voxy's
  distance, detail and worker threads for your computer. In game, the Vesper
  HUD adapts those worker threads every second: fewer when frames drop or you
  take damage, more when there's headroom, and all of them while you fly or
  explore. Anything you change in Voxy's own settings is kept. Switch it off
  under Settings > Game > Tune distant terrain. Distant terrain only shows what
  your game has loaded or generated; servers that don't send far chunks don't
  get more terrain.
- **Competitive preset** (PvP-safe): proven frame-time fixes only. It leaves out
  mods some servers forbid (BadOptimizations, Better Block Entities), distant
  terrain and C2ME. Vesper has no cheats, but check each server's rules.
- **Every preset change shows a summary**: what was turned on, what was turned
  off (never deleted), anything that failed its check, and how to undo it.
- **Restore points.** Vesper saves one before every preset change: which mods
  are on, preset choices, options.txt and mod configs. Settings > Maintenance >
  Restore points puts a profile back, and saves the current state first so a
  restore can be undone too.
- **Benchmark you can trust.** Right Shift > Benchmark now also records the 0.1%
  low, frame-time spread (pacing) and the preset you used.
  `tools/benchmark_report.py` compares the medians of your runs across
  profiles, and BENCHMARK.md explains how to test fairly.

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
2. Open Preset options and try Optimal FPS, Optimal FPS + Distant Terrain and
   Competitive. Check the summary, then Settings > Maintenance > Restore points.
3. Run Right Shift > Benchmark three times per preset and compare them with
   tools/benchmark_report.py (see BENCHMARK.md).
4. Try a few headwear and halo pieces in the wardrobe (Right Shift > Wardrobe).
5. Switch between Tide, Solstice, Ion and Custom.
6. Try Update all on a profile with Modrinth mods, and the Screenshots page.
