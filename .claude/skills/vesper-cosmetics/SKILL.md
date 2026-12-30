---
name: vesper-cosmetics
description: Model, animate and render capes, wings, pets, emotes, mobs and bosses efficiently.
---

# Cosmetics and animation

## Right path
| Making | Use |
| --- | --- |
| Vesper cosmetic or emote | Vesper's format. Read `source/1.9/art/cosmetics/README.md` first |
| Mob, boss, animated item | Blockbench and GeckoLib 5 |
| Player animation in a mod | Player Animation Library |

## Model
- The silhouette must read from 20 blocks away.
- Every cube belongs to a bone. The pivot sits where the joint bends.
- Delete faces nobody sees. Keep the source file. Original art only.
- Vesper limits: 160 quads per piece, under 900 for an outfit. Tiny parts go in `detail` and vanish at a distance. Colour channels keep recolouring working.

## Animate
1. Main poses. 2. Wind-up and follow-through. 3. Delay connected parts. 4. First and last frame of a loop match. 5. Every state: idle, walk, sprint, sneak, air, fly, glide, swim.
- Trailing parts: Vesper's `follow`, or [LagChain.java](examples/LagChain.java), which moves the same at any FPS. No baked cloth simulation.
- Bosses: the wind-up warns the player. The server decides the hit.

## Render (Verified in `Cosmetics.java` and `Quality.java`)
- Bake geometry once and share it. Only bone rotations change.
- One draw per piece, two with glow, through vanilla's entity layers, so Sodium, Iris and culling treat it like armour.
- Far away: fewer bones, slower updates, then nothing. Automatic keeps cosmetics near 2.5% of the frame, at most 0.6 ms.
- Send only what is worn and which emote started. Movement is computed locally.
- Hitboxes, movement and combat stay untouched. Nothing may hide a player or make them harder to see.

More: [workflow.md](references/workflow.md)

## Testing
`source/1.9/art/cosmetics/look.py` for a picture, then `source/1.9/art/collection.py` (44 pieces, 1,458 quads, largest 132 at 3a5e820). In game: all sides, first person, with armour, elytra and cape, swimming, a red-green check of the colours. Then the Wardrobe benchmark with 0 to 50 copies.

## Compatibility
1.21.11. GeckoLib 5.4.7 and Player Animation Library 1.1.13 have Fabric versions. LagChain is self-tested, not used in the game.
