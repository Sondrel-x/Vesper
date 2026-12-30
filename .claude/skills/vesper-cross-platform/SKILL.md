---
name: vesper-cross-platform
description: Keep Vesper working on Windows, macOS, Linux, Android and iOS - files, natives, packaging.
---

# Cross-platform

## State at 3a5e820 (Verified)
| System | State |
| --- | --- |
| Windows x64 | Installer and updater, entry point `source/1.9/windows/main.go` |
| macOS arm64 and x64 | App with Java 21 and 25, ad hoc signed, not notarized, `source/1.9/macos/package.sh` |
| Linux | Code paths exist, no desktop package |
| Android, iOS | Amethyst runtime with Vesper's profile, `mobile/native/README.md`. Previews |

## Rules
- Ask for the system in one place. `contains("win")` is also true for "Darwin".
- Folders: Windows `%APPDATA%`, macOS `~/Library/Application Support`, Linux `$XDG_DATA_HOME`. Existing Vesper folders stay where they are.
- Use `Path`, never join with `\` or `/` by hand. Linux tells `Mods` from `mods`, Windows does not.
- File names must be legal on Windows: no `:`, no trailing dot, not `CON`.
- Always name UTF-8. Test a user name with a space and an é.
- Windows cannot replace an open file. Say so, do not lose data.
- Exactly one set of natives per library, with the right processor: [Platform.java](examples/Platform.java).
- Tokens: DPAPI on Windows, Keychain on macOS. Linux needs a decision before a release.
- macOS: OpenGL stops at 4.1, no Vulkan of its own, no mesh shaders.

Phones and packaging: [platforms.md](references/platforms.md)

## Testing
Rules as pure functions with every system as input, on one computer. Then one real start per system before a release. A finished build does not prove that the game runs.

## Compatibility
Platform.java is self-tested on Linux for all six combinations. Windows, macOS and phones were not used here.
