# Functional gate (Windows PowerShell 5.1, Python 3)

- `collect.py` collects the evidence. Without `--run` it is a dry-run and starts no game.
- `Gate.ps1` only reads archived evidence. `Test-Gate.ps1` tests it with temporary fixtures.
- `driver/` is compiled by `collect.py` when needed and never shipped.
- `configs-gate.json` is the plan. Keep it separate from matrix.py.

## Run it

    bash source/1.9/tools/build-hud.sh                        # the HUD jar under test
    py source/1.9/tools/functional-gate/collect.py            # dry-run: checks and plan
    py source/1.9/tools/functional-gate/collect.py --run      # needs permission for this machine
    powershell -File source/1.9/tools/functional-gate/Gate.ps1 <evidence folder>

`--fetch` downloads missing public files first (hash-checked). The dry-run and
the timed steps never download. The dry-run checks mod and library hashes,
setups, the HUD jar, the world template, Java, free disk space, running games
and the launcher's answer to Sodium + VulkanMod, and compiles the driver. It
exits 0 when ready and 1 with the reasons otherwise.

### Repeat selected steps in a full run

    py collect.py --into <folder> --steps vanilla,standalone,restart --reason "native crash and restart recheck"

This previews the selection. Adding `--run` when authorised archives the selected
folders and old manifest under a dated previous-* directory before collection.
Kept steps must match the Java version, HUD hash and world name and path.
Use the unchanged original template. Repeat standalone and restart together.
The sandbox ID must match standalone/run.json and savedSettings must be present unless standalone crashed before saving it.
Missing or incompatible evidence requires a full run.
Gate.ps1 prints the repeat history and evaluates the full current evidence.

Crashes fail without automatic retries. See run.json for exitHex, *-tail.log
for the last 200 lines per available log, crash-reports for JVM errors and
application-error.xml for a readable matching Windows Application Error.
Only standalone and restart allow taskbudget to turn off when a deferred
packet exceeds the 20 ms limit with the exact session failure message.

### Only the renderer failure again

    py source/1.9/tools/functional-gate/collect.py --partial --run

This plays only standalone and restart (at most 5 minutes) and works as a
dry-run without `--run` too. The evidence folder ends in `-partial` and its
manifest.json says `"partial": true`. Gate.ps1 then judges just these two steps,
prints PARTIAL first and never exits 0: 3 means both steps passed and the whole
gate is still open. Standalone's scenes are only checked for content, because
there is no vanilla to compare them with. Do not copy the two folders into
another run's evidence.

## What a run does

Eleven serial steps, one round, 135 seconds per step including setup and shutdown
(24.75 minutes maximum). The two validation steps are vesper-vulkan and
vesper-vulkan-sodium-lithium. Both request the engine Vulkan renderer and require
a shutdown report with finalReport=true, drawsTheGame=true and framesShown > 0. A fallback to OpenGL fails that step. The owner's first full
run took under 10 minutes. run_local.py starts the game as the offline test user
in `~/.cache/vesper-dev/local-game/gate-<step>` with a copy of a benchmark world
template. It stops only the process it started. The collector refuses to start
while another Minecraft game runs (an unreadable Java command line counts as
one), refuses worlds outside the template folder, and never empties a folder
it did not make. A step over its time ends the run. The shared GPU lock is held
from before the first folder is emptied until the last evidence is copied, so a
second collector or benchmark is refused or waits.

Use setup names from ../bench-matrix/lineups. Load the engine reporter even
for controls. Start each provider step without an old
config/vesper-engine.properties.

- engine "off" (vanilla, sodium, vulkanmod): pass `-Dvesper.engine=off` and no
  module switches. Open the settings screen once. Only videosettings should
  report on, since the screen remains available to turn the engine back on.
- defaults true (sodium-engine, vulkanmod-engine, boost-engine): pass no engine
  or module switches. The on list is what the build turns on by itself in that
  setup. Load a world, then capture the scenes and open the video settings screen once: several
  modules report on only after they ran. regionscan needs Sodium 0.8.12.
- standalone: switch on the listed modules with `-Dvesper.engine.<module>=on`
  and open the settings screen once. Its report says engine off, because
  neither supported renderer is loaded. The gate does not check that value.

Pass `-Dvesper.preset=fps-boost` for boost-engine. On restart keep standalone's
four modules enabled. The restart on list describes the expected report
after fallback, when vesperterrain reports off.

modules in configs-gate.json is the complete module list of the build. A
report that lacks any of them fails. Test-Gate.ps1 compares that list and
the defaults of both setups with AutoRules.java, so update both together.

In the game the driver switches to creative, stops time, weather and mob
spawning, builds one small stage per scene and saves one image per scene.
The image is taken at the end of a drawn frame, not in the client tick: there
VulkanMod returned one flat sky colour. The game window grabs the mouse, so
leave mouse and keyboard alone during a run. The driver turns the camera back
and only takes a picture after half a second with the right view. If the view
never holds still, the step fails with that problem. In
standalone it then changes two settings (view bobbing, subtitles) and saves
them. The restart hashes the same settings before changing anything.

The restart simulates a renderer failure without a debugger: the driver
registers the engine's own region visibility callback and calls
`VesperTerrain.fail("gate simulated GL failure")` from it, while a frame is
planned and before its regions are drawn. That frame must redraw the taken
sections with vanilla, which gives the two fallbacks Gate.ps1 requires (latch
plus frame). It does not exercise driver error detection. worldReady then means
the server ran a command and the change reached the client.

Around that failure the driver holds one view, down onto the natural terrain,
and saves three pictures of it: before.png, failed.png (the very frame the
failure happened in) and after.png (at least five seconds later). Before that it
saves background.png: the same direction from height 4000, as a spectator, where
every block is past the render distance and only the background is drawn.
The restart holds time at tick 10000 for all four pictures. Looking west and
down keeps the afternoon sun above the frame and the moon behind the camera.

The owner's run run-20261226-113018 is accepted (control/CONSOLIDATION-2.2.md,
2026-12-26, 18:50 UTC). All checks of Vesper itself pass, and measuring its
pictures directly found 0 holes. Gate.ps1 still prints FAIL for its restart
pictures: the bright square with a halo in background.png is the moon, so that
picture cannot serve as the reference. That is a fault of the test, not of
Vesper, and no new capture is needed. Keep the rule: in any other run a
background like this still needs an explanation. The standalone particles
comparison stays open for visual review.

Gate.ps1 compares each view with before.png, using `holes` in configs-gate.json:

- Background colours come only from background.png, never from the view, whose
  top edge may be terrain. Require opaque, nonblack sky, flat or gently graded.
  Each channel may vary by skyNeighbour between adjacent pixels and skySpread
  overall. Black counts as background in the views too.
- before.png must confirm that colour: less than minBackground of it within
  skyTolerance fails, also when terrain fills the whole view.
- Ground is what differs from all of them by more than groundDistance in a
  colour channel. Less than minGround of the picture as ground fails: nothing
  could be lost.
- Ground that is within skyTolerance of a background colour later is a hole.
  More than maxHoles of the picture (720 pixels at 1600x900) fails.
- More than reviewFraction clearly changed pixels without such holes is a
  REVIEW, for example when a lost section shows other terrain behind it.

A missing, flat or differently sized picture fails. Fully fogged ground has the
background colour, so a hole there cannot be seen, by a person either.

The conflict step starts no game. `ConflictProbe` puts both lineups in a
throwaway profile and asks the launcher's own pre-launch check.

## Evidence format

Each step has a folder with latest.log, any crash-reports files and run.json
(integer crashReports and exitCode, boolean booted). Conflict records booted
false, cleanExit and the refusal code, only for an explicit incompatibility.
Every launched step must also record problem null and worldReady true (driver),
withinTime true and runner "exited" (time), and the same origin as vanilla
(camera). A missing field fails, so whatever the collector calls INCOMPLETE
cannot pass Gate.ps1. Launched steps add vesper-engine.json and each shot as `<scene>.png`, matching
vanilla's size and with at least two visible colors. Standalone needs
vesperterrain on with positive drawsSubmitted. Standalone and restart record
savedSettings/savedProfile and loadedSettings/loadedProfile. Restart has no
scenes, but background.png, before.png, failed.png and after.png.

Gate.ps1 exits 0 when automatic checks passed, 1 on failure, 2 when a person has
to look, 3 when a partial run is fine as far as it goes, and 4 when prior crash or incomplete exit
evidence needs human approval after all other checks pass. REVIEW above 1% different ARGB pixels stays pending even alongside
other failures. Every FAIL line ends with its reason.

## Evaluate existing evidence again

Gate.ps1 only reads the folder, so it can be repeated at any time without the
game. From the repository root in PowerShell:

    powershell -NoProfile -ExecutionPolicy Bypass -File source/1.9/tools/functional-gate/Gate.ps1 "$HOME/.cache/vesper-dev/functional-gate/<run folder>"

It judges old pictures as they are. A wrong picture needs a new run. Evidence
from before the restart pictures existed fails with "picture missing".

## First real run (20261225-175343)

- All 14 VulkanMod pictures are 1600x900, alpha 255 and #b5d0ff in every pixel,
  engine off and on alike. The gate was right to fail them. An earlier picture
  from the same VulkanMod 0.6.8, taken inside a frame by the HUD benchmark,
  shows the world. So the capture moment is the likely fault, not the renderer.
  The next run has to confirm it.
- vanilla opaque was the odd picture, not standalone. Its camera was turned by
  1.8 degrees sideways and 3.9 up. Turned back it matches, and vanilla hud
  shows the same stage as standalone. Random particles explain the other REVIEW.

## What a person still has to decide

| Question | Simplest reliable way |
| --- | --- |
| Do the images show the right content? Gate.ps1 only checks size and two colors, and compares pixels only for standalone. | Open each scene from all seven launched image sets next to vanilla: 7 scenes, a few minutes. |
| Is a REVIEW a real fault? Water, particles, mobs and HUD numbers move, so they can pass 1% without one. | Compare the two originals. Opaque and leaves have no moving parts, far-terrain only distant water and mobs: treat a difference there as a fault until explained. |
| Is a restart REVIEW a real fault? Holes to the background fail by themselves, so nobody has to watch the window. | Compare before.png with failed.png and after.png: only water and mobs may differ. |
| Does a real graphics driver error get caught? | Not covered here. Rely on the engine's unit checks and ask testers for logs. |
