# Vesper's Vulkan path: what it does, what it cannot do

Everything here is off by default and test only. OpenGL still draws every game frame. Vesper's Vulkan path draws terrain
only, into a separate test window or, when asked, as a picture copied over the finished frame in the game's window.

## The switch

`renderer.backend` in `config/vesper-engine.properties`, or `-Dvesper.engine.renderer.backend=...`:

| Value | Effect |
| --- | --- |
| `auto` (default) | Nothing changes. The module switches decide. |
| `opengl` | `vkdevice`, `vkterrain` and `sodiumbridge` stay off, even when set to `on`. |
| `vulkan` | Switches on the Vulkan terrain path for this render stack. A module set to `off` stays off. |

If the path is refused, or fails later, the screen is unaffected and the `backend` section of `vesper-engine.json` says
why.

## Where the picture goes

`-Dvesper.vkterrain.output=...`, read when `vkterrain` is on:

| Value | Effect |
| --- | --- |
| `window` (default) | The separate test window. |
| `inset` | The top right corner of the game's window, a third of its size. |
| `full` | All of the game's window. Hides everything Vulkan does not draw yet, menus included. |

How `inset` and `full` work:

- `SharedPresenter` draws into three images whose memory and semaphores are exported as Windows handles. It has no window
  or swapchain.
- `GlShare` imports them (`GL_EXT_memory_object_win32`, `GL_EXT_semaphore_win32`) and copies the newest finished one over
  framebuffer 0 right before the buffer swap. It puts back the OpenGL state it touches.
- `SharedRing` decides which image either side may use and which semaphore the next Vulkan submission waits for.
- `SharedSync` asks OpenGL for errors after the semaphore calls of every new Vulkan frame, before the old image goes back
  to Vulkan and before the new one is copied. After an error, those images are never shown again and the module stops.
  What this error check costs has not been measured.
- A frame is handed over only when the GPU has finished it, so OpenGL never waits for Vulkan work that could still fail.
  The picture is therefore a little behind the game, and it runs at its own rate (`vesper.vkdevice.maxFps`, 60).
- Vulkan has to run on the GPU the game's OpenGL context uses. It is matched by device and driver UUID, and
  `vesper.vkdevice.gpu` is ignored.

It needs Windows and those extensions. If they are missing, the GPU does not match, or anything fails later, nothing is
copied and the game's own frame stays on screen. The `vkterrain` entry of `vesper-engine.json` gives the reason. No test
window opens instead.

## Provider matrix (`BackendPlan`, checked by `BackendCheck`)

"Test window" means whichever output is set above.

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

### Order of work

**First: Vulkan terrain inside the real frame, OpenGL for the rest.** The shared images make this possible without items
1, 2, 3, 5 and 7:

1. Share a depth image as well, so OpenGL's entities, particles and water sort correctly against Vulkan's terrain.
2. Draw on demand with the current frame's camera and wait for that frame, instead of running at a separate rate.
3. The real lightmap, fog, chunk fade and animated textures (item 4 above).
4. Hand the image over where the game draws terrain, and skip the game's own terrain only when a finished image is there.

**Then: Vulkan as the only renderer.** That is all seven items above. Items 1 and 2 are a complete graphics backend for the
game and by far the largest part.

### In 2.2

Vulkan will not be the visible renderer in 2.2. What exists should ship as experimental and off by default, or not be
mentioned to players at all. Terrain inside the real frame could be an experimental 2.2 option only if its four steps are
finished and tested in the game; until then nobody can say whether it is faster, because OpenGL and Vulkan then share
every frame and have to wait for each other.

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
- `VkTerrainOutputCheck` (part of `EngineCheck`) covers the hand-over rules without a driver.
- `vesper.engine.vulkan.SharedProbe` runs the hand-over on the machine's real drivers without the game, in a hidden window,
  and checks the pixels OpenGL gets: orientation, inset, restored state, 300 frames, a resize, a simulated device loss and
  the refusal of another GPU. Passed on 2026-12-24 on an RTX 5060 (driver 621.47, Windows 11). Run it on AMD and Intel
  before relying on `inset` or `full` there. The validation layer was not installed, so API misuse that this driver
  tolerates would not have been noticed.
- Not yet run anywhere: `inset` and `full` in a real game, the test window with Sodium in a real game, the mixins applied
  by a real launch, and a real device loss.
