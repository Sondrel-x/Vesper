## What's new and where to find it

- **Show Vesper on Discord.** Open **Settings → Game → Show Vesper on Discord while playing**, then launch Minecraft directly from Vesper. Friends can see the purple Vesper logo and a **Vesper on GitHub** button. Sharing is off by default. You can close the launcher and keep playing. The activity ends when you quit your last Vesper-launched game or switch sharing off.
- **See Speed in the potion HUD.** On a Fabric 1.21.11 profile with Vesper HUD enabled, press **Right Shift → Potion effects → Speed**. You can set its visibility even before drinking a potion. Active Speed appears first, and effects draw above the scoreboard when the two overlap. Use **Right Shift → Move / resize HUD** to reposition the widgets.
- **Less work while rendering and browsing.** The HUD caches widget positions and scales, and the profile content list does fewer filesystem checks when listing installed mods. These changes target CPU and disk work. FPS gains will vary.
- **PvP mod warning.** Look under **Performance → Choose performance mods**, **Performance → Preset options**, or the installed mod row in **Profiles → select a profile → Mods**. BadOptimizations carries a warning (some PvP servers may ban players for using this mod; check their rules).
- **Settings and shutdown fixes.** Opening **Settings** skips loading hidden mod and resource-pack lists. Vesper disconnects Discord in the background, and ending the Windows launcher process closes its Java window.
- **Windows installer and branding.** The familiar Vesper setup screen is back with an install-location picker and a Finish screen. The installer bundles the launcher's Java runtime. Task Manager identifies the launcher as **Vesper Launcher**, and startup failures can show a diagnostic log path.

## Install or update

Close the launcher and run **Vesper-Launcher-Setup-1.5-Windows-x64.exe**. The alternate ZIP contains the same installer. Existing Vesper 1.4 users can also choose **Update** when prompted at startup. If you tested a preview, open the **Vesper Launcher** desktop shortcut after installation.
