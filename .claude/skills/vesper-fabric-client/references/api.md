# Fabric API for 1.21.11

Sources: fabric-docs `211e8fd`, Fabric API 0.141.1.

| Want | Use |
| --- | --- |
| Every client tick | `ClientTickEvents.END_CLIENT_TICK` |
| HUD | `HudElementRegistry.attachElementBefore/After(VanillaHudElements.X, id, element)` |
| Draw in the world | `WorldRenderEvents`, keep it short |
| Join and leave | `ClientPlayConnectionEvents.JOIN`, `DISCONNECT` |
| Screens | `ScreenEvents`, or a mixin |
| Client to server packet | `PayloadTypeRegistry.playC2S()`, `ClientPlayNetworking.send` |
| Server to client packet | `PayloadTypeRegistry.playS2C()`, `ServerPlayNetworking.send` |
| Fluids | `FluidVariantRendering`. A bucket is 81,000 units |
| Private members | An accessor mixin, or a class tweaker (Loader 0.18.0+, Loom 1.12+) |

`canSend` first: a server without the mod does not know the packet.

## Automatic tests
- Loader JUnit for logic that needs registries.
- Client game tests with `-Dfabric.client.gametest`, and server game tests.
- Loom `ClientProductionRunTask` starts the real jar with a virtual screen, `ServerProductionRunTask` the server.

## Servers
Paper and Spigot plugins (Kody Simpson, CodedRed) are another platform and do not load on Fabric. On a Fabric server use Fabric server mods or datapacks.
