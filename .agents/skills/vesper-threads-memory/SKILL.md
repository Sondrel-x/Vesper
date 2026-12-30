---
name: vesper-threads-memory
description: Worker threads, garbage collection and native memory in Vesper without races, leaks or pauses.
---

# Threads and memory

## Threads
- World, player, screens and OpenGL belong to their own thread. A worker gets an immutable copy, computes, and the owner applies the result.
- Only the newest result counts: [LatestJob.java](examples/LatestJob.java).
- Bounded queues. Decide what happens when full: replace, merge or skip.
- Never wait for a worker on the render thread.
- Leaving a world cancels its jobs. A late result must be thrown away.
- Daemon threads with names, one shared pool per kind. More threads than cores makes frames worse.
- Virtual threads are for waiting (network), not for computing.
- Sodium, C2ME and Voxy have their own pools. `source/1.9/hud/src/vesper/engine/ThreadPlan.java` shares cores between them, counts efficiency cores as half, never raises a player's limit. It is off by default, without results yet.

## Garbage collection
- First make less garbage in per-frame code. Find it with `jfr view allocation-by-class`.
- Pool only large or native things. Small short-lived objects are cheap.
- Vesper's settings are in `source/1.9/src/Tuning.java`: tuned G1 (default), generational ZGC, or Java defaults. Do not paste flag lists from videos.
- More RAM is not faster. Too much takes memory from the system and lengthens some pauses.

## Native memory
- LWJGL order: `MemoryStack` for small and short, `memAlloc`/`memFree` for large or long, each with one owner.
- A leak here does not show in the Java heap. Watch the process size, and test with `-Dorg.lwjgl.util.DebugAllocator=true`.
- `BufferBuilder`, `NativeImage`, textures: close them.

More: [memory.md](references/memory.md)

## Testing
Self-tests with a fake clock and blocked workers, not `sleep`. Then in game: join and leave ten times, change render distance, resource reload, one hour of play, and compare memory.

## Compatibility
Java 21 and 25. LatestJob is self-tested, not run in the game.
