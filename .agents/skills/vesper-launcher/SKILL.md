---
name: vesper-launcher
description: Work on Vesper's launcher - sign-in, game files, start command, updates, profiles, recovery.
---

# Launcher

Java 21 and Swing in `source/1.9/src/`. It already exists: extend it, do not start a new one in Electron, Tauri or Python.

## Starting a game (Verified in `Game.java`)
1. Read Mojang's version JSON and Fabric's profile.
2. Pick libraries by `rules`, one set of natives.
3. Reuse files whose SHA-1 is right, download the rest, at most 12 at once.
4. Build the command: JVM options, classpath, main class, game arguments. JVM options go in an argument file, because Windows limits the command length.
5. Just before the start check again: settings unchanged, Sodium and VulkanMod not both present.
6. Log to a file. A failure before the process exists is not a crash of the game.

## Rules
- **Network:** only `Net.java`. HTTPS only, redirects checked one by one, size limit, temp file, checksum, then rename.
- **Saving:** write a temp file next to the target, then an atomic move (`Engine.commit`). Missing, damaged and locked are three different cases. Never replace a file with defaults because it could not be read.
- **Sign-in:** system browser, PKCE `S256`, random `state` that is compared, answer on `http://localhost:<port>/`, no client secret. Tokens are stored encrypted by Windows or in Keychain. Never log a token.
- **Players' files:** move, never delete. Offer Undo.
- **Screen:** nothing slow on the Swing thread. Use a worker, then `SwingUtilities.invokeLater`.

## Example
[SafeStore.java](examples/SafeStore.java): crash-safe settings file with self-test.

More: [details.md](references/details.md)

## Testing
`source/1.9/tools/test-launcher.sh <Test>` as a normal user with a scratch `user.home`. Also by hand: no internet, full disk, damaged profile, cancelled sign-in, a path with spaces and é, Minecraft already running.

## Compatibility
Windows and macOS builds exist. Linux has no desktop build yet. Game versions: `Engine.VERSIONS`. Java: `source/1.9/JAVA-12111.md`.
