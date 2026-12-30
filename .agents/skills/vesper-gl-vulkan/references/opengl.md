# OpenGL notes

Sources: LearnOpenGL, LWJGL wiki `3dd6e84`, partly read video transcripts. For learning and for the engine, not for mods.

- **Instancing:** one mesh, a per-instance buffer, one draw. Worth it for many copies, not for five.
- **Batching:** many small meshes in one buffer. The cost moves to filling the buffer, so refill only what changed.
- **Culling:** test a bounding box against 6 planes. Too small a box makes things vanish at the screen edge, so include animation and shadows.
- **Uniforms:** look up locations once. Put shared values in a uniform buffer.
- **Update a buffer:** map an unused region. `glBufferSubData` into a buffer in use can stall or copy.
- **Reading back** (`glReadPixels`, queries) without a fence makes the CPU wait.
- **Errors:** debug output callback. `glGetError` in a loop only while hunting a bug, it costs time.
- **State:** leave it as found. Blaze3D and Sodium cache it, and a changed binding breaks them far away from your code.
- **Skeletal animation:** blend position and scale straight, rotation with slerp, at most 4 bones per vertex.
- **Depth:** near plane as far out as acceptable. Reversed depth is more precise.

## A chunk renderer in short
Mesh on workers from a snapshot, hide faces between solid blocks, pack vertices tightly, keep chunks in regions of one buffer, cull regions first, draw with multi-draw indirect, sort translucent parts when the camera moves. Vesper's version starts at `source/1.9/hud/src/vesper/engine/`. Write it from the idea. Do not copy Sodium: its licence forbids competing use.
