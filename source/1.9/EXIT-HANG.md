# Windowless game JVM investigation

Preview evidence uses origin/preview/2.1 at 8b8b88d. The preview number comes from
the workflow run number (.github/workflows/preview-2.yml:129). The exact run 6
SHA is unverified. Between 69acfa2 and 8b8b88d only Layout.java differs in the
HUD tree. Integrated references below are to 492cffa before this patch.
Paths start at source/1.9, with HUD classes under hud/src/vesper.

Two long-lived processes and their helpers establish neither the shutdown
phase nor the blocking thread. Working set alone cannot distinguish them.

| Candidate | Evidence and likelihood | How to distinguish |
| --- | --- | --- |
| Game, library or other mod worker | Plausible in both. No ordinary non-daemon Vesper worker found in either HUD. Game.java:15-16 (preview), :20 (integrated) redirects output to a file, so a helper need not drain a pipe. | Look for DestroyJavaVM waiting with a surviving non-daemon worker. Identify its owner from the stack and installed mod list. |
| Save or server stop | Possible in both. No Vesper save hook found. GamePresence.java:65-79 observes only process lifetime. | Compare server thread, storage futures, file locks and last save messages over time. A missing window or quiet log cannot certify a completed save. |
| Native render teardown or upload | Possible in both. Integrated cosmetics/Skins.java:42-58 uploads inline. No dedicated upload thread found. | Look for a stationary render stack in a driver, GLFW or native upload. Use a native stack if Java attach fails. |
| Wardrobe and network work | Very unlikely directly. Both cosmetics/Presence.java:13-22 use a daemon executor and request deadlines. Wardrobe.java:108-110 preview and :182-184 integrated check completion before joining. Integrated Models.java:11-12 also uses a daemon. | Check daemon flags and whether a live game thread waits on their locks. A stalled daemon alone cannot explain persistence. |
| Party, update, downloads, Discord | Outside game JVM. Integrated src/PartyCard.java:17 daemon, Party.java:217-237 request deadlines, src/ReleaseUpdates.java:31 virtual thread (:30 preview). Game.java:129,202 pools are scoped to launcher work (:120,173 preview). Both src/GamePresence.java:52-55,64-79 spawn a separate helper that watches exit. | Match PID and start time to JVM command and inspect game separately from helper. |
| Engine diagnostics | Absent in preview. Low but concrete risk in integrated engine/EngineReport.java:155,178-186, render/ParticleCull.java:37 and trial-only hud/Hud.java:17. JVM waits for hooks even if output stalls. | Look for shutdown joining hooks stuck in report collection, stdout or file I/O. Patch limits each concurrent hook to a two-second writer join. Late output can be incomplete. |
| Vulkan workers | Absent in preview. Low for integrated experimental paths. engine/VkProbe.java:58-61 uses daemon and timed get. VkDevice.java:106-107,149-161 bounds presenter wait and surface revoke, but :184 calls native window destruction synchronously. SharedProbe.java:118,136,245 uses daemon and timed joins. | Confirm enabled modules and inspect window thread for native teardown. A daemon probe in native code alone is insufficient evidence. |

On recurrence collect two local game JVM dumps about 30 seconds apart with
`jcmd <pid> Thread.print -l` and preserve the log tail before intervention.
Remove credentials and personal paths before sharing. Never infer permission
to terminate from elapsed time.

## Launcher proposal only

Track the launched PID plus start instant using the GamePresence registration
(src/GamePresence.java:18). After a previously visible game window disappears,
allow a grace period and recheck identity, window state and process exit.
Ignore minimized windows and cancel on reappearance. Defer while save progress
is visible. If still alive, show one dismissible notice on launcher return,
“Minecraft is still running in the background and may be saving.”
Offer Wait and Collect diagnostics. Never stop the game automatically.
