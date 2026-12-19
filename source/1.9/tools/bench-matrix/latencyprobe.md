# Interpreting configs-latencyprobe.json

Compare the off/on fly arms for frame cost. The on gate requires render starts,
submits and client-thread packet pairs. An unattended run can have zero input
samples. Never interpret an empty histogram as zero latency.

For input coverage, use an isolated interactive run with keyboard presses,
mouse movement, clicks and scrolling. Check keyboardCallbacks, mouseCallbacks
and inputToEligibleSubmit.samples in vesper-engine.json. A zero counter after
known activity suggests a missed hook. For injection diagnostics in a separate
development launch, enable -Dmixin.debug.countInjections=true (global, including
other mods). MouseMixin expects all three callbacks. Production hooks remain
optional. The 1.21.11 targets are the primitive GLFW callback methods before
event conversion and scheduling.

inputToEligibleSubmit spans GLFW callback entry during polling to the pre-swap
hook for the next frame whose render start follows the callback. It cannot
show whether the game consumed the event or when pixels appeared.
nettyToMain begins at decoded packet dispatch (after listener acceptance)
and ends immediately before client handling. packetQueueWait starts at queue
entry construction. Neither measures wire latency. Histogram percentiles are
100 microsecond upper bounds clipped at one second. Check over1s for clipping.
