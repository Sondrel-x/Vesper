# Vesper Mobile

Vesper Mobile is a standalone Minecraft Java launcher preview for Android and iPhone. The default Vesper profile uses Minecraft 1.21.11 and Fabric Loader 0.19.5, with the Vesper HUD, wardrobe, optional performance mods, resource packs and touch controls.

| Phone | Download | Install |
| --- | --- | --- |
| Android | [Latest Android preview ZIP](https://github.com/Sondrel-x/Vesper/actions/runs/46569481562/artifacts/15450700114) | Extract the ZIP and open Vesper-Mobile.apk. |
| iPhone | [Last verified iPhone loader-fix preview ZIP](https://github.com/Sondrel-x/Vesper/actions/runs/46567612772/artifacts/15448269157) | Extract the ZIP in Files, then install Vesper-Mobile.ipa with SideStore or your existing sideloading tool. Enable JIT before launching Java. |

The Android profile-manager preview passed native compilation and staged content verification. The new iPhone profile-manager build is still being verified; the linked iPhone fallback includes the loader fix but not the new profile manager.

[Current mobile build and artifacts](https://github.com/Sondrel-x/Vesper/actions/runs/46569481562)

Sign in to GitHub to download the ZIP. Sign in to Vesper using a Microsoft account that owns Minecraft Java Edition. First launch requires internet. Existing iPhone testers should use their existing signing account to install over a previous build.

## Profile customization

In a build containing the new profile manager:

1. Open the profile list and create a **Vesper profile** to give it its own game directory and default Vesper content.
2. On iPhone, tap the saved Fabric profile in the profile list to select it and open its Mods and Resource Packs library. Tap its info button for settings. On Android, select a saved profile in the launcher dropdown and tap **Mods & resource packs** on the main page. The edit button remains for profile settings.
3. Use **Installed** to enable, disable or remove individual files and enable optional bundled optimizations. Required bundled dependencies are enabled automatically.
4. Choose **Modrinth** to search compatible content and install a project and its required dependencies.
5. Use **Import files** to add local JAR mods or ZIP resource packs. Multiple files may be selected.
6. Return to the profile list and launch the selected profile. Activate resource packs in Minecraft's resource-pack menu. Restart Minecraft after changing mods.

The current supported Vesper preset is Minecraft Java 1.21.11. Mods that depend on desktop-only renderers may not work on a phone. Native file-picker behavior, live Modrinth downloads, JIT, and gameplay still require physical-device verification.

From the Minecraft title screen, tap **Vesper** for resource packs and performance controls. In a world, open the pause menu and tap **Vesper** for the wardrobe and HUD editor.

## Controllers, keyboard, and mouse

Pair a controller through your phone's Bluetooth settings or use a compatible USB adapter. On iPhone, open **Controller configuration**; on Android, open **Controller settings → Change controller key bindings**. For physical keyboards and mice, use Minecraft's **Options → Controls**. Right Shift opens the Vesper HUD.

Specific controller models, adapters, and game performance still need physical-device testing.

## Developer checks

Run `node mobile/profiles/test-content.cjs` from the repository root to test the shared profile editor with a mocked native bridge and Modrinth API. GitHub Actions builds both native launchers and verifies staged game content.
