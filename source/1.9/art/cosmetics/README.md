# Vesper cosmetics: asset format and pipeline

All cosmetic art is original and lives here, separate from engine code. `bake.py` turns it into the
runtime files the HUD mod loads; CI runs it on every build (`art/collection.py` is a wrapper).

```
catalog.json      items, slots, collections (authoring copy; bake writes the runtime copy)
pieces.py         the shapes, one function per piece
smooth.py         the tools they use, the baker and the preview shading
anims/*.json      keyframe animation sets shared by items
emotes.json       player emotes (vanilla body parts)
look.py           draws pieces on the mannequin
models/, textures/, draft/, vcm.py   the blocky 2.2 pieces. Only vcm.py is still used (attach names, rotations)
```

## Look
Decided 2026-12-31 by Sondrel: Vesper's own pieces are smooth and curved, not blocky. Minecraft's animals are the
exception: they keep the game's own models and skins (`Companions.java`), sized to fit the head or shoulder.
The wolf and pup are one item each: a style (`variants`, with its own `extra` skin) is the coat, primary tints the fur
and secondary colours the collar. They lie in the same pose as the cats.
Capes keep their pixel artwork on smooth cloth.

## Space and units
Shapes are written in Minecraft pixels: +x is the player's left, +y up, +z the player's front, with the origin at the
pivot of the part they are attached to (`head`, `body`, `rightArm`, ...). The head is x -4..4, y 0..8, z -4..4; the body
x -4..4, y -12..0, z -2..2. `bake` converts to the game's space. Bone rotations are degrees in the game's space,
applied Z then Y then X (as `ModelPart`).

## Shapes
```python
@piece('celestial_halo', 'head', [Bone('halo', None, (0, 11, 0))], ['Rays', 'Stars'])
def celestial_halo(s):
    s.ring((0, 11, 0), 5.1, (.42, .30), LIGHT, 'halo', 40, 6)
    s.part = 1        # belongs to 'Rays', which the player can hide
```
The function runs three times with a lower `s.q`, so one description gives all three levels of detail. Past the first
level the smallest surfaces are dropped until the piece fits its budget. A bone chain bends a surface smoothly.

| | Full | Medium | Far |
|---|---|---|---|
| Faces per piece | 1,700 (ghost 5,200) | 560 (1,500) | 190 (460) |
| Heaviest full outfit | 12,000 | 4,900 | 2,100 |
| Balanced preset, other players | to 8 blocks | to 24 | to 64 |

`bake.py` and `FitCheck` stop the build when a limit is passed. `Cosmetics.java` also caps the faces per frame, so a
crowd drops to the far level. 2.1 had smooth pieces without levels and was too slow: do not remove them.

## Colour
Each material is a colour channel (primary, secondary, accent, glow, or fixed white) with a finish: cloth, matte, satin,
metal, pearl, glow, glass or ink. A finish is a small shaded tile, looked up by how much the surface faces the viewer
and the sky. The formulas in `smooth.py` and `ShadeMap.java` must match; `FitCheck` compares them.

## Animation sets
```json
{"mirror": [["ear_l","ear_r"]],
 "clips": {"idle": {"length": 4, "bones": {"ear_l": [[t, rx, ry, rz], ...]}}, "walk": ..., "sprint": ...,
           "sneak": ..., "air": ..., "fly": ..., "glide": ..., "swim": ...},
 "follow": {"tail2": {"lag": 1, "pitchForward": 2, "pitchVertical": 3, "yawTurn": -0.06, "rollTurn": 0, "limit": 25}},
 "poses": [{"wing_l": [0,20,4]}]}
```
Keys are Catmull-Rom interpolated; missing states fall back (sprint→walk→idle, glide→fly→air).
State weights blend smoothly from movement measured locally, so nothing animation-related is sent
over the network. `follow` adds lagged secondary motion from speed, vertical speed and turning.
Only bones the model has are used, so one set can serve several items.

## Emotes
`emotes.json`: per emote `length`, `loop` and keyframes per vanilla part. Arms and legs replace the
vanilla pose, head and body add to it. Emotes stop when the player moves; looping ones after 30 s.

## Player options
Saved and synced as text (`Look.java`). New since 2.2: finish `~f`, glow `~g`, sideways `~x`, depth `~z`, tilt `~r`, hidden
parts `~d`. The limits per slot are `ROOM` in `bake.py`. The 2.2 wardrobe service rejects options it does not know, so
clients send `look` without them and `look2` with them. Other players see the new options once the service is updated.

## Runtime format (VCM2)
Big-endian: magic `VCM2`, own-texture flag, materials, bones (name, parent, pivot in blocks, rest rotation in radians),
attach part, then per level: runs (draw pass, hideable part, vertex and face counts), vertices (position in 1/2048 block,
normal, two bones and a weight, material, soft shadow) and faces. Written by `Piece.bake`, read by `VcmModel.java`,
which validates every index and size before use.

## Reviewing art
`python3 look.py out.png <item ids> [--worn] [--level 0|1|2]` renders items on the mannequin; `bake.py` writes contact
sheets to `art/previews/`. CI's showcase job runs the real game and posts screenshots of every
piece and the emotes to the internal `cosmetics-ci-shots` draft release.

## Benchmark procedure
In game: Right Shift → Wardrobe → Settings → Run benchmark. It draws 0, 1, 5, 10, 25 and 50 copies
of your outfit in front of you (2 s warm-up, 8 s measured each) and writes
`.minecraft/vesper-benchmarks/cosmetics-<time>.csv` with average FPS, 1% and 0.1% lows, frame-time
percentiles, cosmetic CPU time per frame, heap and the active preset.
Run it twice in the same spot, at the same render distance: once with Distant Terrain off and once
with it on (Optimal FPS + Distant Terrain preset). Compare the cosmetic µs/frame column, which
should stay flat, and the lows. Never report numbers that were not measured.
