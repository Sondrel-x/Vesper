# Memory

Sources: `source/1.9/src/Tuning.java`, LWJGL Memory FAQ, JMH samples.

## Vesper's heap sizes
4, 5, 6 or 8 GB by mod count (over 25, 60, 120), +1 for shaders, at least 6 with distant terrain, never more than half the computer's memory, 3 GB on an 8 GB computer. `Xms` equals `Xmx`.

| Mode | For | Cost |
| --- | --- | --- |
| Balanced, G1 with a 40 ms goal | Most players | Short pauses |
| Low latency, ZGC | Steady frames with memory to spare | More memory and CPU |
| Java defaults | Finding out whether flags are the problem | |

`-XX:+ZGenerational` only before Java 23. The goal of 40 ms is a goal, not a promise.

## Finding a leak
1. Do the same thing ten times, for example join and leave.
2. `jcmd <pid> GC.class_histogram` before and after.
3. A class that grew each time: take a heap dump and follow what holds it. Often a static map, a listener that was never removed, or a cache keyed by entity or player.
4. Process grows, heap does not: native memory. `-XX:NativeMemoryTracking=summary`, then `jcmd <pid> VM.native_memory`. LWJGL's own memory needs its debug allocator.

Heap dumps contain tokens and chat. Never share one.

## Data layout
- Arrays of primitives instead of lists of small objects, for data walked every frame.
- fastutil maps instead of boxed keys. Minecraft already ships it.
- Two threads writing neighbouring fields slow each other down (false sharing).
