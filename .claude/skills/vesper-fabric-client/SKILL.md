---
name: vesper-fabric-client
description: Build Fabric 1.21.11 client mods - setup, entry points, keys, events, packets.
---

# Fabric client mods

Changing game code: vesper-mixins. Drawing: vesper-gui-hud. Builds: vesper-java-build.

## Start
1. Look for a Fabric API event first. Write a mixin only if there is none.
2. Vesper's HUD uses intermediary names (`class_310`). New mods use Mojang names. The examples use Mojang names.
3. Client classes go in the `client` entry point only. One client import in common code crashes a dedicated server.

## Rules (Verified: Fabric docs and the compiled examples)
- Keys: `KeyBindingHelper` with `KeyMapping.Category.register`, read in `ClientTickEvents.END_CLIENT_TICK` with `while (key.consumeClick())`.
- Clear per-server state on `ClientPlayConnectionEvents.DISCONNECT`, or data leaks into the next server.
- Packets: a payload record with a `StreamCodec`, registered in the common entry point on both sides, before use.
- The server checks target, range, cooldown and permission. The client is only a request.
- Payload receivers run on the game thread. Keep them short.
- Never touch the world or player from another thread. Use `Minecraft.execute`.
- State `depends` honestly in `fabric.mod.json`. An exact Minecraft version is right for a mod with many mixins.

## Examples
[DemoClient.java](examples/DemoClient.java) (key, HUD, cleanup), [Net.java](examples/Net.java) (packet), [fabric.mod.json](examples/fabric.mod.json). They use `FpsElement` from vesper-gui-hud and the mixins from vesper-mixins.

More: [api.md](references/api.md)

## Testing
1. Compile. 2. Start a client with the mixin audit. 3. Start a dedicated server if it has a common part. 4. Join, leave, join another server. 5. Try the key while a chat or menu is open.

## Compatibility
1.21.11, Java 21, Loader 0.18.4+, Fabric API 0.141.1+. Checked: compiled and loaded in a real client and server. Not checked: used in a world. For 26.x see [versions](../vesper-knowledge/references/versions.md).
