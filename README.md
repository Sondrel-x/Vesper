# Vesper

**[Download Vesper 2.2 for Windows x64 — Full installer](https://github.com/Sondrel-x/Vesper/releases/download/v2.2/Vesper-Launcher-Setup-2.2-Windows-x64.exe)**

New to Vesper? Run Setup and choose **Install**. Java 21 and the pack collection are included. Existing users can close Minecraft and Vesper and run the [in-place updater](https://github.com/Sondrel-x/Vesper/releases/download/v2.2/Vesper-2.2-Update.exe) instead.

[Windows 2.2 release notes](https://github.com/Sondrel-x/Vesper/releases/tag/v2.2) · [Mac and mobile 2.1 downloads](https://github.com/Sondrel-x/Vesper/releases/tag/v2.1)

## Minecraft Java Edition

Sign in with a Microsoft account that owns Java Edition. Use **Fabric 1.21.11** with **Vesper HUD** enabled for the shared wardrobe.

| Device | Download | Installation |
| --- | --- | --- |
| Windows x64 · 2.2 | [Full setup EXE](https://github.com/Sondrel-x/Vesper/releases/download/v2.2/Vesper-Launcher-Setup-2.2-Windows-x64.exe) or [portable ZIP](https://github.com/Sondrel-x/Vesper/releases/download/v2.2/Vesper-2.2-Windows-x64.zip) | Setup adds desktop and Start menu shortcuts. The portable ZIP downloads Java on first launch. |
| Mac with Apple silicon | [ARM64 DMG](https://github.com/Sondrel-x/Vesper/releases/download/v2.1/Vesper-2.1-macOS-arm64.dmg) | Drag Vesper into Applications. |
| Intel Mac | [x64 DMG](https://github.com/Sondrel-x/Vesper/releases/download/v2.1/Vesper-2.1-macOS-x64.dmg) | Drag Vesper into Applications. |
| Android testing build | [APK](https://github.com/Sondrel-x/Vesper/releases/download/v2.1/Vesper-Mobile.apk) | Debug-signed. Download only from this repository. Back up local worlds before changing installations. |
| iPhone and iPad testing build | [IPA](https://github.com/Sondrel-x/Vesper/releases/download/v2.1/Vesper-Mobile.ipa) | Requires sideloading and JIT support for gameplay. |

### What changed in 2.1

- **Desktop themes** — Choose Themes → Custom → Customize for 14 colors, a local wallpaper, fonts, panel opacity and a live preview.
- **Desktop performance** — On Fabric 1.21.11, choose Optimal FPS or Optimal FPS + Distant Terrain in Preset options. Each selects 14 additions and checks known conflicts. Distant terrain uses Voxy and needs compatible graphics hardware. Performance varies by system.
- **Android and iOS** — Open profile content → Launcher theme to choose a preset or five custom colors. Save and restart for native colors. Eight additional performance mods are available individually alongside existing defaults. Some PvP servers may prohibit BadOptimizations.
- **All platforms** — Vesper HUD now shows server-reported milliseconds alongside names and keeps the V badge in Tab. Shared wardrobe support continues on Fabric 1.21.11.

Back up mobile worlds before updating. Android testing builds can have different signing keys. If Android rejects the update, preserve your data before changing installations.

Mac builds are ad hoc signed and have no Apple notarization. macOS may block opening the app. Mobile builds use the [Amethyst Android](https://github.com/AngelAuraMC/Amethyst-Android/tree/9423d6054115767b56de7ed0b83ed18fc1eba3c2) and [Amethyst iOS](https://github.com/AngelAuraMC/Amethyst-iOS/tree/f98c4133c72d39e06ceac42b57cc4477c52105fc) runtimes under LGPL-3.0. Vesper changes are in the mobile directory at this tag.

Automated checks cover packaging, wardrobe placement, theme rendering and profile controls. Physical phone gameplay and live multiplayer rendering across devices still need player testing. Please include your device, Minecraft version and steps to reproduce any issues. SHA256SUMS.txt lists the download checksums.

## Previous update · 1.9


Launch a **Fabric 1.21.11** profile with **Vesper HUD enabled**, then press **Right Shift → Wardrobe**.

- **37 wing designs.** Open **Wings** for Aurora Bat’s peaked violet membranes, Glass Seraph’s gold feathers, and Star Blades’ mechanical spokes. Thirteen new pairs include Twin Seraph, Wildwood, Graveborn, Deep Echo, Astral Rook, and Red Lightning. Wings fold closer while standing and spread during movement or gliding.
- **20 animal companions.** Open **Companions** to equip a cat resting across your helmet, a curled fox, a rabbit with tucked paws, or a shoulder parrot. Look for paw stretches, ear twitches, hops, and wing flutters.
- **Armor and cosmetic placement.** Headwear fits above the vanilla helmet crown. Halos rise over head-mounted pets, with extra room for rabbit ears. Equipped wardrobe items stay visible during invisibility. Movement trails pause while sneaking.
- **Capes, outfits, and sharing.** Browse all six categories in the wardrobe and save combinations in **Outfits**. The updated wardrobe service supports the 13 additional wing IDs while preserving compatible outfits and Tab badges for older clients. Multiplayer display of the new pairs requires the updated service and client.
- **Right Shift HUD.** Open **Widgets** for speed, online players, server address, hearts, saturation, sprint, and clock. Use **Move / resize HUD** to place them and **Potion effects** to choose what appears.

See the Windows downloads above for the current installer and portable build.

## Previous update · 1.8

Open **Right Shift → Wardrobe** in a Fabric 1.21.11 profile with Vesper HUD enabled.

- **Trails follow your footsteps.** Equip Frost Steps, Rose Ash, Cinderwake, or Grave Lights under **Trails**. Walk in rear third-person (F5) to see the effect.
- **Multiplayer cosmetics and tab badges.** Updated Vesper clients automatically connect to the shared wardrobe service. Players using Vesper appear with a V in Tab, including players with an empty outfit. The **Cosmetics** switch controls outfit rendering and sharing.
- **Cape visibility.** Equipped Vesper capes now draw through the same player rendering layer as headwear.
- **Sleepy’s signature cape.** Velvet Rose is a crimson rose on dark plum with gold stitching. Slwi and _Sondrel can equip it under **Capes**.

**Windows x64** — use the launcher's **Update** prompt or download the installer below. The ZIP contains the same installer.

## Previous update · 1.5

- **Show Vesper on Discord.** Open **Settings → Game → Show Vesper on Discord while playing**, then launch Minecraft directly from Vesper. Friends can see the purple Vesper logo and a **Vesper on GitHub** button. Sharing is off by default. You can close the launcher and keep playing. The activity ends when you quit your last Vesper-launched game or switch sharing off.
- **See Speed in the potion HUD.** On a Fabric 1.21.11 profile with Vesper HUD enabled, press **Right Shift → Potion effects → Speed**. You can set its visibility even before drinking a potion. Active Speed appears first, and effects draw above the scoreboard when the two overlap. Use **Right Shift → Move / resize HUD** to reposition the widgets.
- **Less work while rendering and browsing.** The HUD caches widget positions and scales, and the profile content list does fewer filesystem checks when listing installed mods. These changes target CPU and disk work. FPS gains will vary.
- **PvP mod warning.** Look under **Performance → Choose performance mods**, **Performance → Preset options**, or the installed mod row in **Profiles → select a profile → Mods**. BadOptimizations carries a warning (some PvP servers may ban players for using this mod; check their rules).
- **Settings and shutdown fixes.** Opening **Settings** skips loading hidden mod and resource-pack lists. Vesper disconnects Discord in the background, and ending the Windows launcher process closes its Java window.
- **Windows installer and branding.** The familiar Vesper setup screen is back with an install-location picker and a Finish screen. The installer bundles the launcher's Java runtime. Task Manager identifies the launcher as **Vesper Launcher**, and startup failures can show a diagnostic log path.

## Previous update · 1.4

- Delete a profile from **Profiles**. Vesper asks for confirmation and keeps its worlds, mods, and settings in a backup folder. An empty library now offers Create profile and Import modpack.
- Choose **Resource Packs → Share selection** to reuse your enabled texture packs in the same order across existing and future profiles on their next launch. Individual profiles can still change their selections.
- Toggle a mod, resource pack, or shader without losing your scroll position or search filter.
- Browse Modrinth results as you type. Results stay filtered by profile compatibility, and older searches cannot overwrite newer ones.
- On Fabric profiles, use **Performance → Choose performance mods** to enable individual mods or select **Enable all**. Presets also have an Enable all performance options button.
- Fabric 1.21.11 presets include Sodium Relief for item-hover and tooltip stutter. Additional performance choices include Better Block Entities, BadOptimizations, and ThreadTweak.
- For hitches when opening or closing inventories and containers, try **Performance → Menu stutter workaround**. It is off by default and disables raw mouse input and menu background blur for that profile. Switching it off restores the previous settings. Players can also adjust both settings individually. The effect on frame times depends on the system.

## Review the code before installing

You're welcome to inspect Vesper before deciding whether to run it. The links below open the source files from the `Source.zip` bundled with the Vesper 2.1 installer. You can read them right here on GitHub.

- [Windows launcher and Java runtime download](source/1.9/windows/main.go)
- [Windows installer script](source/1.9/installer/setup.nsi)
- [Minecraft account sign-in](source/1.9/src/Accounts.java) and [Windows credential protection](source/1.9/windows/vault_windows.go)
- [Launcher update checks](source/1.9/src/ReleaseUpdates.java) and [all included launcher and HUD source files](source/1.9)

## Windows SmartScreen and download verification

Windows may show **“Windows protected your PC”** when SmartScreen has limited reputation information about a download or its publisher. If you see that warning, you can close the installer while you review the code and check your download. [How Microsoft Defender SmartScreen works](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/smartscreen-reputation)

Download the [Windows 2.2 installer](https://github.com/Sondrel-x/Vesper/releases/download/v2.2/Vesper-Launcher-Setup-2.2-Windows-x64.exe). To check your copy, open PowerShell in the folder containing the file and run:

```powershell
Get-FileHash .\Vesper-Launcher-Setup-2.2-Windows-x64.exe -Algorithm SHA256
```

Compare the result with the installer checksum in [Vesper-Setup-2.2-SHA256.txt](https://github.com/Sondrel-x/Vesper/releases/download/v2.2/Vesper-Setup-2.2-SHA256.txt).
