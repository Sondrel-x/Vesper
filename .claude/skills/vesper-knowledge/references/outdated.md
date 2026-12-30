# Tutorial code that no longer fits 1.21.11

Kaupenjoe's playlist teaches 1.21.1. The first two groups come from comparing his own branches (`62` to `66`) plus the Fabric docs, in Yarn names as he uses them.

| Tutorial | 1.21.11 |
| --- | --- |
| `drawTexture(RenderLayer::getGuiTextured, ...)` | `drawTexture(RenderPipelines.GUI_TEXTURED, ...)` (since 1.21.6) |
| `BlockRenderLayerMap.INSTANCE.putBlock(b, RenderLayer.getCutout())` | `BlockRenderLayerMap.putBlock(b, BlockRenderLayer.CUTOUT)` (since 1.21.6) |
| Block entity data in NBT methods | `ReadView` / `WriteView` (since 1.21.6) |
| `render(entity, ..., vertexConsumers, light)` | `createRenderState`, `updateRenderState`, then `render(state, matrices, queue, camera)` (by 1.21.10) |
| `world.isClient` field, `entity.getWorld()` | `isClient()`, `getEntityWorld()` (by 1.21.10) |
| `ArmorItem`, `MiningToolItem` | Settings on a normal `Item` (since 1.21.5) |
| `ModelTransformationMode` | `ItemDisplayContext` (since 1.21.5) |
| Trade factory `(entity, random)` | `(world, entity, random)` (1.21.11) |

| Other habit | Use instead |
| --- | --- |
| `HudRenderCallback` | `HudElementRegistry` |
| RGB text colours `0xFFFFFF` | ARGB `0xFFFFFFFF`, or the text is invisible (since 1.21.6) |
| `new Identifier(a, b)` | `Identifier.of` (Yarn), `Identifier.fromNamespaceAndPath` (Mojang) |
| `PacketByteBuf` packets by hand | Payload record with a `StreamCodec` |
| `glBegin`, or `GL11` inside a mod | Blaze3D `RenderPipeline` and `GuiGraphics` |
| `LocalCapture` in a mixin | MixinExtras `@Local` |
| `@Redirect` | MixinExtras `@WrapOperation` |
| GeckoLib 3 or 4 code | GeckoLib 5. The Blockbench steps still help |
| Forge or NeoForge events, Spigot plugins | A different platform. Take the idea only |
| Username and password login, Yggdrasil | Microsoft sign-in with PKCE |
| "Install OptiFine", "add 16 GB RAM" | Vesper's tested mods, and read the log |
| Vulkan render passes and framebuffers | Dynamic rendering is simpler where supported |
| Unreal Nanite, Unity `DrawMeshInstanced` | Only the principle carries over |
