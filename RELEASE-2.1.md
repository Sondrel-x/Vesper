## Vesper 2.1 for Minecraft Java Edition

Sign in with a Microsoft account that owns Java Edition. Use **Fabric 1.21.11** with **Vesper HUD** enabled for the shared wardrobe.

| Device | Download | Installation |
| --- | --- | --- |
| Windows x64 | [Setup EXE](https://github.com/Sondrel-x/Vesper/releases/download/v2.1/Vesper-Launcher-Setup-2.1-Windows-x64.exe) or [ZIP](https://github.com/Sondrel-x/Vesper/releases/download/v2.1/Vesper-2.1-Windows-x64.zip) | Run setup or accept the launcher update. The ZIP contains the same installer. |
| Mac with Apple silicon | [ARM64 DMG](https://github.com/Sondrel-x/Vesper/releases/download/v2.1/Vesper-2.1-macOS-arm64.dmg) | Drag Vesper into Applications. |
| Intel Mac | [x64 DMG](https://github.com/Sondrel-x/Vesper/releases/download/v2.1/Vesper-2.1-macOS-x64.dmg) | Drag Vesper into Applications. |
| Android testing build | [APK](https://github.com/Sondrel-x/Vesper/releases/download/v2.1/Vesper-Mobile.apk) | Debug-signed. Download only from this repository. Back up local worlds before changing installations. |
| iPhone and iPad testing build | [IPA](https://github.com/Sondrel-x/Vesper/releases/download/v2.1/Vesper-Mobile.ipa) | Requires sideloading and JIT support for gameplay. |

### What changed

- **Desktop themes** — Choose Themes → Custom → Customize for 14 colors, a local wallpaper, fonts, panel opacity and a live preview.
- **Desktop performance** — On Fabric 1.21.11, choose Optimal FPS or Optimal FPS + Distant Terrain in Preset options. Each selects 14 additions and checks known conflicts. Distant terrain uses Voxy and needs compatible graphics hardware. Performance varies by system.
- **Android and iOS** — Open profile content → Launcher theme to choose a preset or five custom colors. Save and restart for native colors. Eight additional performance mods are available individually alongside existing defaults. Some PvP servers may prohibit BadOptimizations.
- **All platforms** — Vesper HUD now shows server-reported milliseconds alongside names and keeps the V badge in Tab. Shared wardrobe support continues on Fabric 1.21.11.

Back up mobile worlds before updating. Android testing builds can have different signing keys. If Android rejects the update, preserve your data before changing installations.

Mac builds are ad hoc signed and have no Apple notarization. macOS may block opening the app. Mobile builds use the [Amethyst Android](https://github.com/AngelAuraMC/Amethyst-Android/tree/9423d6054115767b56de7ed0b83ed18fc1eba3c2) and [Amethyst iOS](https://github.com/AngelAuraMC/Amethyst-iOS/tree/f98c4133c72d39e06ceac42b57cc4477c52105fc) runtimes under LGPL-3.0. Vesper changes are in the mobile directory at this tag.

Automated checks cover packaging, wardrobe placement, theme rendering and profile controls. Physical phone gameplay and live multiplayer rendering across devices still need player testing. Please include your device, Minecraft version and steps to reproduce any issues. SHA256SUMS.txt lists the download checksums.
