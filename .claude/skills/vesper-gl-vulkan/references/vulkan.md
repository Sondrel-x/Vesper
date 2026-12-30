# Vulkan notes

Sources: Khronos Vulkan-Samples `6a38c1d`, Vulkan-Guide, vulkan-tutorial `a46182a`. The samples' advice leans to phones (tile-based GPUs). Lines marked (tile) matter less on desktop cards.

| Topic | Do | Avoid |
| --- | --- | --- |
| Command buffers | `ONE_TIME_SUBMIT`, reset the whole pool | Reset flag on each buffer, many tiny secondary buffers |
| Descriptors | Reuse sets, dynamic offsets, few buffers | Allocating or updating sets every frame |
| Constants | Push constants up to 128 bytes, specialization constants | Big uniform blocks for one value |
| Barriers | Source stage early, destination stage late, many barriers in one call | `ALL_GRAPHICS` to `ALL_GRAPHICS`, `BOTTOM_OF_PIPE` to `TOP_OF_PIPE` |
| Async compute | Separate queue for work that overlaps drawing | Compute that the same frame's drawing waits for |
| Reading back | Fence, then read some frames later | Waiting for the GPU |
| Swapchain | 3 images, and check what you got | 2 images: a missed vsync halves the frame rate |
| Targets | `loadOp`/`storeOp` `DONT_CARE` when content is not needed (tile) | Loading an old image you overwrite |

## Present modes
`FIFO` always exists, no tearing, most delay when the GPU is the limit. `MAILBOX` lower delay, more power, not everywhere. `IMMEDIATE` least waiting, can tear. The player chooses.

## Order of learning
Instance and device, swapchain, one triangle with dynamic rendering, two frames in flight, staging buffer, depth, textures, then indirect drawing. The old tutorial's render passes still work but add code. "Little Vulkan Engine" (2022) is good for structure and older in its API use.
