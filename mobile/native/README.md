# Standalone Vesper Mobile preview

One shared game profile is staged into two native packages. The Android build uses the Amethyst Android runtime and the iPhone build uses the Amethyst iOS runtime at the revisions pinned in prepare.py. Each installs Vesper's Fabric version, mod files, options, and touch binding into its own instance. Players sign in with a Microsoft account that owns Java Edition. The original runtime licenses and credits apply.

The GitHub Actions workflow builds preview packages on Linux and macOS. The device selector in mobile/download/index.html reads a mobile-preview GitHub release and offers the matching Vesper-Mobile.apk or Vesper-Mobile.ipa once published. Only publish a package after on-device testing. Android debug builds use the upstream development signing configuration.

## Microsoft registration

Both platforms use the public Sonder Launcher application ID 588de1f6-0b32-43b0-a17e-69aac35fb4a4, consumer accounts, authorization code with PKCE, and the desktop Xbox and Minecraft scopes. The registration must accept the public-client redirects http://localhost/ for Android and dev.sondrel.vesper://auth for iOS. Never embed a client secret. The repository does not manage the Entra registration.

## Phone verification

On a clean install, sign in, tap Play, reach the 1.21.11 title screen, enter a world, and open Vesper from the touch layout. Repeat after relaunch and verify saved account and settings. iPhone installation and JIT support are device-side prerequisites. A package build alone does not establish that gameplay works on a phone.

## Vesper native launcher design

Android uses a custom Vesper home with desktop-matched mint/teal colors, a dedicated active-profile card, direct profile creation and content management, pinned Play, and tool shortcuts. The profile editor, settings and account bar share the native palette. The shared library UI on both platforms keeps Modrinth and local file management. Runtime source and credits remain available. Native CI and a physical phone test are required before release; iOS native shell and launcher-side wardrobe are not part of this Android design change.
