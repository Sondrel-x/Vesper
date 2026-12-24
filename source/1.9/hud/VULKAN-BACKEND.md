# Vesper's Vulkan path: what it does, what it cannot do

Everything here is off by default and test only. The game's own frames are never drawn by Vesper's Vulkan path: it
draws terrain into a separate test window while the normal renderer keeps the screen.

## The switch

`renderer.backend` in `config/vesper-engine.properties`, or `-Dvesper.engine.renderer.backend=...`:

| Value | Effect |
| --- | --- |
| `auto` (default) | Nothing changes. The module switches decide. |
| `opengl` | `vkdevice`, `vkterrain` and `sodiumbridge` stay off, even when set to `on`. |
| `vulkan` | Switches on the Vulkan terrain path for this render stack. A module set to `off` stays off. |

If the path is refused, or fails later, the screen is unaffected and the `backend` section of `vesper-engine.json` says
why.

## Provider matrix (`BackendPlan`, checked by `BackendCheck`)

| Mods | Who draws the game | `opengl` | `vulkan` |
| --- | --- | --- | --- |
| none | vanilla (OpenGL) | supported | test window, meshes from vanilla (`terraincontract`) |
| Sodium 0.8.12+mc1.21.11 | Sodium (OpenGL) | supported | test window, meshes from Sodium (`sodiumbridge`) |
| Sodium, another version | Sodium (OpenGL) | supported | refused |
| Sodium + Iris or Nvidium | Sodium (OpenGL) | supported | refused |
| VulkanMod | VulkanMod (Vulkan) | refused | refused: VulkanMod already is the Vulkan renderer |
| Sodium + VulkanMod | undefined | refused | refused |
| a Sodium bridge for VulkanMod | undefined | refused | refused: none exists |

## Lifecycle

- Resizing, an out-of-date swapchain and a minimised window are handled inside a presenter session.
- `VK_ERROR_DEVICE_LOST` and `VK_ERROR_SURFACE_LOST_KHR` end the session. `RecoveringPresenter` tears it down and starts
  a new one on the same window: at most `vesper.vkdevice.recoveries` (3) per minute, after 250, 500 and 1000 ms.
- `vkterrain` then has no meshes left, so it rebuilds the game's chunks once, as F3+A does. That is visible in the game.
- `-Dvesper.vkdevice.simulateLoss=N` pretends one loss after N frames, to try this without breaking a driver.

## Missing before it could present the game's frames

1. A Vulkan implementation of Minecraft's `GpuDevice` and `CommandEncoder`. Every game texture, buffer and render pass
   is an OpenGL object today.
2. Vulkan versions of the game's shader pipelines.
3. Everything that is not terrain: entities, block entities, particles, sky, clouds, weather, hand, GUI, text.
4. The real lightmap, fog, chunk fade and animated textures. The test window approximates light and freezes animations.
5. The main window without an OpenGL context, with a swapchain on it.
6. The block atlas from somewhere other than an OpenGL readback.
7. An answer for mods that draw with OpenGL directly.

## Sodium and VulkanMod

Read from the shipped jars (Sodium 0.8.12+mc1.21.11, VulkanMod 0.6.8+1.21.11) with `tools/interop-scan`:

- Sodium's metadata declares `breaks: vulkanmod *`, so Fabric refuses to start with both.
- Eight Minecraft methods are overwritten by both, including the ones that set up and draw terrain
  (`class_761.method_74752`, `method_72157`). Only one version can survive.
- VulkanMod replaces the creation of the OpenGL device. Sodium uploads and draws through OpenGL, so it would have
  nothing to draw with.

**Not possible without changing one of them:** loading both and letting one draw what the other built. Overriding the
metadata check does not help, because the last two points remain.

**What works with one submitter on screen:** Sodium without VulkanMod. Sodium builds its meshes and draws the game;
`sodiumbridge` hands copies of the finished meshes and visible-section lists to Vesper's Vulkan test window. It changes
nothing in Sodium, so it costs extra time and memory and saves nothing.

Vesper contains no Sodium or VulkanMod code. The vertex layout was worked out from the outside, by feeding known vertices
to Sodium's encoder and reading the result. Sodium is under Polyform Shield; whether shipping such a bridge is
acceptable has not been reviewed, and it should be before this is ever more than a test.

## Checking it

- `vesper.engine.EngineCheck` runs `RecoveryCheck`, `BackendCheck` and `SodiumBridgeCheck` (no game, Sodium or GPU).
- `tools/interop-scan/SodiumMeshConformance` compares the decoder and the bridge with the real Sodium jar. It needs that
  jar, the mapped game jar and the game's libraries on the classpath. Run it before accepting another Sodium version.
- Not yet run anywhere: the test window with Sodium in a real game, the mixins applied by a real launch, and a real or
  simulated device loss on a GPU.
