---
name: vesper-gl-vulkan
description: Rendering code for Vesper with Blaze3D, OpenGL or Vulkan - batching, buffers, culling, sync.
---

# OpenGL and Vulkan

Measure first with vesper-cpu-gpu-work. Read `source/1.9/hud/VULKAN-BACKEND.md` before touching Vulkan.

## Which layer
| Work | Use |
| --- | --- |
| A mod | Blaze3D: `RenderPipeline`, `RenderPass`, `GuiGraphics` |
| Vesper engine, OpenGL | Hooks on Sodium 0.8.12, optional and off on failure |
| Vesper engine, Vulkan | `source/1.9/hud/src/vesper/engine/vulkan/`, internal only |

Sodium and VulkanMod never run together. Raw GL in mods is unsupported from 26.2.

## Usual gains, in this order
1. Do not draw what nobody sees: frustum, distance, then occlusion.
2. Do not send again what did not change.
3. Fewer draws: one shared buffer for many small things, instancing for copies of one model, multi-draw for chunks.
4. Fewer state changes: sort by pipeline, then texture. Translucent things need back-to-front order.
5. Cheaper pixels: less overdraw, smaller targets, cutout instead of translucent.

## Buffers
- Never write where the GPU may still read. One region per frame in flight, freed after its fence: [FrameRing.java](examples/FrameRing.java).
- Rarely changing data: GPU memory through a staging buffer. Changing every frame: a mapped buffer.
- Integrated graphics share memory, so a staging copy can be wasted work.
- Allocate big blocks and divide them. Vulkan limits the number of allocations.

## Vulkan
- Pipelines early, with a cache saved to disk. A pipeline made while drawing is a stutter.
- One command pool per thread and frame. Reset the pool, not single buffers.
- Barriers as narrow as possible. No `vkQueueWaitIdle` or `vkDeviceWaitIdle` per frame.
- Present semaphore per swapchain image, not per frame in flight.
- `OUT_OF_DATE`: recreate the swapchain. `DEVICE_LOST`: fall back to OpenGL and say why.

More: [vulkan.md](references/vulkan.md), [opengl.md](references/opengl.md)

## Testing
Validation layers with synchronization checks, RenderDoc, resize, minimise, F11, world change, driver restart. NVIDIA, AMD and Intel each. `source/1.9/tools/vulkan-start` and `source/1.9/tools/functional-gate`.

## Compatibility
Minecraft 1.21.11 on LWJGL 3.3.3. macOS has no Vulkan of its own (MoltenVK needed). Shared images between OpenGL and Vulkan are refused on Intel OpenGL. FrameRing's self-test ran; it was not used with a real GPU.
