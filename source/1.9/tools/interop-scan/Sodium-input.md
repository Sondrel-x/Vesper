# Internal Sodium terrain input

For the Vulkan integration, implement `SodiumFade.Required` alongside
`TerrainBridge.MeshSink` on the registered consumer. Check `SodiumFade.status`
with the full loaded version before registering or taking screen ownership.
Both current statuses require keeping stock rendering. The reader also detaches
a marked sink on first access and signals `producerStopped`. Geometry-only
diagnostics cannot certify fade. Never reuse fade across repeated lists.

The cached 0.8.12 baseline exposes RenderSection.setFadeTime(int), a private
fadeTime and RenderRegion.getCreationTime(). These signatures do not establish
the shader's time base, duration, sentinel values or per-section start times.
The reader does not publish them. Recheck the adapter version in compatibleSink
when changing the exact registry pin.

Before testing, resolve each digest in SodiumFixture through Modrinth
`/v2/version_file/{sha512}?algorithm=sha512`, require project AANobbMI and
the matching Fabric file for MC 1.21.11. The local digest check alone cannot
establish provenance. Compile SodiumFixture alongside SodiumMeshConformance.
Run the latter separately with each verified jar as the only Sodium input
on the intermediary test classpath. It checks the hash and hook descriptors
before encoder, section index and visibility tests. No 0.8.15 result yet.

For the dependency-free rejection check compile SodiumFade.java and
SodiumFadeCheck.java with javac -d into an isolated output directory and run
`vesper.engine.bridge.SodiumFadeCheck` from there.
