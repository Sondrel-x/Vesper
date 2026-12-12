## Vesper 2.0 for Minecraft Java Edition

Sign in with a Microsoft account that owns Java Edition. Use **Fabric 1.21.11** with **Vesper HUD** enabled for the shared wardrobe.

| Device | Download | Installation |
| --- | --- | --- |
| Windows x64 | [Setup EXE](https://github.com/Sondrel-x/Vesper/releases/download/v2.0/Vesper-Launcher-Setup-2.0-Windows-x64.exe) or [ZIP](https://github.com/Sondrel-x/Vesper/releases/download/v2.0/Vesper-2.0-Windows-x64.zip) | Run setup or accept the launcher update. The ZIP contains the same installer. |
| Mac with Apple silicon | [ARM64 DMG](https://github.com/Sondrel-x/Vesper/releases/download/v2.0/Vesper-2.0-macOS-arm64.dmg) | Drag Vesper into Applications. |
| Intel Mac | [x64 DMG](https://github.com/Sondrel-x/Vesper/releases/download/v2.0/Vesper-2.0-macOS-x64.dmg) | Drag Vesper into Applications. |
| Android testing build | [APK](https://github.com/Sondrel-x/Vesper/releases/download/v2.0/Vesper-Mobile.apk) | Debug-signed. Download only from this repository. Back up local worlds before changing installations. |
| iPhone and iPad testing build | [IPA](https://github.com/Sondrel-x/Vesper/releases/download/v2.0/Vesper-Mobile.ipa) | Requires sideloading and JIT support for gameplay. |

### What changed

- **Cross-platform wardrobe** — Open **Right Shift → Wardrobe** on desktop or use the **Vesper** touch button on mobile. Players on compatible builds can see one another’s V in Tab, even with an empty outfit. Turn on **Cosmetics** to share outfits and see capes, wings, trails, headwear, halos and companions.
- **Helmet fit** — Headwear and companions adjust when you equip or remove a helmet. Halos account for the height of the headwear and companion.
- **Desktop** — macOS gets native Apple silicon and Intel packages with bundled Java runtimes and Keychain support. Find the Java skin editor under **Account**.
- **Mobile** — New Fabric 1.21.11 profiles include all 16 performance options by default, including Competitive PvP profiles. Review mods in your profile before playing. Some PvP servers may prohibit BadOptimizations. Performance varies by device.

Mac builds are ad hoc signed and have no Apple notarization. macOS may block opening the app. Mobile builds use the [Amethyst Android](https://github.com/AngelAuraMC/Amethyst-Android/tree/9423d6054115767b56de7ed0b83ed18fc1eba3c2) and [Amethyst iOS](https://github.com/AngelAuraMC/Amethyst-iOS/tree/f98c4133c72d39e06ceac42b57cc4477c52105fc) runtimes under LGPL-3.0. Vesper changes are in the mobile directory at this tag.

Automated checks cover packaging, wardrobe placement and simulated sharing. Physical phone gameplay and live multiplayer rendering across devices still need player testing. Please include your device, Minecraft version and steps to reproduce any issues. SHA256SUMS.txt lists the download checksums.
