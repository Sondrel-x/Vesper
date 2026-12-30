# Versions

## Target (verified in code at 3a5e820)
| Part | Version |
| --- | --- |
| Minecraft | 1.21.11 |
| Java for the game | 21. The launcher can also prepare 25 for versions that need it |
| Fabric Loader used by the launcher | 0.20.1. The HUD needs 0.18.0 or newer |
| HUD compiled with | Loader 0.18.4, Mixin 0.17.0+mixin.0.8.7, MixinExtras common 0.4.1 |
| Fabric API | 0.141.7+1.21.11 |
| Sodium | 0.8.12, exact, because engine hooks target its classes. 0.8.15 exists |
| Lithium | 0.21.4 |
| VulkanMod | 0.6.8 |
| LWJGL | 3.3.3 from Mojang. `GameJava.checkLwjgl` stops Java versions it may crash on |

The launcher lists 26.3 down to 1.21.1. The HUD and engine are for 1.21.11 only.

## Names
| Set | Example | Where |
| --- | --- | --- |
| Intermediary | `class_310`, `method_1507` | Vesper's HUD and engine source |
| Mojang | `Minecraft`, `setScreen` | New mods, the examples here, 26.x |
| Yarn | `MinecraftClient` | Old tutorials. Ends at 1.21.11 |

Never paste one set into code that uses another.

## Moving to 26.x (Fabric docs, not tried here)
- Mods built for 1.21.11 or older do not work on 26.1, not even to compile against.
- 26.1 is not obfuscated. The Loom plugin is `net.fabricmc.fabric-loom`, the `mappings` line goes away, `modImplementation` becomes `implementation`, `remapJar` becomes `jar`, and Java is 25.
- Access wideners change `named` to `official`.
- From 26.2 the game has an optional Vulkan backend, and **raw OpenGL calls in mods are not supported**. Go through Blaze3D. So every raw GL call added today is work later.
- Newest in the docs: 26.4.
- Loom `migrateMappings` can convert names. Check mixins by hand after it: target strings, descriptors and moved code.
