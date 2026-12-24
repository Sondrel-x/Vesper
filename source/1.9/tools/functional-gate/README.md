# Functional gate (Windows PowerShell 5.1)

Gate.ps1 only reads archived evidence. Test-Gate.ps1 builds temporary fixtures.
Keep configs-gate.json separate from matrix.py. No launcher is included.
For a future authorized check, collect a fresh directory per machine and build.
Use one isolated creative test user, serial steps, one round, 150 seconds per
step including setup and shutdown (nine slots, 22.5 minutes planned).
Use setup names from ../bench-matrix/lineups. Load the engine reporter even
for controls, with the engine disabled for empty on lists. Otherwise enable
only the listed modules and leave other defaults untouched.

Each provider directory uses its name from the plan. Include latest.log,
any crash-reports files and run.json with integer crashReports (new reports),
boolean booted and integer exitCode. For conflict combine both lineups at
preflight, archive the launcher log and record booted false, cleanExit true
and the configured refusal code only for an explicit incompatibility.
For successful launches include the full vesper-engine.json and each
configured shot as <scene>.png at matching camera, resolution and world state.
Check scene content manually. Record the actual standalone renderer in renderer.

After standalone captures, change a setting and record savedSettings (SHA-256
of canonical selected settings) and savedProfile. Restart once in the same
sandbox, archive separately under restart, record loadedSettings and loadedProfile
before overrides, then force GL failure. Record failedRenderer from the observed
failure, renderer from actual recovery and boolean worldReady after recovery.
No repeat captures needed on restart.

For later offline evaluation supply the machine directory to Gate.ps1.
Exit 0 means automatic checks passed, 1 means failure, 2 means human review
required. REVIEW above 1% different ARGB pixels remains pending even alongside
other failures. Compare the original images before approving.
