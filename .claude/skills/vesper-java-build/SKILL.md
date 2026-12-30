---
name: vesper-java-build
description: Java 21 and Gradle for Vesper and Fabric mods - builds, tests, dependencies, honest microbenchmarks.
---

# Java and builds

## Two builds, do not mix them
- **Vesper**: plain `javac` scripts, no Gradle, no Loom. Use `source/1.9/tools/build-hud.sh` and `source/1.9/tools/test-launcher.sh`.
- **New Fabric mods**: Gradle with Loom. Start from [build.gradle](examples/build.gradle).

## Java habits that fit this code
- Records for data, `switch` expressions, sealed types for fixed sets.
- In code that runs every frame: plain loops, primitives and reused arrays. No streams, boxing, `String.format` or capturing lambdas. Elsewhere, write the clearest version.
- Close everything that owns native memory or files with try-with-resources.
- Never swallow an exception in a hook without recording it. A silent failure looks like "the feature does nothing".
- Tests here are small `main` classes with `assert`. Run them with `-ea`, or nothing is checked.

## Gradle (official best practices)
- Commit the wrapper, use the `-bin` distribution and set `distributionSha256Sum`.
- Do not run `gradlew` from a stranger's project before reading the wrapper and build files. It is code.
- Pin exact versions. No `+` ranges.
- Build cache and configuration cache on. No network or file work while configuring.

## Microbenchmarks
Use JMH, not a loop with `nanoTime`. More in [jmh.md](references/jmh.md). A fast microbenchmark is not a faster game: confirm with vesper-frame-pacing.

## Testing
Unit check, then a real client start, then a real server start if the mod runs there. `MixinEnvironment.getCurrentEnvironment().audit()` in a test entry point applies every mixin at once.

## Compatibility
Verified: Java 21 for 1.21.11, Gradle 9.2 or newer for Loom 1.14. Java 25 is for 26.x (Fabric docs). Assumption: the JMH advice was read in its official samples, not run here.
