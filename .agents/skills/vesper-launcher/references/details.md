# Launcher details

## Microsoft sign-in
Sources: Microsoft Entra docs `bbad98d` and `source/1.9/src/Accounts.java`.
1. `code_verifier` is random. `code_challenge` is its SHA-256 in base64url without padding.
2. Open the browser with challenge and `state`. Wait on a random local port, with a time limit.
3. Compare `state` exactly, then trade the code together with the verifier.
4. Microsoft token, Xbox token, XSTS token, Minecraft token, then check that the account owns the game.
5. Save the new refresh token each time. Allow only one refresh at once.

Plain `http` redirects are allowed for localhost only. A desktop or phone app cannot keep a secret, so it must not have one.

## Fabric and Mojang files
- Library rules: no rules means allowed. Otherwise the last matching rule decides, and no match means no. See `Platform.java` in vesper-cross-platform.
- The same library in both lists: Fabric's version wins.
- Assets are stored by hash: `objects/ab/abcdef...`.

## Updates
Release tag, file name, exact download URL and SHA-256 must all match (`source/1.9/src/ReleaseUpdates.java`). Drafts and previews are refused. Keep the way back to the last version.

## Electron and Tauri, for comparison only
- Electron brings its own browser and Node. Its rules: load only your own content, context isolation on, sandbox on, a content security policy, check every message to the main process, never block the main process.
- Tauri uses the system's web view and Rust. Smaller, but each system's web view behaves a little differently.
- Assumption: rewriting Vesper in either would cost far more than it gives. The slow part of a start is the game, not the launcher window.
