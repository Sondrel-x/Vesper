# Platforms

## Phones (source: `mobile/native/README.md`, general advice is Assumption)
- Java Minecraft runs through a launcher runtime that translates OpenGL. Desktop performance mods need a real test there, one by one.
- iPhone needs JIT and side-loading. That is a condition on the device, not something the app can switch on.
- Sign-in: system browser and PKCE, `dev.sondrel.vesper://auth` on iOS, localhost on Android. No client secret.
- Touch targets at least 48 dp on Android, 44 pt on iPhone. Keep away from cut-outs and the home bar.
- Design for heat: a steady 40 FPS beats 60 for two minutes. Pause work in the background.
- Tablets and foldables: layout by window size, not by device name.
- Slow start on Android: measure with Macrobenchmark and use Baseline Profiles for the app's own screens. They do not speed up Minecraft.

## Packaging
| System | Trust step |
| --- | --- |
| Windows | Authenticode, else SmartScreen warns |
| macOS | Developer ID, notarize, staple. Ad hoc signing is for tests only |
| Linux | Package or AppImage with a checksum |
| Android | Release key, kept offline. A lost key means no more updates |
| iOS | Provisioning profile |

Each file gets a SHA-256 after signing, not before. The updater checks it.

## Tauri and Electron
Reading them is useful for the lists of signing steps. Vesper stays in Java and Swing.
