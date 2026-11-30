# Vesper
Vesper is a performance-focused Minecraft Java launcher for Windows with fast launches, account switching, customizable profiles, and built-in Modrinth browsing.

## What’s new in 1.6

Vesper 1.6 adds a free wardrobe for Fabric 1.21.11 profiles with Vesper HUD enabled.

- Open **Wardrobe** in the launcher to equip cosmetics for the selected profile. In Minecraft, open **Right Shift → Wardrobe** to try items on, switch between front and back views, and save up to three outfits.
- Choose from six embroidered capes, four animated wing designs, four headpieces, and four particle trails. The capes use Minecraft’s cape movement. Wings work with a chestplate and without an elytra. Horns and ears remain visible above a helmet.
- Each pair of wings uses six textured faces. Ravenflight used 3,936 in the first wardrobe preview. The geometry change was verified in-game on Java 1.21.11. FPS gains have not been benchmarked.
- The Vesper tab badge takes its tint from equipped headwear and defaults to purple. Local outfits work immediately. Sharing outfits and badges between players requires both clients to enable sharing and use the same deployed wardrobe service. This release does not configure a public service.
- Fixed the wardrobe startup crash and missing cosmetic textures on plain Fabric Loader profiles. Existing wardrobe selections retain their item IDs.

**Windows x64** — run the installer, or download the ZIP and extract the installer. Existing Vesper installations can choose **Update** at startup.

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

You're welcome to inspect Vesper before deciding whether to run it. The links below open the source files from the `Source.zip` bundled with the Vesper 1.6 installer. You can read them right here on GitHub.

- [Windows launcher and Java runtime download](source/1.6/windows/main.go)
- [Windows installer script](source/1.6/installer/setup.nsi)
- [Minecraft account sign-in](source/1.6/src/Accounts.java) and [Windows credential protection](source/1.6/windows/vault_windows.go)
- [Launcher update checks](source/1.6/src/ReleaseUpdates.java) and [all included launcher and HUD source files](source/1.6)

## Windows SmartScreen and download verification

Windows may show **“Windows protected your PC”** when SmartScreen has limited reputation information about a download or its publisher. If you see that warning, you can close the installer while you review the code and check your download. [How Microsoft Defender SmartScreen works](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/smartscreen-reputation)

Download the installer from the [official Vesper 1.6 release](https://github.com/Sondrel-x/Vesper/releases/tag/v1.6). To check your copy, open PowerShell in the folder containing the file and run:

```powershell
Get-FileHash .\Vesper-Launcher-Setup-1.6-Windows-x64.exe -Algorithm SHA256
```

Compare the result with the installer checksum on the [Vesper 1.6 release page](https://github.com/Sondrel-x/Vesper/releases/tag/v1.6).
