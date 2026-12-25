# Vesper's Vulkan path: what it does, what it cannot do

Everything here is off by default and test only. OpenGL still draws every game frame. Vesper's Vulkan path draws terrain
only: into a separate test window or, when asked, as a picture copied over the finished frame, or into the game's world
with depth.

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
| `frame` | Experimental. Solid and cutout terrain inside the game's own frame, sorted by depth. Never run in a real game yet. |

How `inset` and `full` work:

- `SharedPresenter` draws into three images whose memory and semaphores are exported as Windows handles. It has no window
  or swapchain.
- `GlShare` imports them (`GL_EXT_memory_object_win32`, `GL_EXT_semaphore_win32`) and copies the newest finished one over
  framebuffer 0 right before the buffer swap. It puts back the OpenGL state it touches.
- `SharedRing` decides which image either side may use and which semaphore the next Vulkan submission waits for.
- `SharedSync` asks OpenGL for errors after the semaphore calls of every new Vulkan frame, before the old image goes back
  to Vulkan and before the new one is copied. `GlShare` asks again after the first copy of that frame; showing the same
  frame again is not checked. After an error, those images are never shown again and the module stops.
  What these error checks cost has not been measured.
- A frame is handed over only when the GPU has finished it, so OpenGL never waits for Vulkan work that could still fail.
  The picture is therefore a little behind the game, and it runs at its own rate (`vesper.vkdevice.maxFps`, 60).
- Vulkan has to run on the GPU the game's OpenGL context uses. It is matched by device and driver UUID, and
  `vesper.vkdevice.gpu` is ignored.

How `frame` differs:

- Each of the three images also has a shared D32_SFLOAT depth image. The same two semaphores cover both.
- Vulkan draws on demand. When the game has drawn the sky and published its visible sections, the render thread asks for
  a frame (`FrameDemand`) and waits until the GPU has finished it. A new window size applies to the frame that asks for it.
- The camera is the one the game draws that frame with: the projection from the game's own uniform buffer times the
  model-view matrix. The culling frustum used by the other outputs leaves out view bobbing and field of view changes.
- `GlCompose` draws the picture into the game's colour and depth textures, only where Vulkan has terrain and only where
  nothing nearer is there. Everything OpenGL draws later is sorted against it.
- Light and fog are the game's own for that frame (`VkTerrainGame.light`): the 16x16 light texture and the fog colour and
  distances are read back from OpenGL, travel with the camera, and are applied as the game's terrain shader does. If they
  cannot be read, the module stops and the game's frame stays as it is. The other outputs keep an approximation without
  time of day or fog.
- The game still draws its own terrain. Vulkan's depth is moved four steps of a 24 bit depth buffer towards the camera so
  that it wins against the same surface. So all terrain is drawn twice, and what is visible is Vulkan's.
- New sections fade in as in the game, if the mesh producer says how far each one is (see "Chunk fade"). `terraincontract`
  does, `sodiumbridge` does not yet: with Sodium they appear at once.
- Still visibly different from the game: block animations stand still, and textures are filtered more simply (nearest
  texel, blended mip levels) than by the game's shader.
- Water and other translucent terrain stay with OpenGL.

The wait is limited to `vesper.vkterrain.waitMs` (50, from 1 to 1000). A late frame is left out and the game's frame stays as it
is. After 30 late frames in a row the module stops. While a session is starting or recovering nothing is waited for. The
`frameInWorld` section of the `vkterrain` entry counts frames asked for, late, unusable or not asked for, and gives the
average and longest wait. What the wait, the readbacks (matrix, light texture, fog), the error checks and the state queries
cost has not been measured.

All three need Windows and those extensions. If they are missing, the GPU does not match, or anything fails later, nothing
is copied or drawn and the game's own frame stays on screen. The `vkterrain` entry of `vesper-engine.json` gives the reason.
No test window opens instead.

### Chunk fade

The game gives every section a visibility from 0 to 1 and mixes its colour with the fog colour by it. A section at 0 is not
invisible: it is drawn, solid, in the fog colour.

1. `terraincontract` reads the values the game is about to write into its uniform buffer for this frame (`FrameMixin`,
   `TerrainContractHook.sections`) and lists the sections below 1 (`TerrainContract.Fades`).
2. The mesh sink gets them right before the frame's section lists, with the same serial (`MeshSink.fades`). This happens
   every frame, also when the lists have not changed and are not sent again.
3. `TerrainFeed` puts them into the same `View` as the lists and the camera. They are used for that frame only.
4. `TerrainPlan` writes one float next to each indirect draw command. `TerrainScene` stores commands and floats in one
   buffer per frame slot, which is rewritten only after that slot's fence, so there is nothing else to free.
5. The vertex shader reads the float as a per-instance attribute, found through the command's `firstInstance`. This needs
   `drawIndirectFirstInstance` besides `multiDrawIndirect`. Without either there is one draw per section, with the
   attribute bound at that section's value.

Which sections are drawn, and in which order, does not depend on the fades.

If a value is not there, the section is drawn fully visible, never with an older value. `vesper-engine.json` counts these
cases in the `feed` section of `vkterrain`: `framesWithoutFades` (the producer sent none), `framesWithStaleFades` (they
belonged to another frame) and `sectionFadesUnknown` (a value was unusable). `window`, `inset` and `full` never fade,
because they do not know the fog colour.

**With Sodium.** Vulkan needs no change for it. The producer (`SodiumMeshes.frame`) has to:

- call `sink.fades(serial, fades)` right before `visible` or `repeated`, with the same serial, in every frame in which it
  knows the values, also when nothing is fading (`Fades.NONE`);
- list each section below full visibility once, with the value Sodium draws it with in that frame, not one computed from a
  clock. `TerrainContract.FadeCollector` does the listing and counts unusable values;
- send nothing if it cannot read them. Sections then appear at once, as today.

Not checked yet: how Sodium stores its fade, and whether its shader mixes with the fog colour in the same way. If it does
not, the values have to be converted, or `frame` differs from Sodium's picture while a section fades.

## Provider matrix (`BackendPlan`, checked by `BackendCheck`)

"Test window" means whichever output is set above. The `backend` section of `vesper-engine.json` names the real one: with
`inset`, `full` or `frame`, `support` is `test-in-game-window` and `vulkanInGameWindow` replaces `vulkanTestWindow`.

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
4. Animated textures and the game's texture filtering in every output, chunk fade with Sodium, and lightmap, fog and chunk
   fade outside `frame`.
5. The main window without an OpenGL context, with a swapchain on it.
6. The block atlas from somewhere other than an OpenGL readback.
7. An answer for mods that draw with OpenGL directly.

### Order of work

**First: Vulkan terrain inside the real frame, OpenGL for the rest.** The shared images make this possible without items
1, 2, 3, 5 and 7:

1. Written, checked only by `SharedProbe`: a shared depth image, so OpenGL's entities, particles and water sort correctly
   against Vulkan's terrain (`frame`).
2. Written, checked only by `SharedProbe`: drawing on demand with the current frame's camera, with a bounded wait (`frame`).
3. Written, checked only by `SharedProbe`: the game's lightmap, fog and chunk fade (`frame`). Missing, in this order:
   - Chunk fade with Sodium: `sodiumbridge` has to publish Sodium's values (see "Chunk fade").
   - Animated textures: the block atlas is read once, so water, lava and fire on solid or cutout blocks stand still. The
     changed parts have to be copied as the game updates them.
   - Texture filtering as in the game's terrain shader, compared with a detailed atlas.
4. Missing: skip the game's own terrain draw, only in a frame where a finished Vulkan image is really there. Until then
   `frame` can only cost time. That needs a hook in the terrain draw of vanilla, and of Sodium. Nothing suppresses the
   game's own terrain today, and nothing may before `frame` has been checked in a real game.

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
- `TerrainContractFadeCheck` (part of `EngineCheck`) follows fade values from the contract to the draw commands: missing,
  stale, unusable, 0, half way and fully visible. With the mapped game jar on the classpath it also checks that the call
  `FrameMixin` hooks exists in the game's class.
- `vesper.engine.vulkan.SharedProbe` runs the hand-over on the machine's real drivers without the game, in a hidden window,
  and checks the pixels OpenGL gets: orientation, inset, restored state, 300 frames, a resize, a simulated device loss and
  the refusal of another GPU. For `frame` it compares every pixel's depth and coverage with OpenGL drawing the same
  geometry, for 200 frames of a turning camera, and checks sorting against nearer and farther surfaces, resizing, restored
  state, a late frame, a simulated device loss while waiting, refused semaphores and an unusable framebuffer. With the
  game's jar at the end of the classpath it also compiles the game's own terrain shader and compares 160 frames with
  changing light texture, fog, section fades and camera against it: at most 1 of 255 apart. Three sections fade on their
  own, two of them in one draw call; some frames have no fades or those of another frame. This runs once with one draw per
  region and once with one per section. It uses an atlas of one colour, so texture
  filtering is not covered. Without the jar it prints `SKIP` for this part. Passed on
  2026-12-24 on an RTX 5060 (driver 621.47, Windows 11). Run it on AMD and Intel before relying on `inset`, `full` or
  `frame` there. The validation layer was not installed, so API misuse that this driver tolerates would not have been
  noticed.
- Not yet run anywhere: `inset`, `full` and `frame` in a real game, the test window with Sodium in a real game, the mixins
  applied by a real launch, and a real device loss.
- To look at first when `frame` runs in a real game: that new chunks fade in together with the game's own drawing of them
  (`framesWithFades` rises, `framesWithoutFades` stays near 0, and `sectionsFaded` rises while chunks load, with the
  game's chunk fade option above 0); that light and fog match (night, night vision, under water, the
  Nether, the edge of the render distance), because the probe cannot show that the game's fog is already set when it is
  read; that terrain lines up while walking (view bobbing) and sprinting, that
  block outlines, cracks and shadows are not hidden by the depth step, and Fabulous graphics.
