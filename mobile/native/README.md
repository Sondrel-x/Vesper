# Standalone Vesper Mobile preview

One shared game profile is staged into two native packages. The Android build uses the Amethyst Android runtime and the iPhone build uses the Amethyst iOS runtime at the revisions pinned in prepare.py. Each installs Vesper's Fabric version, mod files, options, and touch binding into its own instance. Players sign in with a Microsoft account that owns Java Edition. The original runtime licenses and credits apply.

The GitHub Actions workflow builds preview packages on Linux and macOS. The device selector in mobile/download/index.html reads a mobile-preview GitHub release and offers the matching Vesper-Mobile.apk or Vesper-Mobile.ipa once published. Only publish a package after on-device testing. Android debug builds use the upstream development signing configuration.

## Desktop HUD

The apps carry the HUD of the desktop build, `source/1.9/resources/vesper-hud.jar`. Build it with its wardrobe first (source/1.9/tools/build-hud.sh, or the compile job of a workflow). mobile/shared_hud.py refuses an older one. Inside the apps it keeps the name `sonder-hud.jar`, which installed profiles already have. A new name would put a second HUD beside the old one.

Test with `python3 mobile/native/test_mobile.py`. It uses made-up files and builds no app.

## Sodium licence notice

Both apps bundle the unmodified Sodium jar pinned in source/1.9/resources/catalog.tsv. The jar is the only source of its licence text. licences.py checks its SHA-512 against the catalog before reading it, and no other file can supply or replace the text. prepare.py copies the jar's licence files byte for byte to vesper/vesper-licences, adds a file with the authors, licence name and links, and shows them all in the Open-source licences section at the bottom of the profile content screen. It stops if the pinned jar has no file with the PolyForm Shield 1.0.0 title and all its sections in order. package_content.py compares the staged files, and then the files in the finished app, with the pinned jar. Changed, missing or additional licence files are refused.

Test with `python3 mobile/native/test_licences.py`. prepare.py runs these tests in every app build with `VESPER_SODIUM_JAR` set to the staged jar, and a missing jar fails there. Without that variable the check of the real jar uses ~/.cache/vesper-dev/mods and is skipped when the jar is not there.

## Microsoft registration

Both platforms use the public Sonder Launcher application ID 588de1f6-0b32-43b0-a17e-69aac35fb4a4, consumer accounts, authorization code with PKCE, and the desktop Xbox and Minecraft scopes. The registration must accept the public-client redirects http://localhost/ for Android and dev.sondrel.vesper://auth for iOS. Never embed a client secret. The repository does not manage the Entra registration.

## Phone verification

On a clean install, sign in, tap Play, reach the 1.21.11 title screen, enter a world, and open Vesper from the touch layout. Repeat after relaunch and verify saved account and settings. iPhone installation and JIT support are device-side prerequisites. A package build alone does not establish that gameplay works on a phone.

## Vesper native launcher design

Android uses a custom Vesper home with desktop-matched mint/teal colors, a dedicated active-profile card, direct profile creation and content management, pinned Play, and tool shortcuts. The profile editor, settings and account bar share the native palette. The shared library UI on both platforms keeps Modrinth and local file management. Runtime source and credits remain available. iOS uses the same desktop palette in its native navigation, a Vesper profile landing card, matching profile rows and Play button, direct profile creation, and Vesper release news. Native CI and physical phone tests are required before release; launcher-side wardrobe is not part of this design change.

Android content uses a focusable full-screen dialog and resizes for the soft keyboard. Sign-in callback failures display a sanitized error code without exposing OAuth credentials. The actual Microsoft login failure still requires a tester's redacted error message and registration checks.

## Android token exchange

Code redemption uses the same public-client PKCE fields as the desktop client, and refresh requests omit the redirect URI. Token endpoint errors report HTTP status, safe OAuth error identifier and AADSTS numeric error only, not credentials or raw response bodies. If AADSTS7000218 occurs, check that the registered localhost redirect is under Mobile and desktop applications and the public-client configuration is correct. Actual sign-in must be verified on a tester device.
