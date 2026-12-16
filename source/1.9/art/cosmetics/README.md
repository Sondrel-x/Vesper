# Vesper cosmetics: asset format and pipeline

All cosmetic art is original and lives here, separate from engine code. `bake.py` turns it into the
runtime files the HUD mod loads; CI runs it on every build (`art/collection.py` is a wrapper).

```
catalog.json      items, slots, collections (authoring copy; bake writes the runtime copy)
models/*.json     bones with box cubes and planes (Minecraft model pixels)
textures/*.txt    palette-letter pixel textures (recolourable)
anims/*.json      keyframe animation sets shared by items
emotes.json       player emotes (vanilla body parts)
draft/*.py        generators that draw textures and voxel accessories; their output is the source of truth
```

## Space and units
Model pixels in the space of the vanilla part the model is attached to (`attach`: head, body,
rightArm, leftArm, rightLeg, leftLeg), the same as Blockbench's "Modded Entity" format: -Y is up,
-Z is the player's front, -X is the player's right. Rotations are degrees, applied Z then Y then X
(as `ModelPart`). Head pieces sit on the head cube (-4,-8,-4)–(4,0,4); body pieces on (-4,0,-2)–(4,12,2).

## Models
```json
{"attach": "head", "size": [64, 32], "render": "cutout|translucent",
 "bones": [{"name": "horn_l", "parent": "root", "pivot": [3,-7.5,-1.5], "rot": [-12,0,48],
            "cubes": [{"from": [2,-10,-2.5], "size": [2,3,2], "uv": [0,0], "inflate": 0.35, "mirror": false,
                       "hide": ["up"], "faceUV": {"north": [u,v]}}],
            "planes": [{"from": [x,y,z], "size": [w,h], "uv": [u,v], "axis": "z|x|y"}]}],
 "mirror": [["horn_l", "horn_r"]],     // copies the subtree across X
 "detail": ["horn_l_tip"]}             // dropped at the middle LOD band
```
Cubes use vanilla box UV. Planes are single double-sided quads with alpha cutout (wings).
Budget: 160 quads per piece (checked by `bake.py` and `FitCheck`); a full outfit stays under 900.

## Textures and colour
Each character is one pixel. Five shades per channel, darkest first, shade 4 being the colour the
player picks: `12345` primary, `abcde` secondary, `ABCDE` accent, `vwxyz` glow (emissive).
Fixed colours: `k` ink, `K` black, `W` white; `.` is transparent. `#alpha <letter> <0..1>` makes a
letter translucent (needs `"render": "translucent"`). The ramp is identical in `vcm.py` and
`Palette.java`, so the wardrobe preview, thumbnails and game match exactly.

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

## Runtime format (VCM1)
Big-endian: magic `VCM1`, flags (1 translucent, 2 emissive), texture size, palette (fixed ARGB or
channel/shade/alpha), indexed pixels, bones (name, parent, pivot in blocks, rest rotation in
radians, detail flag), attach part, quads (bone, normal, 4 × xyz uv). Read by `VcmModel.java`, which
validates every index and size before use.

## Reviewing art
`python3 look.py out.png <item ids>` renders items on the mannequin; `bake.py` writes contact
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
