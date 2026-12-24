# Functional gate (Windows PowerShell 5.1)

Gate.ps1 only reads archived evidence. Test-Gate.ps1 builds temporary fixtures.
Keep configs-gate.json separate from matrix.py. No launcher is included.
For a future authorized check, collect a fresh directory per machine and build.
Use one isolated creative test user, serial steps, one round, 150 seconds per
step including setup and shutdown (nine slots, 22.5 minutes planned).
Use setup names from ../bench-matrix/lineups. Load the engine reporter even
for controls. Start each provider step without an old
config/vesper-engine.properties.

- engine "off" (vanilla, sodium, vulkanmod): pass `-Dvesper.engine=off` and no
  module switches. The settings screen stays available and reports on once it
  was opened, so do not open it in these steps.
- defaults true (sodium-engine, vulkanmod-engine, boost-engine): pass no engine
  or module switches. The on list is what the build turns on by itself in that
  setup. Load a world, then open the video settings screen once: several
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

Each provider directory uses its name from the plan. Include latest.log,
any crash-reports files and run.json with integer crashReports (new reports),
boolean booted and integer exitCode. For conflict combine both lineups at
preflight, archive the launcher log and record booted false, cleanExit true
and the configured refusal code only for an explicit incompatibility.
For successful launches include the full vesper-engine.json and each
configured shot as <scene>.png at matching camera, resolution and world state.
Each PNG must match vanilla dimensions and contain at least two visible RGB
colors. Check scene content manually. Standalone requires vesperterrain on
with positive drawsSubmitted in the final engine report.

After standalone captures, change a setting and record savedSettings (SHA-256
of canonical selected settings) and savedProfile. Restart once in the same
sandbox, archive separately under restart, record loadedSettings and loadedProfile
before overrides. For this future isolated test, use a local Java debugger
with a one-shot breakpoint at entry to VesperTerrainPlan.drawOrFallback
from the solid draw path. On the render thread evaluate
`vesper.engine.VesperTerrain.fail("gate simulated GL failure")` and resume.
This simulates the failure latch before submission so vanilla redraws the
taken sections. It does not exercise driver error detection. Verify the
world remains playable and record boolean worldReady in run.json. Archive
the shutdown engine report with the exact failure and vanilla recovery
reason and at least two fallbacks (latch plus frame). Without injection
leave this check incomplete. No repeat captures needed on restart.

For later offline evaluation supply the machine directory to Gate.ps1.
Exit 0 means automatic checks passed, 1 means failure, 2 means human review
required. REVIEW above 1% different ARGB pixels remains pending even alongside
other failures. Compare the original images before approving.
