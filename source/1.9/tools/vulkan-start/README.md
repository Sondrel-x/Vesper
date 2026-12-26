# First real start of Vesper's own Vulkan renderer

A picture test with an isolated offline test user. No benchmark. **Never run with a real game yet** (state: 2026-12-26).

## For the owner

This shows whether Minecraft can draw its picture in the new way (Vulkan) instead of the usual one (OpenGL). Your own Minecraft, account and
worlds are not used or changed.

1. Close Minecraft. Press the Windows key, type `PowerShell` and press Enter. A window with text opens.
2. Copy this whole line, paste it into that window with Ctrl+V and press Enter:

   ```powershell
   $c=git -C "$HOME\Projects\Vesper" rev-parse --verify --quiet origin/claude/vesper-2.2-vulkan; $b="$HOME\Projects\worktrees\vc-build-"+"$c".PadRight(10).Substring(0,10).Trim()+"\source\1.9"; if((Test-Path "$b\build\vesper-hud.jar") -and (Test-Path "$b\tools\vulkan-start\start.py")){py "$b\tools\vulkan-start\start.py" --run}else{'The test version is not ready on this computer yet. Nothing was started. Please send this message back.'}
   ```

3. Do not touch mouse and keyboard now. Minecraft opens by itself, plays by itself and closes, and then does the same a second time. Each
   time it is stopped after 5 minutes at the latest; getting ready and comparing the pictures come on top. The second time its window may open, close and open again: that is normal. If a message box appears, click OK.
4. At the end the window shows a result between two lines of `=====`. It is copied already: click into the chat and press Ctrl+V. That is all
   that has to be sent, also if it says that something went wrong. There is nothing to repair.

To stop early, first close the PowerShell window, then Minecraft. If the computer does not react for more than 10 minutes, restart it. Vulkan is
switched on for this one test start only, not in your own Minecraft.

For developers: the line asks git for the last pushed commit of `claude/vesper-2.2-vulkan` and takes only the build folder with that commit in its
name. If that build is missing nothing starts; an older or another branch's build is never taken. The build writes the jar before it runs
`EngineCheck`, so give out the line only after the runner has reported the build as passed.

## What it does

- `start.py` without `--run` is a dry-run: files and their checksums, Java 21, the Vesper jar, the world, links, disk space, running games, and
  whether the driver compiles. It exits 0 when none of these is in the way. The Vesper jar is checked by the names of its classes only: all of this
  source's engine classes, and none of `hud/sodium-vulkan` (the list comes from that folder).
- **Links are refused:** symbolic links, junctions and files with a second name anywhere in the world template, and links at or above the template,
  the test folders and the evidence folder, up to the user's own folder. Looked at before anything starts and again before each start. `run_local.py`
  itself also refuses a world with a link in it, for every tool that uses it.
- With `--run` it first downloads public files that are missing (checksums as in the catalog), checks the same, and then plays two starts with
  the same setup, once without and once with `-Dvesper.engine.vkgame=on`. Limit: 300 seconds each.
- Each start goes through `local-game/run_local.py`: user `VesperLocalTest`, offline, own folder
  `~/.cache/vesper-dev/local-game/vulkan-start-*` (emptied before each start), a copy of the world template `seed-8675309`. Only the process it
  started is ever stopped. It refuses to start while another Minecraft runs or another test holds the GPU lock.
- `driver/` plays in the game: blocks, water, mobs with one glowing, landscape, clouds, night sky, HUD, inventory, chat, settings, turning,
  walking, a smaller window, vsync on and off, fullscreen and back. It takes 14 pictures. `GateAim` and `GateCoords` are the functional
  gate's, byte for byte.
- `Compare.java` counts the pixels in which a colour channel differs by more than 8 of 255. Up to 1% is "as OpenGL", up to 5% "a little
  different". These two limits are a first guess: how much two OpenGL starts differ from each other was not measured.

Evidence: `~/.cache/vesper-dev/vulkan-start/<time>/` with `result.txt`, `opengl/` and `vulkan/` (logs, `vesper-engine.json`, pictures, crash
reports) and `compared/` (OpenGL, Vulkan and the difference next to each other).

| Exit code | Meaning |
| --- | --- |
| 0 | Started on Vulkan, all steps done, closed by itself, and all 14 pictures are like OpenGL's: up to 1% differs, up to 5% in `water`, `clouds` and `chat` |
| 3 | Started on Vulkan and closed by itself, but a picture differs more, is missing, or not all steps were done |
| 4 | No picture of the game on Vulkan was seen, and no crash or hang: it used OpenGL, or it is not known |
| 5 | The start with Vulkan crashed, hung or did not close properly, or its end was not seen after it had run on Vulkan |
| 1 | No result: refused, not ready, or broken off |
| 2 | Wrong arguments |

The driver writes `vesper-start.json` before the game closes, so `allSteps` in it says nothing about the closing. That is taken from the process: it has
to end by itself within the limit, with code 0, without a crash report, and without Vulkan's mark for a bad end. A hang while closing is reported as one,
with the seconds since the game was asked to close. What a person sees in the pictures counts more than the two limits.

## After a failure

- The switch is given on the command line of the one start only. The result says whether it was stored in the test folder all the same. Other folders
  are not looked at.
- Inside the test folder a crash also leaves `vesper-vulkan-running` behind (`crashMarkLeft` in `run.json`). The next paste empties the
  folder, so it tries Vulkan again. That is intended: pasting asks for it.
- If the graphics driver hangs, the game is closed at the limit. If it already hangs at the first question (which GPUs are there), the game goes on
  with OpenGL after three seconds. Either way the result names the call.

## Later: with Sodium

    py source/1.9/tools/vulkan-start/start.py --run --sodium

Fabric API, Sodium and Lithium only. `hud/sodium-vulkan` is compiled into `vesper-sodium-vulkan-TEST-ONLY.jar`, which exists in a temporary folder
and in the Vulkan start's test folder only. No build script knows it (`test_start.py` checks that), and a Vesper jar that contains it is refused.

Vesper's chunk renderer is not connected to the game yet, so this start sets `vesper.vkgame.sodiumWithoutTerrain`: **the world has no terrain on
Vulkan**, and pictures with terrain differ. It shows whether Sodium starts, builds its meshes and closes on Vulkan.

## Tests

    py -m unittest discover -s source/1.9/tools/vulkan-start -p test_start.py

No game, no GPU, no downloads. The tests that compile the driver and the part for Sodium need the dev cache and are skipped without it.
