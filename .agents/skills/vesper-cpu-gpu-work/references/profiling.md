# Profiling

Never benchmark where a `NO-BENCHMARKS` file exists.

## Java Flight Recorder
- Vesper: `source/1.9/tools/local-game/run_local.py --jfr`, then `source/1.9/tools/local-game/jfr_top.py`.
- Else: `-XX:StartFlightRecording=settings=profile,filename=p.jfr,dumponexit=true`, or `jcmd <pid> JFR.start` and `JFR.dump filename=p.jfr`.
- Read: `jfr summary p.jfr`, `jfr view hot-methods p.jfr`, `jfr view gc-pauses p.jfr`, `jfr view allocation-by-class p.jfr`.
- It samples Java code. Time inside the graphics driver shows as a native method, which can also mean "waiting for the GPU".
- Java 21 can miss some hot spots. Confirm with a second method.

## spark
- Healthy: 20 TPS, 50 ms per tick or less.
- Steady lag: `/spark profiler`. Spikes: `/spark tickmonitor --threshold-tick 50`, then `/spark profiler --only-ticks-over 100`.
- The report is a public link. Ask the project owner before sharing.

## RenderDoc
- One good frame, one bad frame, same place. Compare pass by pass.
- It shows what is drawn. Its timings are a guide only; use Nsight, Radeon GPU Profiler or Intel GPA for real ones.
- Private test world only, never with anti-cheat running.
