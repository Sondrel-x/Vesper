# Vesper engine renderer in 2.2

The launcher reads and writes `renderer=opengl` or `renderer=vulkan` in `config/vesper-engine.properties`.
The equivalent JVM override is `-Dvesper.engine.renderer=vulkan`. The master `engine=off` wins.
OpenGL is the fallback. Player access stays closed. Only internal validation runs set
`-Dvesper.engine.validateVulkan=true`. Read `modules.vkgame` in `vesper-engine.json` for refusals and window results.
The two labels are **Sodium + Vesper engine (OpenGL)** and **Sodium + Lithium + Vesper engine (Vulkan)**.
The HUD contains the adapter, compiled against Sodium 0.8.12+mc1.21.11. Sodium itself stays external.
The old mesh bridge is excluded. Test windows, overlays and terrain replay stay off by default.
Lightscan, entityvis, entityglow, regionscan and renderstack await live Vulkan checks and stay off there.
The older experiment notes below describe earlier designs. Use the current switch and packaging above.

## Development history

Everything here is off by default and test only. Unless `vkgame` is switched on, OpenGL draws every game frame. There are two parts:

- Vulkan terrain next to OpenGL: into a separate test window or, when asked, as a picture copied over the finished frame,
  or into the game's world with depth. A further switch lets that picture replace the game's own solid and cutout terrain
  (see "Replacing the game's terrain draw"). This was a step on the way.
- The goal: the whole game on Vulkan, without OpenGL, together with Sodium and Lithium (see "The whole game on Vulkan").
  `vkgame` does this without Sodium. It has only run outside the game so far (see "The game on Vulkan: `vkgame`"). The part for
  Sodium is connected too, included in the HUD and only tried offline (see "What is missing for a first real start with Sodium and
  Lithium"). `vkgpu` is a self-test of the same graphics device.

## The switch

`renderer.backend` in `config/vesper-engine.properties`, or `-Dvesper.engine.renderer.backend=...`:

| Value | Effect |
| --- | --- |
| `auto` (default) | Nothing changes. The module switches decide. |
| `opengl` | `vkdevice`, `vkterrain`, `sodiumbridge`, `vkgpu` and `vkgame` stay off, even when set to `on`. |
| `vulkan` | Switches on the Vulkan terrain path for this render stack. A module set to `off` stays off. `vkgpu` and `vkgame` are not part of it: only their own switches turn them on. |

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
- Textures are filtered as by the game's terrain shader: smooth texel edges, mip levels, and the game's setting for
  supersampling (from its uniform buffer) or anisotropy (from its options). Both travel with the camera.
- Block animations move. When the game has drawn new animation frames into the block atlas (`AnimationMixin`), the animated
  parts are read back on every mip level before the frame's lists go out (`GlRead.parts`) and copied into Vulkan's atlas
  (`TerrainFeed.Animation`). Nothing is read while nothing was drawn, and nothing is copied when nothing changed. The other
  outputs get the animations too, read at the buffer swap.
- Without the replace switch the game still draws its own terrain. Vulkan's depth is moved four steps of a 24 bit depth buffer towards the camera so
  that it wins against the same surface. So all terrain is drawn twice, and what is visible is Vulkan's.
- New sections fade in as in the game, if the mesh producer says how far each one is (see "Chunk fade"). `terraincontract`
  does, `sodiumbridge` does not yet: with Sodium they appear at once.
- Still different from the game: with anisotropic filtering, single texels at flat angles. Neither OpenGL nor Vulkan
  prescribes which samples a driver takes, and on the tested GPU they differ with the same shader and sampler settings.
- Water and other translucent terrain stay with OpenGL.

The wait is limited to `vesper.vkterrain.waitMs` (50, from 1 to 1000). A late frame is left out and the game's frame stays as it
is. After 30 late frames in a row the module stops. While a session is starting or recovering nothing is waited for. The
`frameInWorld` section of the `vkterrain` entry counts frames asked for, late, unusable or not asked for, and gives the
average and longest wait. What the wait, the readbacks (matrix, light texture, fog, filter setting, animated textures), the
error checks and the state queries cost has not been measured.

All three need Windows and those extensions. If they are missing, the GPU does not match, or anything fails later, nothing
is copied or drawn and the game's own frame stays on screen. The `vkterrain` entry of `vesper-engine.json` gives the reason.
No test window opens instead.

**Refused with Intel's OpenGL driver**, `replace` included (`SharedImages.driverProblem`, asked by `GlShare.problem`): an outside test on an Arc GPU
found that OpenGL reads wrong depth and wrong pixels from the shared images there, although the driver has the extensions. This is not repaired:
sharing is the old way, and `vkgame` shares nothing. The refusal goes by the driver's name. On an Arc iGPU (2026-12-26, driver 32.0.101.8991) all four parts of `SharedProbe` end with it.

### Replacing the game's terrain draw

`-Dvesper.vkterrain.replace=true`, default off, only with `output=frame`. Never run in a real game yet. The game's own solid
and cutout draw is skipped, but only in a frame where the finished Vulkan picture is already in its place. In every other
frame the game draws its terrain as always, and the Vulkan picture stays out. The two are never mixed.

1. `VkTerrain.camera` clears the decision of the last frame (`TerrainHandover.clear`).
2. When the frame's lists are out, `VkTerrain` offers a picture, but asks Vulkan for nothing yet. It offers none if the
   producer did not vouch for its lists (`MeshSink.complete`), if the game's atlas is not the one that was read, or if
   another renderer owns the screen (`vesperterrain`).
3. Right before the renderer draws solid or cutout terrain, its hook asks `VkTerrain.drawTaken(renderer, layers)`. The first
   such call asks Vulkan for the frame, waits within `waitMs` and draws the picture into the game's framebuffer.
4. If that worked, this draw is skipped, and so is the first draw of the other layer. If not (late, failed, session ended,
   not drawable, or incomplete because a visible section has no mesh), every draw of that frame runs.

`TerrainHandover` makes the decision and knows nothing about OpenGL, Vulkan or the renderer. One frame has one decision, made
at the first draw. A draw before the offer, by another renderer, into another framebuffer, or together with another layer
settles the frame as the game's own. A layer drawn a second time in one frame is drawn, not skipped.

The picture then uses its own depth, without the step towards the camera. Vanilla's hook is `vkterrain.DrawMixin`
(`SectionRenderState.renderSection`, both layers in one call). The `replaceGameTerrain` section of the `vkterrain` entry
counts replaced and original frames, gives the last reason for an original one, and says if no hook ever asked
(`framesNeverAsked`).

**Interface for Sodium.** Vulkan needs no change for it. The producer and a hook in Sodium's draw have to:

- call `sink.complete(serial)` right before `visible` or `repeated`, with the same serial, in every frame in which the solid
  and cutout lists name every section Sodium is about to draw and each of those meshes has been published. Without this
  call no picture is offered and Sodium draws everything. If one section is unknown, leave the call out;
- call `VkTerrain.drawTaken("sodium", TerrainHandover.SOLID)`, or `CUTOUT`, right before Sodium draws that layer into the
  game's main framebuffer, after the frame's lists were published, and cancel the draw if it returns true. Do not ask for
  translucent terrain. Pass `OTHER` in addition if the target is another framebuffer;
- ask once per layer and frame. Shadow or other extra passes must not ask before the main one.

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

## Missing before the terrain path could present the game's frames

This list is about `vkterrain`. `vkgame` answers items 1, 3, 5 and 6 by replacing the game's device; what it lacks is in its own section.

1. Minecraft's `GpuDevice` and `CommandEncoder` on Vulkan, used by the game. They exist (`VulkanGpu`) and match OpenGL in an
   offline probe, but without `vkgame` every texture, buffer and render pass of the game is an OpenGL object.
2. Vulkan versions of the shaders. Those of the game's 87 pipelines and of its post effects exist and match OpenGL in the same
   offline probe. Missing: shaders from resource packs and mods.
3. Everything that is not terrain: entities, block entities, particles, sky, clouds, weather, hand, GUI, text.
4. Chunk fade with Sodium, and lightmap, fog, the texture filtering setting and chunk fade outside `frame`.
5. The main window without an OpenGL context. Only `vkgame` and `GpuWindowProbe` open one.
6. The block atlas from somewhere other than an OpenGL readback.
7. An answer for mods that draw with OpenGL directly.

### Order of work

**First: Vulkan terrain inside the real frame, OpenGL for the rest.** The shared images make this possible without items
1, 2, 3, 5 and 7:

1. Written, checked only by `SharedProbe`: a shared depth image, so OpenGL's entities, particles and water sort correctly
   against Vulkan's terrain (`frame`).
2. Written, checked only by `SharedProbe`: drawing on demand with the current frame's camera, with a bounded wait (`frame`).
3. Written, checked only by `SharedProbe`: the game's lightmap, fog, chunk fade, texture filtering and animated textures
   (`frame`). Missing: chunk fade with Sodium.
4. Written for vanilla, checked only offline: skipping the game's own terrain draw, only in a frame where a finished Vulkan
   image is really there (`replace`). Missing: the hook in Sodium's draw. The switch stays off until `frame` alone has been
   checked in a real game. Without it `frame` can only cost time.

#### What remains until Vulkan terrain with Sodium can be tried in the game

In this order. Steps 1 to 3 are Sodium's side; nothing in `vesper.engine.vulkan` has to change for them.

1. `sodiumbridge` publishes Sodium's fade values (see "Chunk fade"). Needed for the right picture, not for a first try:
   without them new sections appear at once.
2. `sodiumbridge` vouches for its lists (`MeshSink.complete`). First to settle: whether its lists really name every section
   Sodium draws in that frame, and whether the meshes match what Sodium has uploaded by then.
3. A hook in Sodium's layer draw that asks `VkTerrain.drawTaken("sodium", ...)` and cancels on true.
4. A comparison with Sodium's own shader. Vulkan reproduces the game's terrain shader, and only that one is checked. Whether
   Sodium filters textures, mixes fog and fades in the same way is not known here. Differences would show while frames
   switch between Vulkan and the original draw.
5. A real launch without Sodium: first `output=frame`, then with `replace=true`. This shows whether the mixins apply and
   whether the picture, the depth and the water on top are right, with one unknown less.
6. The same with Sodium: first `output=frame`, then `replace=true` once steps 2 and 3 are in.
7. Only then measurements. Whether this is ever faster is open: the two sides wait for each other in every frame, and the
   readbacks wait for OpenGL as well.

**The goal: Vulkan as the only renderer.** That is all seven items above, in the steps of the next section. It does not need
the list above to be finished: nothing in it uses shared images or `sodiumbridge`.

## The whole game on Vulkan

Class names are the game's intermediary names for 1.21.11. Everything stated as a fact was read from the class files of
Minecraft 1.21.11, Sodium 0.8.12+mc1.21.11 and Lithium 0.21.4 (`tools/interop-scan`, `uses`) or measured by
`GpuDeviceProbe`. No code of Sodium, VulkanMod or a later Minecraft version was used.

### Where OpenGL sits today

- **The game.** 35 classes use OpenGL or its OpenGL backend. All but one are that backend itself. The exception is
  `RenderSystem.initRenderer`, which creates the device (`new class_10865(...)`). The 56 classes that draw (GUI, text, entities,
  particles, sky, clouds, weather, light texture, post effects, screenshots) only use the interfaces `GpuDevice`,
  `CommandEncoder` and `RenderPass`. So one other device in that one place moves all of the game's own drawing.
- **The window.** `class_1041` creates it with an OpenGL context. Vulkan needs `GLFW_CLIENT_API = GLFW_NO_API` there.
- **Sodium.** 30 classes use OpenGL. Nearly all are in its own `client/gl` package, behind three interfaces: `RenderDevice`,
  `CommandList` and `DrawCommandList`. Outside it: the terrain renderer (`ShaderChunkRenderer`, `DefaultShaderInterface`; both
  cast the game's device and textures to the OpenGL classes), a frame limiter (`MinecraftMixin`), driver workarounds, and
  the settings page.
- **Lithium.** No class uses OpenGL. Nothing has to change for it.

### The central question: Sodium

Sodium uploads and draws through OpenGL, so it cannot run unchanged. Its parts do not depend on OpenGL equally:

| Part of Sodium | Decision |
| --- | --- |
| Meshing, its worker threads, vertex format | stays |
| Visibility: graph search, regions, sorted lists | stays |
| Region buffers: which section lies where, growing, defragmenting | stays; asks for copies and buffers through its interfaces |
| Draw batches (`MultiDrawBatch`: three native arrays) | stay; Vesper reads them |
| Settings | stay; those about OpenGL (persistent mapping, "no error" context, driver workarounds) have no effect and should be greyed out |
| `RenderDevice` and `CommandList`: buffers, copies, mapping, fences | **Vesper**, on `VulkanGpu`'s memory and batches |
| `ChunkRenderer`: drawing a layer | **Vesper**, its own class |
| Terrain shaders and their uniforms | **Vesper**, its own SPIR-V |

This swaps the floor under Sodium and leaves the rest in place. Meshes go from Sodium's workers into Vulkan memory once; no
second copy exists, and `sodiumbridge` is not involved.

The interfaces are not airtight, but most of what calls OpenGL directly needs no mixin (see "The layer under Sodium").
`RenderDevice.INSTANCE` is a static final field, set when the class loads, so Vesper has to be there first.

Rejected: taking over higher up, at Sodium's upload results, with region buffers of our own. Sodium's region and storage
classes (`GlBufferSegment`, `SectionRenderDataStorage`) are used all through its renderer. It would mean rebuilding more of
Sodium, and tying Vesper to more of its internals.

Costs of the decision: it holds for one exact Sodium version at a time (refused for any other), and it mixes into Sodium and
implements its interfaces. **Open for the owner:** whether that is acceptable under Sodium's licence (Polyform Shield) has
not been reviewed. It has to be before step 7 ships.

### The layer under Sodium

In `hud/sodium-vulkan` (package `vesper.engine.sodiumvk`): Sodium's `RenderDevice` and `CommandList` on `VulkanGpu`. It needs Sodium's jar
to compile. The HUD build verifies its catalog digest and packs only the adapter.
`SodiumDevice.open` refuses every version but 0.8.12+mc1.21.11. Buffers, copies, mapping and fences work. Drawing through Sodium's `CommandList`
throws: Vesper's own chunk renderer draws past it (see "Drawing Sodium's terrain").

Every place where Sodium 0.8.12 reaches OpenGL, read from its class files (`tools/interop-scan`, `uses` and `trace`; the 9 jars
inside its jar were not opened). "Hook" = written, see the next section:

| Place | Without OpenGL |
| --- | --- |
| `RenderDevice`'s constant (makes `GLRenderDevice`, which asks for capabilities) | Hook `DEVICE`: `SodiumDevice.instance()` |
| `GlBuffer` (its constructor makes an OpenGL buffer) | No hook: subclasses, made without running a constructor |
| `GlFence`, `DeviceFunctions`, `BufferStorageFunctions` | No hook: subclasses, and "no persistent buffers" as the answer |
| `GlVertexArray`, `GlAbstractTessellation`, `GlStateTracker` | Never reached: Vesper has its own `GlTessellation` |
| `GlBufferStreamer` (fade times) | No hook while the answer is "no persistent buffers". With them it asks for OpenGL's capabilities itself: a hook would be needed |
| `RenderSectionManager`'s constructor: makes `DefaultChunkRenderer` | Hook `CHUNKS`: Vesper's `ChunkRenderer`. Then `ShaderChunkRenderer`, `DefaultShaderInterface` and all of `client/gl/shader` are never reached |
| `mixin/core/MinecraftMixin`: `glFenceSync` after every frame, waits before it | Hook `FENCE`: no fence, so nothing to wait for. How far the CPU runs ahead is then up to `VulkanGpu`'s frame slots, not to Sodium's setting |
| `mixin/workarounds/context_creation/RenderSystemMixin`: `glGetString` when `initRenderer` returns, then checks that may call `glEnable` (`NvidiaWorkarounds`); `wglGetCurrentContext` there and in every `flipFrame` | Hooks `CONTEXT` and `SWAP`: left out, together with Sodium's warnings about overlays (RivaTuner, ASUS GPU Tweak) and Android launchers that are made there |
| `mixin/workarounds/context_creation/WindowMixin` and `mixin/core/WindowMixin`: both on the `glfwCreateWindow` that `vkgame` redirects | Hook `WINDOW`. Sodium's redirect wins (priority 1000 against 500), so `vkgame`'s own is skipped, with a warning of the mixin library in the log. The same is done at the call inside Sodium's |
| `SodiumConfigBuilder`: capabilities for the "no error" setting | Hook `SETTINGS`: it cannot be used, so it is greyed out |
| `GlScan`, `ShaderScan` in `vkgame`, and its list of refused mods | This one Sodium is exempt from all three, if Vesper's part for it is there |

### The hooks for Sodium

A mixin cannot change another mod's mixin. But when the last mixin of a class has been applied, all of them are ordinary methods of that class, and
Vesper's config plugin is handed the class (`postApply`). `VkSodiumHooks` makes its seven changes there: four in the game's classes, through `vkgame`'s own
mixins, and three in Sodium's, through mixins that are empty otherwise (`SodiumDeviceMixin`, `SodiumChunksMixin`, `SodiumSettingsMixin`).
Switching Sodium's mixins off in our `fabric.mod.json` (its `FabricMixinOverrides` reads such entries) would be no way out: that holds for OpenGL starts too.

- **Every change asks at run time** whether Vulkan draws. With OpenGL, whatever the reason for it, Sodium's code runs as it was.
- **A place counts only if it looks exactly as expected**: the method, whose mixin it is from, a single call, and for `DEVICE` and `CHUNKS` the instructions
  around it. Otherwise it is left alone, and `vkgame` uses OpenGL with "vkgame cannot reach the game: Sodium's ..." as the reason. That is also what happens if
  the player has switched one of these mixins off in `sodium-mixins.properties`.
- **All of it is decided before the window.** Sodium's three classes are loaded for that, but not initialized. If Sodium has taken its OpenGL device before,
  Vulkan is refused.
- `VkSodium` is all that `hud/src` knows of `hud/sodium-vulkan`, by name. It holds none of Sodium's code.
- **The chunk renderer** is `SodiumTerrain`, with `SodiumGame` for what it has to know of the game. Before the window `SodiumGame.problem` looks at the pipelines of Sodium's
  three layers. If another mod has given one a state Vesper's shader cannot draw, `vkgame` uses OpenGL and names the layer. If that only happens later, `SodiumNoTerrain`
  takes over: no terrain, and a line in the log. For tests of everything else, `-Dvesper.vkgame.sodiumWithoutTerrain=true` always takes `SodiumNoTerrain`.

What was run is under "Checking it" (`HookCheck` and the starts of `StartProbe` with Sodium). Not run: a real launch with Sodium, the rest of `RenderSectionManager`'s
constructor (it needs the game's registries), Sodium's settings screen itself, and Sodium's two other mixin configs (`sodium-fabric`, `sodium-frapi`; none of the classes
hooked here is in them).

### What the region code shows

`tools/sodium-probe/SodiumLayerProbe` runs Sodium's own region code (`GlBufferArena`, both staging buffers, `RenderRegion`,
`SectionRenderDataStorage`, `SharedQuadIndexBuffer`, `GlBufferStreamer`) on Sodium's OpenGL device and on this one, the latter without any
OpenGL context. Checked are the bytes of every live section, Sodium's tables, the buffer sizes, the order of copies, mappings and fences,
persistent memory mapped again while copies from or into it are pending, and (Vulkan only) fences made with nothing recorded.
Passed on 2026-12-25 on an Intel Arc iGPU (Core Ultra 9 185H, driver 32.0.101.8991) and on 2026-12-26 on an RTX 5060 (driver 621.47): with each staging
buffer 53 results compared, 0 differ, over 705 uploads of 74 MiB, 571 removals, 8 times grown and 123 sections moved while growing. A byte changed on
purpose is found. The class path is in its header; it leaves a `logs` folder where it is started. The validation layer was not installed.

Mapping persistent memory for writing waits until the GPU is done with that buffer (`GpuProgress.awaitUnused`), as OpenGL does, unless Sodium asks for
`UNSYNCHRONIZED`. A buffer the GPU never used is not waited for. While it stays mapped, Sodium's own fences are what protects it.

A fence's `sync(ns)` returns nothing, so its caller cannot learn that the time ran out. In Sodium only `GlFence.sync()` calls it, without a limit, and `MappedStagingBuffer` frees the
fence right after. On Vulkan it therefore goes on waiting until the GPU is done, or throws. The probe calls it with 0, 1, 1000 and -1 ns behind 256 MiB of copies.
How long those take depends on the GPU, so it also pretends the first wait's result (`GpuContext.pretendWaits`): the time ran out, and the second wait succeeds or reports a lost device.

Not shown by it: `RenderRegionManager` itself (it needs the game's camera; the probe makes the same calls in its place), Sodium's worker
threads, a real launch, and speed. With the simple staging buffer every upload is copied once more than with the mapped one.

### Drawing Sodium's terrain

`SodiumTerrain` (`hud/sodium-vulkan`) implements Sodium's `ChunkRenderer`: it walks Sodium's visible lists, reads its table of each section and makes the draws.
`SodiumTerrainGpu` draws them from Sodium's region buffers, with a shader of Vesper's own for the vertices of 20 bytes. It is in the package `vesper.engine.vulkan`
for what `VulkanGpu` is made of, but in the folder of the Sodium part, compiled in the HUD build.

`SodiumGame` gives it the game's own things, asked anew for each layer: Sodium's pipeline and target of the layer (with Fabulous graphics water has its own), the block
atlas, the light texture, the game's terrain sampler, the chunk fade and texture filtering options, Sodium's setting for hidden sides, and the clock. Fog comes from Sodium.

Sodium's shader files were not read (a program measured what they share with Vesper's afterwards, see below). The shader was written from the vertex format, and its arithmetic found by drawing the same buffers with Sodium's
own renderer and comparing pictures:

- **Fog and fading:** the strength is the largest of three: the two fogs, and the share by which a new section has not appeared yet. The colour goes towards the
  fog colour by that strength times the fog's alpha. Alpha stays as it is.
- **Cut-out pixels:** alpha of texture times vertex, before any fog, below 0, 0.01, 0.5 or 1, chosen by the vertex's material. 0.01 is the round number in the
  measured gap: about 2.4 of 255 is cut, about 3.4 is not.
- **Texture coordinates** are moved inwards by 1/32768 - 1/(side * 256), with the atlas's side in texels and 256 the steps the GPU's filter knows. Read back from Sodium's
  shader for sides from 64 (where it is negative) to 8192. Vesper had 1/(side * 256) before, which is only right for 256, the size the older probe used.
- **Chunk fade:** Sodium's shader is told 1 / (the option in seconds * 1000), infinity for an option of 0.
- **"Use mipmaps"** (the lowest bit of the material) made no difference in any picture.
- **Draws:** neighbouring sides of a section that are all visible, or empty, are one draw. Sections sorted by Sodium have one draw for each side.

`tools/sodium-probe/SodiumTerrainProbe` fills region buffers through Sodium's encoder, arenas, tables and visible lists with made-up terrain, and draws it with Sodium's
`DefaultChunkRenderer` and shader on OpenGL and with `SodiumTerrain` on Vulkan. On OpenGL it replaces one method, `begin`, which asks the running game for textures and
settings. Compared are every draw, colour and depth: the three layers alone and together, sorted water (shared indices, one order for a section, one for each side) and
unsorted, seven cameras, sides left out or not, fog, fading, four samples a pixel, 29 million blocks from the middle of the world, and buffers replaced or deleted
right after they were drawn from.

Passed on 2026-12-26 on an Intel Arc iGPU (driver 32.0.101.8991) and on an RTX 5060 (driver 621.47): 150 results compared, 0 differ. That means: the same draws; and in a
picture of 76800 pixels at most 24 with a colour more than 1 of 255 away or a depth more than 0.000002 away. The most on the Arc were 18, single pixels that can be far
off. The most on the RTX 5060 was not noted. Four mistakes on purpose are found: one wrong byte in a vertex, water's regions from near to
far, fading half as fast, no blending. Nothing was left open.

**The stray pixels** were traced on the Arc. The probe draws 23 of the pictures again, moved by 1/1024, 1/512 and 1/256 of a pixel in eight directions, on both APIs. There are
45 strays in them, and each takes the other API's colour with such a move: 33 with 1/1024, 6 more with 1/512, 6 more with 1/256. Of the other 1766355 pixels only 45626
(2.6 %) change at all. So they lie on an edge (of a surface, a texel or a cut-out) that the two drivers round differently; the depth differs at 3 of them. `all` lists them.
This tells where they are, not which step in the driver rounds. On the RTX 5060 (2026-12-26, driver 621.47) there are 56: 48, 5 and 1 with these moves, and **2 are not explained**, both
in the picture `after growing` and with the same depth.

**With the game's own classes** (`GameTerrain`, part of the starts `sodium-pipeline` and `sodium`): the same terrain goes through the call the game makes for a layer, Sodium's own
mixin in it and `RenderSectionManager`, with the game's render target, atlas, light texture, sampler and options. The OpenGL start writes pictures and the numbers Sodium's
shader was told into a file, the Vulkan start compares with it. Drawn are: four samples, fog, unsorted water, Fabulous graphics, fading of 0.75 and 2 seconds, and atlases of
1024x1024, 512x256, 2048x4096, 8192x128 and 64x64 with averaged mipmaps. On the Arc, 2026-12-26: the numbers are equal, and at most 16 pixels are more than 1 of 255 away
(floor with the 8192x128 atlas; at most 2 with 1024x1024). On the RTX 5060, same day: the numbers are equal too, and at most 8 pixels in 24 pictures. These strays were not traced one by one.

**Anisotropic filtering** with a detailed atlas, at 2, 4, 8 and 16. On the Arc: at most 2 pixels more than 1 of 255 away, and a mean difference of at most 0.00014 of 255; leaving it out
would cost 0.7 to 2.6. **On the RTX 5060 it is clearly not the same:** 6038 to 14237 of 76800 pixels are more than 1 of 255 away, with a mean of 0.18 to 0.65; leaving it out would cost
0.6 to 2.9. The probe accepts less than half of that. NVIDIA's two drivers take other samples, as in "Known differences". What it looks like in the game nobody has seen.

**Refused before anything is recorded:** 34 wrong uses, among them indices or vertices outside their buffer, indices that point outside the vertices or were never looked at,
a closed buffer, a texture not made for it, colour logic, wireframe, depth bias, and buffers, textures and samplers of another Vulkan device. The picture stays empty.

**What the indices say** is known without reading a buffer back. Everything Sodium uploads passes through `SodiumCommands`, which shows it to `QuadIndices` while it is still in ordinary
memory. Known are runs in which every six indices belong to one quad of four vertices; Sodium's shared indices and its sorted ones are such runs. Copies between buffers carry
the knowledge along, writing over a run ends it, and what is not known is not drawn. Vertices fail at their first six numbers and cost no more. Memory that stays mapped for writing
is never known: Sodium does not use it here because `SodiumDevice` answers "no persistent buffers". Whoever changes that answer has to look at the indices some other way first,
or sorted water is left out.

**A broken section** is left out and the rest is drawn, with one line in the log. Before the first draw is made of it, its whole table is checked: whole quads, sides that exist, every
vertex inside the region's buffer, every index run known and within the section's own vertices. The probe breaks 48 tables and index runs, and each time exactly that section is missing.
A side that faces away can split a section into several draws. With shared indices each of them reads from the same first index but from a later first vertex, so each is
checked again against what is left of the section from there. The probe has a section with its middle side hidden and an index that is only right from the section's first vertex.

**A region's age** has 32 bits in the shader, 24.8 days in milliseconds. An older one counts as fully faded in. The probe draws regions of 24.8 to 400 days. Sodium itself still throws
at that age when it uploads a section of such a region (`RenderRegionManager.uploadResults` has the same `Math.toIntExact`); that is its own limit, also with OpenGL.

**A new renderer** comes with every change of world and every F3+A. All share one pair of shaders and its layouts, which stay until the device closes. After 200 more renderers the
probe finds as many layouts, pieces of native memory and open objects as before.

**Compared with Sodium's jar** on 2026-12-26 by a program that prints only measures and what is in both; nobody read Sodium's shader files. Against all 809 classes: no class name
in common. The longest run of equal instructions is 17, the loop over Sodium's own list of regions, whose types its `ChunkRenderer` interface prescribes. Its 6 shader files have 151 different lines
of 12 characters or more, none of them in Vesper's part. The numbers in common are mostly the vertex format's, small whole numbers, the measured 0.01 and the four sample places, which come from
the game's own terrain shader. This finds copied code, not a copied idea, and is no legal opinion.

One difference is OpenGL's: fade times written after a draw still change that picture there (seen on both drivers, cause not looked into), on Vulkan they do not. The probe checks
Vulkan against itself for this, with sections that are fading, and that the same times do change the next picture.

Not shown by either:

- Real textures and light, real worlds, the validation layer, speed.
- A GPU whose filter knows another number of steps than 256: the formula above was measured with 256 only.
- Pixels exactly at the edge between texels or triangles may differ on another GPU: the limits above are from two.

### What is missing for a first real start with Sodium and Lithium

In this order. The switch stays off, and other versions of Sodium stay refused.

1. **The owner's decision about Sodium's licence** (Polyform Shield), before anything with this part is given to anyone else. A test on one's own machine comes first either way.
2. **One HUD jar.** Use the same jar in both starts.
3. **A setup with only Fabric API, Sodium and Lithium:** the same tool uses one. The runner's own `sodium` setup does not do: it takes the whole `core` group, and Entity Culling
   in it calls OpenGL, so `vkgame` would use OpenGL.
4. **The first real start without Sodium** (see "The first real start"). It has not happened. If something is wrong there, it cannot be told apart from Sodium's part.
5. **Then the start itself**, by a person, with `tools/vulkan-start/start.py --run --sodium`. To look at besides: terrain appears and fades in, water is
   sorted, breaking and placing blocks, moving far enough that regions come and go, F3+A, F3+T, changing the texture filtering, anisotropy, chunk fade and graphics options, Sodium's
   settings screen, leaving a world and opening another.

Never run until then: the rest of `RenderSectionManager`'s constructor, Sodium's worker threads and `RenderRegionManager` with this device, its settings screen, and Lithium together
with `vkgame` (it has no OpenGL, by a scan of its classes only).

### What each part becomes

| Part | Plan |
| --- | --- |
| `GpuDevice`, `CommandEncoder`, `RenderPass` | `VulkanGpu` (exists). Every image stays in one layout and a full barrier separates every two operations. That is simple and right, and probably slow; it is to be measured before it is changed. |
| Shaders | Written for the 87 pipelines and the game's post effects (see below). Open: resource packs and mods. |
| Textures, light texture, atlas | Ordinary textures of the device. Block animations and the light texture are draws; their shaders exist. No readbacks from OpenGL any more. |
| GUI, text, entities, particles, sky, clouds, weather | No code of their own; their shaders exist. Only clouds read a texel buffer, which exists too. |
| Swapchain | Exists: `GpuSwapchain`, see "The window". |
| Screenshots, F3 GPU timer | Both exist: `copyTextureToBuffer`, and two timestamps per timer. |
| Mods that call OpenGL | They cannot work without a context: the call crashes the process. So they are looked for before the window opens. Any found: OpenGL, with the mod named. |

`tools/start-probe/ModList` runs `vkgame`'s two scans (`GlScan`, `ShaderScan`) on a folder of mods, jars nested in others included.
On the development machine's 314 jars (2026-12-25; Essential left out) these call OpenGL: FpsReducer 2, Gnetum, ImmediatelyFast, Ixeris, VulkanMod,
Entity Culling and Exordium (both through the nested TRender library), GLA, Iris, Lomka, Nvidium, RRLS, Shulker Box Tooltip, Slipstream, Sodium,
Sodium Extra, Voxy, and Xaero's minimap and world map. RenderScale only brings shaders. Fabric API and all its nested jars have neither.

**Coordinates.** Row 0 of an image is y = -1 in both APIs. So drawing into textures, copying, scissors and sampling keep
their coordinates, and only showing the picture in a window turns it over. Two things differ: depth runs from 0 to w, so
vertex shaders end with `z = (z + w) / 2`, and a front face turns the other way. The probe confirms this.

**Shaders.** The game, resource packs and mods bring GLSL 330. Vulkan takes SPIR-V, and neither the game nor its LWJGL
contains a compiler. The choices:

1. A compiler at run time (`lwjgl-shaderc`). Every shader could work, also from resource packs, after rewriting uniforms and
   depth. Cost: a native library per platform and its licence notice. It was to be tried as a dependency for development
   only, but the download from Maven Central was refused on the development machine. So its size per platform, its hashes and
   its licence are **not recorded**, and nothing depends on it.
2. Vesper's own SPIR-V for each game shader. No dependency. **This is what exists**, for all 39 shader pairs of the 87
   pipelines with every define they use, and for the shaders of the game's post effects, which are not in that list. Resource
   packs and mods that bring or replace shaders have to be refused.
3. Vesper's own GLSL compiler. Too large.
4. Shipping compiled versions of the game's shaders. Not acceptable: they are Mojang's.

How choice 2 is built: `ShaderCode` writes a shader stage from typed Java calls and refuses type mistakes, `GpuShaders`
describes each shader pair with it, and `Spirv` assembles the words. No GLSL of the game is in the repository; the probe
reads it from the installed game's jar when it runs. A shader pair or a define that is not known is refused with its name.

The numbers that make the game's look are not in the repository either: the end portal's colours, turning, size and movement, the tints and the
curve of the light texture, the strength of the two lamps, the shades of the clouds' sides, how far lines are drawn in front, and the limits for
alpha that stand in a shader. `GameNumbers` reads them by name from the installed game's shader files when a shader is made, and expects an exact count.
If a file, a name or the count is not as expected, that pipeline is refused with the reason, and `vkgame` then uses OpenGL. What is done
with the numbers is written for 1.21.11: a version that calculates differently with the same names would not be noticed here, only by the probe.
Still in the source, because they describe a format or a common method and not a look: 16 light levels in 256 steps, sprite progress in
thousandths, the bits of a cloud face, and the four places of rotated grid supersampling.

**Still open for the owner:** whether shaders from resource packs and mods justify choice 1 in addition. Without it, a pack or
mod with such shaders means OpenGL. Nothing may be taken out of VulkanMod's jar.

### Falling back

The API has to be chosen before the window exists, because a window with an OpenGL context cannot be given to Vulkan.

The decisions are made in `WindowPlan`. The game reaches it through `vkgame` (`VkGame`, `VkGameHost`), only when that is switched on.

1. **Before the window**, in place of the game's `glfwCreateWindow`. Any of these means OpenGL. The first is the reason given
   (`WindowPlan.refusal`), all of them are in the report (`refusals`):
   1. the setting does not ask for Vulkan;
   2. the last start with Vulkan did not end properly: its marker file is still there;
   3. one of `vkgame`'s hooks is not in the game, for example because another mod took its place (`VkGame.missingHooks`);
   4. another mod draws the game. In practice this is decided earlier: next to Sodium, VulkanMod, Iris, Nvidium, Canvas and OptiFabric the module stays
      off and no hook is applied. The same goes for Essential, Polydium and Hotwire, which were never looked into;
   5. a module of Vesper's own that needs OpenGL is on (`VkGame.NEED_OPENGL`), or `vesper.render`;
   6. a mod calls OpenGL itself, or cannot be read (`GlScan`: names in class files; reflection and native code are not seen);
   7. a resource pack or mod brings shaders or post effects of its own (below);
   8. there is no Vulkan loader, driver or real GPU, or the driver does not answer within three seconds. Asked last, with the marker already written,
      because a broken driver can crash here.

   If one of these questions cannot be answered, that is a no as well. No device is created here. It could not be tried on a surface yet, and
   it would be created twice.
2. **While opening** (`WindowPlan.open`): a window with `GLFW_NO_API`, then surface, device, swapchain and each of the game's
   pipelines (`VulkanGpu.open`, `refusal`). If one of them fails or throws, the device is closed, the window destroyed and a new one made
   with OpenGL. Nothing has been loaded at that point. The player may see a window appear twice.
3. **Later:** a lost surface gets a new one on the same device, at most 3 times a minute, by `RecoveringPresenter`'s rule; frames in
   between are left out. A lost device cannot become OpenGL in a running game: every texture and buffer is gone with it, and
   nothing found in the game makes them all again. So the loss goes the way of every crash: the game stops its own server, which tries to save the
   world, then `vkgame` tells the player in a message box what happened, then the crash report is written. The marker stays, so the next start
   uses OpenGL. If a world was open, the message says that **it is not known whether the latest changes were saved**. The game gives no
   proof: it marks its server as stopped before it saves, the result of its save method only says that there was a world to
   save, and what goes wrong while saving a player, closing a world or stopping the server is only written to the log.
4. **The marker** (`vesper-vulkan-running` in the game folder, `WindowPlan.Marker`) is written before the driver is asked for its GPUs and removed
   after a clean exit. So a crash, a hang, a lost device, and also a game killed by hand, lead to OpenGL at the next start. That holds for all later
   starts until the file is deleted, by hand or by setting `vkgame` to on in the Vesper settings. If it cannot be written: OpenGL.

**Shaders of resource packs and mods.** Until the owner decides about a compiler, their presence means OpenGL, with the pack or mod
and one of its files named. `ShaderScan` looks for `assets/*/shaders/**` and `assets/*/post_effect/**.json`, also in overlay folders,
in the packs switched on in `options.txt` and in the mods' files. It reads names, not contents. A pack that cannot be read counts as
one with shaders.

- This is strict: a mod may bring a shader it never uses. In the 98 jars at hand (Essential left out, nested jars not opened) 7
  have some: Gnetum, VulkanMod, Iris, Nvidium, RenderScale, Sodium and Voxy. For step 7 Sodium has to be exempt, because
  Vesper replaces its shaders.
- **A hole:** packs that come after the window has opened (from a server, a world, or switched on in the menu) cannot change the
  window any more. Vesper's version of the game's shaders stays. A notice in the game, the log and the report name the pack, and the next
  start uses OpenGL if the pack is still switched on in `options.txt`. The picture is then not what the pack wants.
- **The game's own post effects** have Vulkan versions (see "Post effects"). One that Vulkan cannot draw completely is left out, as the game does
  with one it cannot load, and the report names it with the reason.

### The window

`VulkanGpu.open(validation, window)` makes a device for a GLFW window without OpenGL. `GpuSwapchain` shows the pictures. It has no rules
of its own: present mode, format, size, what a result means and which GPU come from `SwapchainPlan`, the frame slots from
`FrameRing`, the waiting times after a loss from `RecoveringPresenter`, and the questions to the surface from `SurfaceQuery`, which
`VkPresenter` now uses too.

- **Order in a frame.** The game calls `presentTexture`, ends its GPU timer, and then swaps. So `presentTexture` only remembers the
  picture, and `VulkanGpu.flip` takes the place of `glfwSwapBuffers`: it sends off the rendering, asks for a window image, copies
  and shows. In the game it has to run at the start of `RenderSystem.flipFrame`, before events are polled, because a change of size
  closes the picture's texture. A picture closed too early is left out.
- **The right way up.** The picture is copied pixel by pixel, turned over, into the lower left corner, as OpenGL does. If it is smaller than the
  window, the rest is black.
- **Vsync** is a present mode: on = FIFO; off = IMMEDIATE, which may tear as OpenGL does without vsync, else MAILBOX, else FIFO. **The frame limit is not
  a present mode:** it stays the game's own wait (`RenderSystem.limitDisplayFPS`), which needs no OpenGL.
- **Changes.** Another size, an out-of-date swapchain or another vsync setting make a new swapchain. Minimised: nothing is
  shown, and the game goes on. If there is no image within a second, the frame is left out.
- **Refused** (OpenGL instead): a window without an 8 bit UNORM format in the sRGB colour space, because others would change the colours; one that is
  not opaque; one whose images cannot be copied to.
- **GPU timer:** two timestamps. Unlike OpenGL's it does not contain the copy into the window. A GPU without timestamps
  gives no value.
- **Slow on purpose, for step 6:** the next frame's work waits for the whole copy, which waits for the window image.

### The game on Vulkan: `vkgame`

`vkgame=on` in `config/vesper-engine.properties`, or `-Dvesper.engine.vkgame=on`. Off by default, also with `auto`. While it is off, none of its
mixins is applied: the four below, and three that are only for Sodium (see "The hooks for Sodium"). Never run in a real game.

| Hook | In the game | With Vulkan |
| --- | --- | --- |
| `WindowMixin` | `glfwCreateWindow` in the constructor of `class_1041` | `WindowPlan.open`: all decisions, the window, the device |
| `WindowMixin` | `glfwSwapInterval` in `class_1041.method_4497` | the present mode |
| `DeviceMixin` | `RenderSystem.initRenderer` | the game's own steps with `VulkanGpu`, and the window's largest size |
| `DeviceMixin` | start of `RenderSystem.flipFrame`, and `glfwSwapBuffers` in it | `VulkanGpu.flip`, and nothing |
| `ShaderMixin` | loading shaders (`class_10151.method_62942`), loading a post effect (`method_62941`) | finds packs that come later; leaves out an effect Vulkan cannot draw |
| `ClientMixin` | end of `class_310.close`, `method_54580`, `method_1565` | removes the marker; notes a crash and tells the player about a lost device |

If the decision is OpenGL, the hooks that are there do what the game did at each place. They have low priority, so another mod that wants the same
call gets it, and `vkgame` then uses OpenGL.

The `vkgame` entry of `vesper-engine.json` is `on` only after a frame of the game was shown with Vulkan, and off again after a loss or crash. It has
`reasonsForOpenGl`, `device`, `frames`, `framesShown`, `packsWithShadersSwitchedOnLater`, `postEffectsLeftOut` (each as "name: reason"),
`lastCallThatHung` (only if there was one) and `closedProperly`. It is written
before the window, after it, at the first frame, when a driver call hangs or comes back after all, after a crash and at the end. If the window hook is missing, nothing is decided there (`decided` is false), the
game uses OpenGL, and the reason says that the hook is missing or was never called.

### Platforms

| | State |
| --- | --- |
| Windows, NVIDIA | The device and the window were run on an RTX 5060 (driver 621.47). |
| Windows, AMD and Intel | AMD: not run. Intel: an outside test of an earlier state on an Arc GPU led to several of the fixes here; the device, the window, the start and the parts for Sodium were run on an Arc iGPU (2026-12-26, driver 32.0.101.8991; see "Checking it"). The device needs only Vulkan 1.0 and checks what is optional: logic operations, wireframe, anisotropy, large points, texel buffers, blending of depth values, and two extensions (`VK_EXT_provoking_vertex`, `VK_EXT_line_rasterization`). Without the first, `leash` is refused. GPUs that share memory with the CPU are covered by the memory choice (see "Memory and waiting"), checked with made-up layouts only. |
| Linux | Not run. The loader is found by name. X11 and Wayland surfaces come from GLFW. |
| macOS | Not planned. It would need MoltenVK, which was not looked at. |

Two GPUs: the first discrete one is taken. A laptop whose display hangs on the integrated one still has to be tried.

### The first step: `vkgpu`

`VulkanGpu` implements the game's `GpuDevice`, on a Vulkan device of its own and without a window: buffers, textures with mip
levels, cube maps, samplers, texel buffers, copies, clears, readbacks, fences and render passes, with the blending, depth tests,
culling, scissors and draw modes of the game's pipelines, points included. It draws with each of the game's 87 pipelines (see
"The game's pipelines") and runs its post effects, and it has GPU timers. Refused: shaders and defines that are not the
game's. `presentTexture` works on a device opened with a window (see "The window") and is refused on this one.

`vesper.engine.vkgpu=on` runs a self-test at startup: when the game has made its OpenGL device, the same 94 small jobs run on
that device and on Vulkan, and the results are compared. The Vulkan device is then closed. **The game keeps OpenGL whatever
comes out.** The `vkgpu` entry of `vesper-engine.json` is `on` only if every result agreed; otherwise it gives the reason.
It is refused next to VulkanMod. It has never run in a real game.

**Memory and waiting.** Both rules make no Vulkan call, so `GpuCheck` tries them with layouts and delays this machine does not have.

- `GpuMemory`: every memory type an object allows is tried once, the best first; types that need a feature of their own (lazily allocated, protected,
  AMD's uncached) are never taken. Buffers in memory the CPU can see are mapped, whoever asked for the block first: on GPUs that share memory, one block holds
  buffers of both kinds. What the CPU writes or reads never comes from memory without an address.
- `GpuWait`: a batch that is not done after 10 seconds means the GPU hangs, and that is an error (`VkLost`) wherever the result is needed. The time
  is counted for each batch, so several slow ones are not a hang. Shorter waits (the game's fences) just say "not yet". After a hang nothing
  is destroyed: that could wait forever.
- Calls that know no time limit of their own: see "Calls without a time limit" below.
- A batch that cannot be begun, ended or sent off, or a lost device, is the end of the device (`GpuContext.failed`, `VkLost`): nothing is recorded or sent off
  any more, also not while closing. What was sent off before is still waited for, then everything is destroyed. It does not matter which call reports the loss:
  memory, mapping, pipelines, images, the surface and the swapchain all go through `GpuContext.check` or `watched`, which note it before they throw.
  A lost surface is not a lost device and is not noted.
- Uploads read native memory only. A buffer on the Java heap is refused, because it has no address that could be copied from.
- A readback's callback may record new work, also while the next batch is waited for.

**Calls without a time limit.** Most Vulkan calls cannot be told how long they may take. A driver that never returns from one stops the thread that
called. What is done depends on whether the call may have to do with the window:

| Calls | What happens after 10 seconds |
| --- | --- |
| waiting for a batch (`vkWaitForFences`), `vkAcquireNextImageKHR` | They have limits of their own: a hang (`VkLost`), and a frame left out after one second. |
| `vkQueueSubmit`, `vkDeviceWaitIdle` | They run on one helper thread, kept for all of them (`GpuWait.Helper`), while the caller waits. Then: `VkLost`, nothing is destroyed, the thread is left behind. |
| Loading the Vulkan library, the questions to the loader, `vkCreateInstance`, the questions to the GPUs, `vkCreateDevice`; `vkQueuePresentKHR`; making, asking and destroying the surface and the swapchain; `vkCreateGraphicsPipelines`; `vkAllocateMemory`; `vkDestroyDevice` | They stay on the render thread and are watched (`GpuWatch`). The log and `vesper-engine.json` name the call that hangs. The game stands still until it comes back. |
| the very first calls: the question for a GPU before the window (`VkNative.probe`, an instance of its own) | They run on a thread of their own, because there is no window yet, and get three seconds. Then the log and the report name the call, before anything else is done, and the window is made for OpenGL. The marker is still there while that window is made, in case it hangs too; it is removed once the window is open. The thread is left behind. |
| everything else: recording, small objects, mapping | Not watched. They are not expected to wait for the GPU or the window. |

- **Why the window's calls get no limit:** on Windows a driver may send a message to the thread that owns the window during such a call. That thread
  only gets it while it is in the call itself. If it waited for a helper thread instead, both could wait for each other forever: the limit would cause
  the hang it is meant to end. This was not seen here; it follows from how windows work. The calls in that row that have nothing to do with the
  window can be slow without a fault (compiling, making room), so they are not cut short either.
- **Who is told is set before the first of these calls** (`VkProbe` and `VulkanGpu.open` take the listener), so a hang at the first question or while the
  device is made is reported too. `VkGameCheck` injects a hang at the first two calls; `StartProbe hang` does it with the real driver.
- **A question to the surface that fails** (`vkGetPhysicalDeviceSurfaceSupportKHR`) is a no, but a lost device or surface stays a loss (`VkLost.yes`).
- **What a player can do:** end the process. The marker is still there, so the next start uses OpenGL.
- **Deliberately not done:** ending the process automatically. The world's server runs on another thread and may still be saving. This would be a decision
  for the owner.
- **Next, once such a hang was really seen:** the report says which call it was. For showing, the choice would then be another present mode or `VK_EXT_swapchain_maintenance1`.

**Vertices of lines.** The game packs them into 23 bytes: position at 0, colour at 12, normal at 16, line width at 19. Vulkan allows real numbers only at
multiples of 4, so the line shader reads position and width as single bytes and puts them together (`ShaderCode.inBytes`). All other formats of the
game fit. A pipeline whose format does not is refused with the attribute and its place.

**Left as they are:** the position is not marked as invariant, so two different shaders could place the same corner a last digit apart (the pipelines that
need equal depth agree on the tested GPU); and an old swapchain and its semaphores are destroyed after `vkDeviceWaitIdle`, which strictly does not
cover showing. Only an extension has an exact answer for that.

Known differences to the game's OpenGL backend:

- Anisotropic filtering takes other samples. Neither API prescribes them.
- Thin lines and wireframes cover OpenGL's pixels if the driver has `VK_EXT_line_rasterization`. Without it they may lie a pixel
  beside. A wireframe's triangle that is cut at the near plane has a new edge there: Intel's OpenGL driver draws it as a line, its Vulkan
  driver does not.
- The constant part of a depth bias has another unit in Vulkan's float depth than in the depth format the game asks OpenGL for.
  This follows from the specifications and was not measured. The pictures with a bias agree, but they show depth with 8 bits.
- Shaders read uniform blocks that their pipeline does not declare: `Fog` in `crumbling` and `translucent_moving_block`, `Globals` in
  the five terrain pipelines. On OpenGL such a block has an effect if it is set. `VulkanGpu` uses it too, and throws if it is not set.
- Copying a rectangle that is not in the corner, or not mip level 0: the game's backend copies the wrong pixels (it takes a size for a
  corner, and ignores the level). `VulkanGpu` does what the parameters say. The game itself never does this.
- Depth can be read back. The game's backend fails there with an OpenGL error.
- Mistakes such as a missing uniform throw. The game's backend finds them only in a development environment, and otherwise skips the draw.

### The game's pipelines

`GpuDeviceProbe` draws with every pipeline of the game's own list (`class_10799.method_67886`) on both devices: the game's GLSL
on OpenGL, Vesper's SPIR-V on Vulkan. Each is drawn three times at 160x120 with other values in every uniform, texture and
vertex attribute, and colour and written depth are compared byte by byte. It also checks that each OpenGL picture shows
something and that the three differ. Measured on 2026-12-25 on an RTX 5060 (driver 621.47):

| Result | Pipelines |
| --- | --- |
| identical | 72 |
| within tolerance: at most 1 of 255 apart | 13 |
| within tolerance, but for at most 4 single pixels in a picture | 2 |
| differs | 0 |
| missing | 0 |

By use. Names without a mark are identical, ¹ = at most 1 of 255 apart, ² = single pixels:

| Use | Pipelines |
| --- | --- |
| Terrain, blocks | `solid_terrain`, `cutout_terrain`, `translucent_terrain`, `tripwire_terrain`, `wireframe`, `solid_block`, `cutout_block`, `tripwire_block`, `translucent_moving_block`, `crumbling`, `water_mask` |
| Entities | `entity_solid`, `entity_solid_offset_forward`, `entity_cutout`, `entity_cutout_no_cull`¹, `entity_cutout_no_cull_z_offset`¹, `entity_smooth_cutout`¹, `entity_translucent`¹, `entity_translucent_emissive`, `entity_no_outline`, `entity_shadow`, `entity_decal`¹, `item_entity_translucent_cull`, `armor_cutout_no_cull`¹, `armor_decal_cutout_no_cull`¹, `armor_translucent`¹, `eyes`, `breeze_wind`, `energy_swirl`, `glint`, `leash`, `dragon_explosion_alpha`¹, `dragon_rays`, `dragon_rays_depth`, `beacon_beam_opaque`, `beacon_beam_translucent`, `end_portal`², `end_gateway`², `outline_cull`, `outline_no_cull`, `entity_outline_blit` |
| Text | `text`, `text_see_through`, `text_polygon_offset`¹, `text_background`, `text_background_see_through`, `text_intensity`¹, `text_intensity_see_through`, `gui_text`, `gui_text_intensity` |
| GUI | `gui`, `gui_invert`, `gui_text_highlight`, `gui_textured`, `gui_textured_premultiplied_alpha`, `gui_opaque_textured_background`, `gui_nausea_overlay`, `crosshair`, `vignette`, `block_screen_effect`, `fire_screen_effect`, `mojang_logo`, `panorama` |
| Particles | `opaque_particle`, `translucent_particle` |
| Sky | `sky`, `stars`, `celestial`, `sunrise_sunset`, `end_sky` |
| Clouds | `clouds`, `flat_clouds` |
| Weather, world | `weather_depth_write`¹, `weather_no_depth_write`, `lightning`, `world_border`¹ |
| Light texture | `lightmap` |
| Block animation | `animate_sprite_blit`, `animate_sprite_interpolate` |
| Lines, debugging | `lines`, `lines_translucent`, `secondary_block_outline`, `debug_filled_box`, `debug_quads`, `debug_triangle_fan`, `debug_points`, `tracy_blit` |

The single pixels: at most 3 of 19200, by at most 3 of 255. Not traced; both shaders use sine and cosine, whose last digits
Vulkan leaves to the driver.

What this does not show: that the game sets the same uniforms and textures as the probe, anything on another GPU, and
combinations of a pipeline with a target or vertex format that the probe does not use.

### Post effects

The game reads its post effects from files (`assets/minecraft/post_effect`), makes a pipeline for each pass, and runs them with its own code
(`class_279`, `class_283`). None of that is replaced: Vulkan only needs the shaders, and `GpuShaders` describes them like all others. Numbers that make
the look (colour matrices, sizes, the spider's eyes) come from the game's effect files through its own uniforms, or are read from its shader files by `GameNumbers`.

`GpuDeviceProbe` runs each effect in the game's jar with the game's code on both devices (`EffectScene`). Every target is filled with patches of
colour, alpha and depth, at three sizes and three strengths of the menu blur; colours of the main and the outline target and the main depth are
compared byte by byte, and each effect has to change something. Measured on 2026-12-25 on the RTX 5060 (driver 621.47):

| Effect | Used for | Result |
| --- | --- | --- |
| `blur` | behind menus | identical |
| `entity_outline` | glowing | identical |
| `transparency` | Fabulous graphics | identical |
| `creeper`, `spider`, `invert` | looking through a creeper, spider, enderman | identical |

**Effects that cannot be drawn.** Each time the game asks for an effect, `PostEffects` looks at all its passes (once per loaded effect): a Vulkan version of
the shaders, every input and uniform they read, each uniform's size, and whether the driver makes the pipeline. If anything is missing, `vkgame`
gives the game null, its own answer for an effect that did not load, and the effect is in `postEffectsLeftOut` with the reason. The game accepts null
at all four places that ask (`HookCheck`).

**Blurs without end.** The radius of the menu blur is a uniform: a resource pack's effect file can ask for any number, and from about 2^24 on the
loop would never end and hang the GPU. The Vulkan shader limits it to 0 to 64 texels (`GpuShaders.MOST_BLUR`; the game's own option goes up to 10), so a pack
that asks for more gets a weaker blur than on OpenGL. `GpuCheck` looks for the limit in the shader, and the probe runs oversized radii on the GPU.

Not shown by this: the effects in the running game, and Fabulous graphics as a whole. Its last pass is the one compared here; how the game fills
the layers before it was not run on Vulkan.

### Steps

Each can be tested alone. The game stays on OpenGL unless `vkgame` (step 5) is switched on. Size: S = one task, M = a few, L = many.

| | Step | Tested by | Size | Risk |
| --- | --- | --- | --- | --- |
| 1 | The device, offline | `GpuDeviceProbe`: done on two GPUs (NVIDIA, Intel) | L | done; AMD and the validation layer open |
| 2 | `vkgpu` in a real game | One launch, and the report entry | S | low |
| 3 | All of the game's shaders, texel buffers, points | The probe draws with each of the 87 pipelines on both devices: done on two GPUs, 0 differ, 0 missing | L | done with choice 2; AMD and the validation layer open |
| 3b | Post effects (blur, entity outline, Fabulous graphics and others, not in the list of 87); refusing packs and mods with shaders of their own, or choice 1 for them | The probe runs the game's 6 effects on both devices: done on two GPUs, 0 differ. Packs and mods with shaders are refused | M | done but for the owner's decision about choice 1; AMD and the validation layer open |
| 4 | A window without OpenGL: surface, swapchain, vsync, resizing, timer, the decision and the way back | `GpuWindowProbe`: done on two GPUs, losses only pretended. Open: the list for a person (see "Checking it") | M | medium: drivers differ most here; AMD, Linux and the validation layer open |
| 5 | The game on Vulkan without Sodium: device swapped in `initRenderer`, checks before the window, falling back | Written; `StartProbe` runs the start without the game: done on two GPUs. Open: the first real start (see "The first real start"), then pictures compared with OpenGL's at the same place | M | high: first time everything meets |
| 6 | Barriers, layouts, uploads and memory made fast | The probe still agrees; measurements against step 5 | M | medium: mistakes show on other GPUs only; needs the validation layer |
| 7 | Sodium on Vulkan: `RenderDevice`, `ChunkRenderer`, terrain shader | Sodium's region code runs offline on both devices, buffers compared: done on two GPUs (`SodiumLayerProbe`). The hooks: written, the start with Sodium runs offline on two GPUs (`StartProbe sodium`). Chunk renderer and shader: made-up terrain compared with Sodium's own renderer on two GPUs (`SodiumTerrainProbe`). Connected to the game's targets, textures and options: compared offline on two GPUs (`GameTerrain`). Open: the real start (see "What is missing for a first real start with Sodium and Lithium") | L | high: licence question, one Sodium version, shader has to match Sodium's look |
| 8 | Real use: other mods, AMD and Intel, Linux, long sessions | The game | L | high |

**When a speed comparison makes sense.** After step 6 for vanilla: Vulkan alone against OpenGL alone, without Sodium. After
step 7 for the setup that matters: Sodium on Vulkan against Sodium on OpenGL, same Sodium version and settings, and against
VulkanMod. Before that, numbers say nothing about the goal: `frame` and `replace` run two APIs that wait for each other, and
steps 1 to 5 use barriers that are meant to be replaced. Nothing here says that Vulkan will be faster. Sodium on OpenGL already draws
many sections with few calls, so the gain could be small.

### Not known

- Whether Vesper's shader matches Sodium's outside what `SodiumTerrainProbe` and `GameTerrain` draw: real textures, other GPUs (see "Drawing
  Sodium's terrain").
- Whether a mod reaches OpenGL through reflection or a native library: `GlScan` cannot see that. In the game itself OpenGL is used outside its
  backend only at the three places `vkgame` hooks (`HookCheck` looks at all of its classes).
- Whether the device breaks a Vulkan rule that this driver tolerates: the validation layer was not installed.
- Everything about speed and memory use.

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
- `TerrainHandoverCheck` (part of `EngineCheck`) proves "never both, never neither" for replacing: every order of six offers,
  draws and frame changes, and 600 frames through the real `FrameDemand` and `VkTerrainOutput` whose picture is whole,
  incomplete, late, refused, failing or cut off. With the mapped game jar on the classpath it also checks that the hooked
  methods exist.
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
  region and once with one per section, with an atlas of one colour.
  A last part does the same for texture filtering and animated textures: 240 frames of a noise atlas with five unrelated
  mip levels, every filter setting, and animated parts that change and reach Vulkan as in the game. With the mapped game jar
  on the classpath too, the reference samples through the game's own sampler class. Supersampled frames are at most 1 of
  255 apart. Plain frames are equal except for at most 4 of more than 12000 pixels in a frame; the game's filter jumps in the
  middle of texels smaller than a pixel, which explains single pixels, but this was not traced for each one. With
  anisotropy the mean difference on this noise is 13 to 15 of 255, against 46 to 49 if it were left out. It also checks that
  a replacing picture has the game's depth and which pictures count as complete.
  Without the jar it prints `SKIP` for these two parts. Parts can be run alone or in several processes at once: `copy`, `frame`,
  `light`, `filter`. Passed on 2026-12-25 on an RTX 5060 (driver 621.47, Windows 11). Run it on AMD and Intel before relying on `inset`, `full` or
  `frame` there. The validation layer was not installed, so API misuse that this driver tolerates would not have been
  noticed.
- `VkGpuCheck` (part of `EngineCheck`) covers `vkgpu` without a driver: switches, report, struct layouts, native call names, shaders,
  reading the game's numbers (from made-up files), the memory allocator and which type it takes, waiting and hanging, and the refusal of Intel's
  driver. With the mapped game jar on the classpath also the hooked method, the comparison rules and the vertices of lines.
- `vesper.engine.vulkan.GpuDeviceProbe` runs the self-test's 94 jobs without the game, on its own OpenGL backend in a hidden
  window and on `VulkanGpu`, and compares every byte. It also checks refusals (data on the Java heap and overflowing sizes among them), a readback through `RenderSystem`, a missing Vulkan
  loader, that nothing is left open, a batch that cannot be ended or sent off, and a device that never gets idle (both pretended). Then it draws with each of the game's 87 pipelines on both (`PipelineScene`, see "The
  game's pipelines") and fails if one differs or is missing. Then it runs the game's post effects on both (`EffectScene`, see "Post effects"), tries
  four effects that have to be left out with a reason, and a batch the driver never takes (pretended). Class path as for
  `SharedProbe`, plus these libraries of the game: jtracy, logging, datafixerupper, brigadier (Mojang), commons-lang3, slf4j-api, log4j
  (api, core, slf4j2-impl), fastutil, guava, netty (common, buffer, codec-base). The game's log settings make it leave a `logs` folder where it is
  started. Passed on 2026-12-25 on the RTX 5060: of the 94 results 92 are the same bytes, one differs by 1 of 255, and
  anisotropic filtering is compared by a looser rule (nearer to OpenGL's than half of what leaving it out would cost). The three
  line pictures and the `wireframe` pipeline may differ by a pixel beside, for drivers without `VK_EXT_line_rasterization`; here they are the same bytes.
  To try that rule, the wireframe is drawn once more with this driver's own lines: 6 pictures, none like OpenGL's, all accepted. In the picture of 600 small
  shapes at most 8 pixels may differ, for drivers that round an edge differently; here none does. The validation layer was not installed.
  Passed again on 2026-12-26 on the same GPU, with a device lost (pretended) in `vkAllocateMemory`, `vkMapMemory`, `vkCreateGraphicsPipelines` and
  `vkCreateImageView` while a batch is recorded: nothing is sent off after it, whether the device is closed at once or used and closed later. Also a call that
  hangs while the device is made (pretended), which is reported while it does.
  Every part runs, also after one has failed; what failed is listed at the end, and the exit code is then 1.
  **Edges cut at the near plane:** where only one API draws one (see "Known differences") and the other shows nothing, the pixel is left out of the comparison of
  thin lines, and the number is printed. Not left out: a line missing at any other depth, one at another depth, or more than a fifth of the lines (`GpuCheck`).
  Lines taken away on purpose are noticed in every picture. The rule was made for an Intel Arc iGPU (laptop-claude, 1403a4d). Passed with it on 2026-12-26 on the
  RTX 5060 (driver 621.47): 94 results, 87 pipelines and 6 post effects, 0 differ, 0 missing. `wireframe` is identical there and needs no pixel left out; drawn with
  that driver's own lines, 2 pixels of 6 pictures are.
  Passed on 2026-12-26 on an Intel Arc iGPU (driver 32.0.101.8991), post effects, losses and hangs included: 94 results, 0 differ (`lines` as lines, `600 draws` with a few
  pixels). Of the 87 pipelines 78 are identical, 5 within 1 of 255 (`vignette` and four of terrain; in another run `vignette` had a single pixel 2 away), 3 have a single pixel
  beyond that in a picture (`flat_clouds`, `end_gateway`, `end_portal`), and `wireframe` agrees as lines. The 6 post effects are identical.
  **`wireframe` there:** 66 pixels that only OpenGL draws, the edges cut at the near plane. Where Vulkan shows nothing at such a pixel (59) it is left out; the other 7, where
  another line lies behind, go through the line rule.
- `WindowCheck` (part of `EngineCheck`, through `GpuCheck`) covers the window's decisions without a driver: every reason for OpenGL, the way
  back after each kind of failure, the marker, the search for shaders in folders and zip files, present modes and formats.
- `vesper.engine.vulkan.GpuWindowProbe` opens small windows for a few seconds, one of them fullscreen for a moment. Class path as for
  `GpuDeviceProbe`. It reads the window's image back and compares every pixel with what the game's OpenGL backend puts into a window, and looks
  once at its own rectangle on the screen for the right way up. Also: all 87 pipelines on that device, vsync on and off, the game's frame limit, 36 changes
  of size with nothing left behind, minimised, fullscreen and back, timers, pretended results (out of date, suboptimal, timeout, lost surface,
  surface lost too often, lost device, a hang in showing, and showing that takes too long and is told meanwhile), a new device on the same window, a window for OpenGL after three kinds of refusal, and that `VkPresenter`
  still works. `mods=<folder>` lists the jars with shaders. Passed on 2026-12-25 on the RTX 5060 (Windows 11, one 1920x1080 screen
  used, 180 Hz), and again on 2026-12-26 with the listener for hangs at the start. The validation layer was not installed.
- `VkGameCheck` (part of `EngineCheck`) covers `vkgame` without a game: the switch, the refused mods, the start with its marker and every way back,
  the end, a lost device, the report. `WindowCheck` tries all 256 combinations of the eight reasons for OpenGL.
- `tools/sodium-probe` (developer tools, in no jar): `SodiumLayerProbe` for the buffers (see "What the region code shows") and `SodiumTerrainProbe` for the drawn
  terrain (see "Drawing Sodium's terrain"). Same class path, for the second one also commons-io. `all` prints the numbers of every picture, `walls` the measured alpha and fade values.
- `tools/start-probe` (developer tools, in no jar):
  - `vesper.engine.HookCheck` compares every hook with the game's own classes, checks that the game accepts a missing post effect wherever it loads one,
    that OpenGL is used nowhere else outside its backend, and that each of Vesper's own classes with OpenGL belongs to a module `vkgame` refuses. With the
    pinned Sodium jar also the seven places in Sodium, and 31 that differ a little and have to be left alone (`SodiumHookCheck`).
  - `startprobe.StartProbe <start>` applies the real mixins with the real mixin library to the game's own classes and goes through the
    start in the game's order in a hidden window: window, device, frames through the game's render target and `flipFrame`, closing. The
    client object is empty: no menu, world, resources or sound. In `works` the game's shader loader also hands out the menu blur, and an effect with
    an unknown shader is left out and named. The starts: `off`, `works`, `mod`, `pack`, `marker`, `hook`, `hang`, `pipeline`, `lost`. Its class path is
    in its header; besides `GpuDeviceProbe`'s it needs asm, commons-io, icu4j, oshi-core, netty-transport and lwjgl-tinyfd and -stb.
    With Sodium: `sodium-pipeline` (OpenGL; draws terrain and writes it to the file of `-Dvesper.startprobe.terrain`), `sodium` (Vulkan; compares with that file, so it comes
    second), `sodium-empty` (without terrain), `sodium-refused` (a layer with a depth bias), `sodium-other`. Its real mixins (`sodium-common.mixins.json`) are applied together with
    Vesper's, and each hooked place is entered, on Vulkan and on OpenGL. For this the probe changes two things in Sodium: a number an estimate asks the world
    for, and the constructor of `RenderSectionManager` ends once it has its chunk renderer.
    All fourteen, both `tools/sodium-probe` probes, `HookCheck`, `GpuDeviceProbe` and `GpuWindowProbe` passed on 2026-12-26 on the RTX 5060 (driver 621.47) with the two branches put
    together, and before that on the laptop's branch on an Intel Arc iGPU (driver 32.0.101.8991). On the Arc, in an earlier state, seven variants of `VkSodiumHooks` that each only claim one change were all found, two of them by a crash of the process. In `hook` another mixin really takes the window call. In `lost` the loss is pretended, and the open
    world's server is an empty object that cannot save. The message box and the notice about a late pack were not shown, and no real world was open.
- What a person has to look at in that window, or in step 5 in the game, because no check here can:
  - dragging the window's edge and moving it slowly: no wrong or stretched picture, no long freeze;
  - moving pictures with vsync on (no tearing) and off (tearing is allowed, as with OpenGL), and with G-Sync or FreeSync;
  - Alt+Tab out of fullscreen and back, the lock screen, sleep and waking up;
  - a second screen with another scaling or refresh rate, moving the window across, unplugging it; HDR switched on;
  - a real device loss (driver update or reset while it runs); a laptop with two GPUs; AMD, Intel, Linux with X11 and Wayland.
- Not yet run anywhere: `vkgame`, `vkgpu`, `inset`, `full`, `frame` and `replace` in a real game, the test window with Sodium in a real game, the mixins
  applied by a real launch, and a real device loss.
- To look at first when `frame` runs in a real game: that new chunks fade in together with the game's own drawing of them
  (`framesWithFades` rises, `framesWithoutFades` stays near 0, and `sectionsFaded` rises while chunks load, with the
  game's chunk fade option above 0); that light and fog match (night, night vision, under water, the
  Nether, the edge of the render distance), because the probe cannot show that the game's fog is already set when it is
  read; that terrain lines up while walking (view bobbing) and sprinting, that
  block outlines, cracks and shadows are not hidden by the depth step, and Fabulous graphics; that lava, fire and sea lanterns
  move and change with the game's own (`atlasAnimationReadbacks` rises); each texture filtering setting.
- Then with `replace`: that `framesReplaced` rises and `framesNeverAsked` stays 0; no flicker between replaced and original
  frames; resource reload (F3+T), chunk reload (F3+A) and changing the window size.

## The first real start

For a person, with the isolated test user `VesperLocalTest`: its own game folder, offline, only Fabric API and Vesper. `run_local.py` refuses to write
through links that could lead out of the test folders. This is a test of the picture, not of speed; frame rates from it mean nothing.

**The easy way is one line for PowerShell:** `tools/vulkan-start` (see its README) plays the same steps with OpenGL and with Vulkan, compares the pictures and
puts a short result into the clipboard. Its exit code tells a fine start, differing pictures, no Vulkan, a crash or hang (also while closing), and a bad OpenGL start to compare with apart. Prepared and tested with made-up evidence only; not run with a real game yet. By hand, for what it does not
do (the Nether, rain, breaking blocks, minimising, F3+T):

1. In Git Bash, in the repository, on this branch. The first line builds the jar and needs the cosmetic artwork, or take the jar the runner built
   from the same commit and add `--hud <path to vesper-hud.jar>` to the second:

   ```
   bash source/1.9/tools/build-hud.sh
   py source/1.9/tools/local-game/run_local.py --setup vanilla --prop vesper.engine.vkgame=on --seconds 1800 --freeze 1800 --label vkgame-first
   ```

   Both times are needed: the runner otherwise closes the game after two minutes, which counts as a bad end. If it refuses because of a `NO-BENCHMARKS`
   file, that machine is not meant to run the game: ask the owner.
2. What should be visible: the game's window may appear twice for a moment. Then the title screen, looking as always, with the
   blur behind menus. There is no sound; the test folder has none. Whether it is Vulkan is in `~/.cache/vesper-dev/local-game/vanilla/local-run.log`, also while
   the game runs: `vkgame shows the game with Vulkan`, or `vkgame the game uses OpenGL:` and the reason.
3. Create a new world in creative mode. Leave graphics on Fancy. Look at, and take a screenshot (F2) of anything wrong: terrain, water, clouds, sky by day
   and night, rain, mobs, items in the hand and inventory, text, particles, breaking a block, the Nether, a glowing mob (`/effect give @e glowing`). `postEffectsLeftOut` in the report should be empty. Then change the window's size, F11 and back,
   minimise and restore, vsync on and off, F3+T.
4. Leave with "Save and Quit" and "Quit Game". Closing the console or killing the game leaves the marker behind.
5. Send back the folder named in the last lines ("Saved results to ..."), with `vesper-engine.json`, `latest.log`, `local-run.log` and any crash report
   or `hs_err` file, and the screenshots from `~/.cache/vesper-dev/local-game/vanilla/screenshots`. In `vesper-engine.json`, `modules.vkgame` should be `on` with
   `framesShown` above 0 and `closedProperly` true. If it is `off`, `reasonsForOpenGl` says why, and the game ran normally with OpenGL.

**Back to OpenGL:** leave out `--prop vesper.engine.vkgame=on`. Nothing else is stored. After a crash or a hang the next start uses OpenGL by itself.
**To try Vulkan again after that**, delete `~/.cache/vesper-dev/local-game/vanilla/vesper-vulkan-running`. The button in the Vesper settings does the
same, but not while the switch is given on the command line.
