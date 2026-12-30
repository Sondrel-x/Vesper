# Honest microbenchmarks

From the official JMH samples (openjdk/jmh a194eea).

| Trap | Fix | Sample |
| --- | --- | --- |
| The JIT deletes work whose result is unused | Return the result, or use `Blackhole` | 08, 09 |
| The JIT computes constants in advance | Read input from non-final `@State` fields | 10 |
| Your own loop gets merged and looks too fast | Let JMH call the method | 11 |
| Tests change each other's optimisation | Keep forks on | 12 |
| One JVM start is lucky | Several forks, look at the spread | 13 |
| Two threads write to neighbouring fields | Pad or separate them | 22 |
| Neat, sorted test data | Use realistic, irregular data | 36 |

Also run with `-prof gc`: bytes per operation is often more useful for a game than nanoseconds.
