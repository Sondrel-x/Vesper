# Standalone Vesper Mobile preview

One shared game profile is staged into two native packages. The Android build uses the Amethyst Android runtime and the iPhone build uses the Amethyst iOS runtime at the revisions pinned in prepare.py. Each installs Vesper's Fabric version, mod files, options, and touch binding into its own instance. Players sign in with a Microsoft account that owns Java Edition. The original runtime licenses and credits apply.

The GitHub Actions workflow builds preview packages on Linux and macOS. The device selector in mobile/download/index.html reads a mobile-preview GitHub release and offers the matching Vesper-Mobile.apk or Vesper-Mobile.ipa once published. Only publish a package after on-device testing. Android debug builds use the upstream development signing configuration.

## Sodium licence notice

Both apps bundle the unmodified Sodium jar pinned in source/1.9/resources/catalog.tsv. prepare.py writes its authors, licence, links and full licence text to vesper/vesper-licences and into the Open-source licences section at the bottom of the profile content screen. licences.py uses `mobile/licences/sodium-fabric-0.8.12+mc1.21.11.txt` (the jar's name with .txt) if present, otherwise the licence files inside the jar. One file must hold the PolyForm Shield 1.0.0 title and all its sections in order, otherwise prepare.py stops. In that case, save an exact copy from Sodium's official source, including any "Required Notice:" lines, under that name. The check covers the structure, not the wording, so read a saved copy against the official text. package_content.py repeats the check on the staged files and compares them with the finished app. Test with `python3 mobile/native/test_licences.py`. Set `VESPER_SODIUM_JAR` to the pinned jar's path to include the check of the real jar, which is skipped when the jar is not found.

## Microsoft registration

Both platforms use the public Sonder Launcher application ID 588de1f6-0b32-43b0-a17e-69aac35fb4a4, consumer accounts, authorization code with PKCE, and the desktop Xbox and Minecraft scopes. The registration must accept the public-client redirects http://localhost/ for Android and dev.sondrel.vesper://auth for iOS. Never embed a client secret. The repository does not manage the Entra registration.

## Phone verification

On a clean install, sign in, tap Play, reach the 1.21.11 title screen, enter a world, and open Vesper from the touch layout. Repeat after relaunch and verify saved account and settings. iPhone installation and JIT support are device-side prerequisites. A package build alone does not establish that gameplay works on a phone.

## Vesper native launcher design

Android uses a custom Vesper home with desktop-matched mint/teal colors, a dedicated active-profile card, direct profile creation and content management, pinned Play, and tool shortcuts. The profile editor, settings and account bar share the native palette. The shared library UI on both platforms keeps Modrinth and local file management. Runtime source and credits remain available. iOS uses the same desktop palette in its native navigation, a Vesper profile landing card, matching profile rows and Play button, direct profile creation, and Vesper release news. Native CI and physical phone tests are required before release; launcher-side wardrobe is not part of this design change.

Android content uses a focusable full-screen dialog and resizes for the soft keyboard. Sign-in callback failures display a sanitized error code without exposing OAuth credentials. The actual Microsoft login failure still requires a tester's redacted error message and registration checks.

## Android token exchange

Code redemption uses the same public-client PKCE fields as the desktop client, and refresh requests omit the redirect URI. Token endpoint errors report HTTP status, safe OAuth error identifier and AADSTS numeric error only, not credentials or raw response bodies. If AADSTS7000218 occurs, check that the registered localhost redirect is under Mobile and desktop applications and the public-client configuration is correct. Actual sign-in must be verified on a tester device.
