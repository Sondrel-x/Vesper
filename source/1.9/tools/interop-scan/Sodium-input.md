# Offline Sodium fixture rejection and conformance scaffolding

The remaining 0.8.15 changes from 1f6b94a are offline test scaffolding only.
No verified 0.8.15 jar was tested. The SAMPLE digest is unconfirmed.
These checks neither read nor verify fade data for any version. They do
not enable runtime support. The unconfirmed sample is explicitly refused.

Before relying on a fixture, resolve its SHA-512 through Modrinth
`/v2/version_file/{sha512}?algorithm=sha512` and confirm project AANobbMI,
the expected version and the Fabric file for Minecraft 1.21.11.
A local digest match alone cannot establish provenance.

Compile SodiumFixture alongside SodiumMeshConformance. Run the latter
with one verified Sodium jar on the intermediary test classpath.
SodiumFixture rejects missing, ambiguous or unexpected inputs. The
conformance harness checks hook descriptors before testing the encoder,
section indices and visibility.
