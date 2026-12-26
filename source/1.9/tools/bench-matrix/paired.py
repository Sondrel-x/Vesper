"""Frozen comparisons. Positive percentages mean harm. No exploratory labels."""
import argparse
import json
import math
import statistics as st
from functools import lru_cache
from pathlib import Path

import analyze
import matrix

PRIMARY = ("average_fps", "low_1_percent", "p99_ms", "peak_ram_mib")
LABEL = dict(zip(PRIMARY, ("FPS", "1% low", "p99 frame time", "Peak memory")))
PILOT = 4
ERROR = .05 / (2 * 360)


@lru_cache(None)
def critical(n, error=ERROR):
    # With t=sqrt(df)*tan(theta), density is proportional to cos(theta)^(df-1).
    def integral(theta):
        s, c = math.sin(theta), math.cos(theta)
        value = s if n % 2 else theta
        for k in range(3 if n % 2 else 2, n - 1, 2):
            value = (s * c**(k-1) + (k-1)*value) / k
        return value
    lo, hi = 0, math.pi/2
    target = integral(hi)*(1-error)
    for _ in range(60):
        mid = (lo+hi)/2
        if integral(mid) < target:
            lo = mid
        else:
            hi = mid
    return math.sqrt(n-1)*math.tan(hi)


def metrics(run):
    out = Path(run["out"])
    data = analyze.run_metrics(out) or {}
    res = json.loads((out / "resources.json").read_text())
    data["peak_ram_mib"] = analyze.num(res["ram_ws_mib"]["max"])
    for key in ("cpu_pct", "gpu_pct"):
        data[key] = (res.get(key) or {}).get("avg")
    data["vram_game_mib"] = res.get("vram_game_mib")
    scene = analyze.read_json(out / "benchmark-scene.json") or {}
    data.update(stalls=analyze.num(scene.get("stalls")), join_ms=analyze.num(scene.get("joinMs")),
                stutter_flag=int(bool(run.get("stutter"))))
    return data


def pairs(state):
    control, full = state["configs"]
    if full.get("frozen_mode") not in ("locked", "discover") or full["baseline"] != control["name"]:
        raise ValueError("Expected frozen control and full")
    rows = {}
    for r in state["runs"]:
        if r.get("excluded"):
            continue
        key = (r["round"], r["config"])
        if key in rows or r["status"] != "valid" or r["javaVersion"] != matrix.PLAYER_JAVA:
            raise ValueError("Review failed or duplicate pair before resuming")
        rows[key] = metrics(r)
    if len(rows) % 2:
        raise ValueError("Incomplete pair, resume first")
    return [(rows[i, control["name"]], rows[i, full["name"]]) for i in range(1, len(rows)//2+1)]


def logs(rows, key):
    if any(not (a.get(key) and b.get(key) and a[key] > 0 and b[key] > 0) for a, b in rows):
        return []
    sign = 1 if key in PRIMARY[:2] else -1
    return [sign * math.log(a[key]/b[key]) for a, b in rows]


def design(rows):
    if len(rows) != PILOT:
        raise ValueError("Need four short pairs")
    samples = [logs(rows, k) for k in PRIMARY]
    if not all(samples):
        raise ValueError("Missing primary counter in short")
    noise = max(map(st.stdev, samples))
    for n in range(12, 49, 2):
        detectable = 100*math.expm1((critical(n)+.842)*noise/math.sqrt(n))
        if detectable <= 3:
            break
    return n, detectable


def estimate(rows):
    intervals = {}
    for key in PRIMARY:
        x = logs(rows, key)
        if x and st.stdev(x) > 0:
            h = critical(len(x))*st.stdev(x)/math.sqrt(len(x))
            intervals[key] = [100*math.expm1(st.mean(x)+d) for d in (-h, 0, h)]
    speed = {k: intervals[k] for k in PRIMARY[:3] if k in intervals}
    bounds = list(speed.values())
    verdict = "undecided"
    if any(lo > 3 for lo, _, hi in bounds):
        verdict = "slower on " + ", ".join(LABEL[k] for k, v in speed.items() if v[0] > 3)
        if any(hi < -3 for _, _, hi in bounds):
            verdict = "mixed"
    elif len(bounds) == 3 and all(hi <= 3 for lo, _, hi in bounds):
        if any(hi < -3 for lo, _, hi in bounds):
            verdict = "faster on " + ", ".join(LABEL[k] for k, v in speed.items() if v[2] < -3)
        elif all(lo >= -3 for lo, _, hi in bounds):
            verdict = "no relevant difference"
    if verdict.startswith("faster") and any(lo > 0 for lo, _, hi in bounds):
        verdict = "mixed"
    keys = sorted({k for pair in rows for arm in pair for k in arm})
    return dict(verdict=verdict, pairs=len(rows), harm_pct=intervals,
                stutters=[sum(pair[i].get("stutter_flag", 0) for pair in rows) for i in (0, 1)],
                flagged_arms=sum(arm.get("stutter_flag", 0) for pair in rows for arm in pair),
                unavailable=[k for k in PRIMARY if k not in intervals],
                input_latency="not measured",
                medians={k: [analyze.med([pair[i].get(k) for pair in rows]) for i in (0, 1)] for k in keys})


def review(result, state):
    if result["verdict"].startswith("faster") and any(
            r.get("config", "").endswith("-on") and
            r.get("excluded", r["status"]) not in ("valid", "validated", "disturbed")
            for r in state.get("runs", [])):
        result["verdict"] = "needs a look"


def report(state, n):
    rows = pairs(state)
    if state["configs"][1]["frozen_mode"] != "locked" or not 12 <= n <= 48 or n % 2:
        raise ValueError("Require locked comparison and planned even sample size")
    if len(rows) not in (n, 2*n):
        raise ValueError("Outside scheduled looks")
    result = estimate(rows[:n])
    again = result["verdict"] == "undecided" and not result["unavailable"]
    if len(rows) == 2*n:
        if not again:
            raise ValueError("Unplanned second look")
        result = dict(estimate(rows), first=result)
        again = False
    review(result, state)
    return dict(result, second_required=again)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("batch", type=Path)
    parser.add_argument("--planned", type=int, required=True)
    args = parser.parse_args()
    print(json.dumps(report(matrix.load_state(args.batch), args.planned), indent=2))
