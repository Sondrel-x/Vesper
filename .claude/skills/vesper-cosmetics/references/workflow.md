# Modelling workflow

General practice is Assumption. Vesper's format is Verified in `source/1.9/art/cosmetics/README.md`.

## Blender to Minecraft
- Use Blender to find shape and movement. Rebuild it from boxes and planes in Vesper's format or Blockbench.
- Box the parts first, join late, check the outline in solid black.
- 16 texture pixels per block is Minecraft's look. Mixed pixel sizes look wrong at once.
- What carries over from game-asset lessons: fewer faces, shared textures, detail by distance, no hidden faces. What does not: normal maps, Nanite, baked high-poly detail.

## Rig and motion
- Parents like a skeleton: body, neck, head, jaw.
- Hold important poses a moment longer. Heavy things start slowly.
- Motion capture (Rokoko) records every frame. For blocky characters keep the few poses that matter, and check the feet for sliding.
- Capture data and store assets have their own licences.

## Skeletal animation in short
Each bone: position and scale blended straight, rotation with slerp, then multiplied by the parent. A mesh vertex follows up to 4 bones. Minecraft-style cubes follow exactly one bone, so no skinning is needed, which is much cheaper.

## Vesper format facts
Model pixels, -Y up, -Z forward, rotations Z then Y then X. Animation keys use Catmull-Rom. Missing states fall back: sprint to walk to idle, glide to fly to air. Emotes stop when the player moves.
