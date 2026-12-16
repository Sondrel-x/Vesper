#!/usr/bin/env python3
"""Report a matrix batch: medians per config, change against a baseline config, and warnings.

  py analyze.py <batch dir> [--baseline velocity-off] [--json out.json]

Per config (valid runs only): runs, median average FPS, 1% and 0.1% lows, p99 / p99.9 frame time, frame-time spread,
GC time, process CPU %, RAM, GPU %, VRAM used by the game, startup (JVM start -> title screen) when the engine reported
it, and the paused-menu FPS when the GUI self-test ran. Use --recommend to compare measured FPS and lows.
"""
import re
import itertools, math, random
import argparse, csv, json, statistics as st, sys
from pathlib import Path

METRICS = [("average_fps", "avg FPS", +1), ("low_1_percent", "1% low", +1), ("low_0_1_percent", "0.1% low", +1),
           ("p99_ms", "p99 ms", -1), ("p999_ms", "p99.9 ms", -1), ("frame_time_spread_ms", "spread ms", -1),
           ("gc_ms", "GC ms", -1)]
RES = [("cpu_pct", "CPU %"), ("ram_ws_mib", "RAM MiB"), ("gpu_pct", "GPU %")]

def num(v):
    try:
        x = float(v)
        return x if math.isfinite(x) else None
    except (TypeError, ValueError): return None

def med(vals):
    v = [x for x in vals if x is not None]
    return st.median(v) if v else None

def spread_pct(vals):
    v = [x for x in vals if x is not None]
    return (max(v) - min(v)) / st.median(v) * 100 if len(v) >= 2 and st.median(v) else None

def collect(batch):
    state = json.loads((batch / "state.json").read_text())
    out = {}
    for r in state["runs"]:
        if r["status"] != "valid" or not r.get("out"): continue
        d = Path(r["out"]); c = out.setdefault(r["config"], {"rows": [], "res": [], "startup": [], "gui": []})
        rows = d / "benchmark-rows.csv"
        if rows.exists():
            text = rows.read_text(encoding="utf-8").strip().splitlines()
            # benchmark-rows.csv holds data rows only; the header lives in the setup's vesper-benchmarks.csv.
            header = header_for(text)
            rows = [dict(zip(header, row)) for row in csv.reader(text) if row and row[0] != "time"]
            # The independent sampling unit is a run, even with multiple benchmark rows.
            run = {k: med([num(row.get(k)) for row in rows]) for k, _, _ in METRICS}
            if run["average_fps"] is not None:
                c["rows"].append(run)
        if (d / "resources.json").exists(): c["res"].append(json.loads((d / "resources.json").read_text()))
        if (d / "vesper-startup.json").exists():
            try: c["startup"].append(json.loads((d / "vesper-startup.json").read_text()))
            except ValueError: pass
        if (d / "vesper-render-gui.json").exists():
            try: c["gui"].append(json.loads((d / "vesper-render-gui.json").read_text()))
            except ValueError: pass
    return state, out

HEADER = ("time,average_fps,low_1_percent,low_0_1_percent,frames,tuning,preset,frame_time_spread_ms,median_fps,p99_ms,"
          "p999_ms,gc_count,gc_ms,heap_avg_mb,heap_max_mb,label,path,render_flags,sodium").split(",")
def header_for(lines):
    for l in lines:
        if l.startswith("time,"): return l.split(",")
    return HEADER

def startup_ms(doc):
    """JVM start -> first screen after loading (title screen), from StartupTimer's vesper-startup.json."""
    return num(((doc.get("latest") or {}).get("milestonesMs") or {}).get("firstScreen"))

def reload_ms(doc):
    r = (doc.get("latest") or {}).get("reloadsMs") or []
    return med([num(x) for x in r])

def summarize(c):
    s = {"runs": len(c["rows"])}
    for key, _, _ in METRICS:
        vals = [num(r.get(key)) for r in c["rows"]]
        s[key] = med(vals); s[key + "_spread"] = spread_pct(vals)
    for key, _ in RES:
        s[key] = med([(r.get(key) or {}).get("avg") for r in c["res"]])
    s["vram_game_mib"] = med([num(r.get("vram_game_mib")) for r in c["res"]])
    s["startup_ms"] = med([startup_ms(d) for d in c["startup"]])
    s["reload_ms"] = med([reload_ms(d) for d in c["startup"]])
    s["menu_fps"] = med([num(g.get("medianReused")) for g in c["gui"]])
    return s

FOOTNOTE = (
    "Brackets show the 95% bootstrap CI for the median difference as % of the baseline median "
    "(raw units when baseline is zero). sig requires a CI excluding zero and two-sided permutation "
    "p < 0.05. ~ means inconclusive. * marks sampled p-values. Tests are unadjusted.\n"
    "With equal groups, counting only the original split and its reverse gives bounds of "
    "0.100 at 3 runs per side and 0.029 at 4. Other splits preserve both medians, so actual "
    "minimum exact p-values are 0.200 and 0.057. Reaching p < 0.05 requires at least "
    "5 runs per side (12/252 = 0.0476)."
)

def permutation(a, b, delta):
    pool = a + b
    n = len(a)
    def extreme(x, y):
        return abs(st.median(y) - st.median(x)) >= abs(delta)

    total = math.comb(len(pool), n)
    hits = 0
    if total <= 20000:
        for indices in itertools.combinations(range(len(pool)), n):
            chosen = set(indices)
            hits += extreme([pool[i] for i in indices],
                            [v for i, v in enumerate(pool) if i not in chosen])
        return hits / total, True

    rng = random.Random(1)
    for _ in range(20000):
        rng.shuffle(pool)
        hits += extreme(pool[:n], pool[n:])
    return (hits + 1) / 20001, False

def compare(base, config, key):
    def sample(group):
        return [r[key] for r in group["rows"] if r.get(key) is not None]

    a, b = sample(base), sample(config)
    if not a or not b:
        return None
    ref, value = st.median(a), st.median(b)
    delta = value - ref
    rng = random.Random(1)
    draws = [st.median(rng.choices(b, k=len(b))) - st.median(rng.choices(a, k=len(a)))
             for _ in range(2000)]
    cuts = st.quantiles(draws, n=40, method="inclusive")
    lo, hi = cuts[0], cuts[-1]
    p, exact = permutation(a, b, delta)
    return dict(ratio=value / ref if ref else None, difference=delta, ci=[lo, hi],
                p=p, exact=exact, n=[len(a), len(b)],
                sig=p < .05 and (lo > 0 or hi < 0))

def format_change(result, ref):
    if not result:
        return "-"
    scale = 100 / ref if ref else 1
    lo, hi = result["ci"]
    unit = "%" if ref else " units"
    p = f"{result['p']:.3g}".removeprefix("0")
    return (f"{result['difference'] * scale:+.3g}{unit} [{lo * scale:+.3g},{hi * scale:+.3g}] "
            f"p={p}{'' if result['exact'] else '*'} {'sig' if result['sig'] else '~'}")

def direction(result):
    if not result or not result["sig"]:
        return 0
    return 1 if result["difference"] > 0 else -1

def fps_effects(s):
    return [direction(s["comparisons"].get(k)) for k, _, _ in METRICS[:3]]

def recommend(configs, baseline):
    eligible, tradeoffs, unclear, likely = [], [], [], []
    for name, s in configs.items():
        if name == baseline or s["runs"] < 2:
            continue
        results = s["comparisons"]
        if any(not results.get(k) or min(results[k]["n"]) < 2 for k, _, _ in METRICS[:3]):
            continue
        avg, *lows = fps_effects(s)
        if -1 not in lows:
            eligible.append((s["average_fps"], name))
        elif avg > 0:
            tradeoffs.append(name)
        if not any(map(direction, results.values())):
            a = results.get("average_fps")
            # Too few runs for any p < 0.05, but every bootstrap resample points the same way: report the direction.
            if a and (a["ci"][0] > 0 or a["ci"][1] < 0):
                likely.append(f"{name} ({(a['ratio'] - 1) * 100:+.0f}% avg, n={min(a['n'])})")
            else:
                unclear.append(name)
    fastest = "none"
    if eligible:
        best = max(v for v, _ in eligible)
        fastest = ", ".join(name for v, name in eligible if v == best) + f" ({best:g} FPS)"
    print("Fastest alternative without a significant drop in lows:", fastest)
    print("Raises average, hurts consistency:", ", ".join(tradeoffs) or "none")
    print("Clear direction in the average, too few runs to confirm (rerun with >=5 per side):", ", ".join(likely) or "none")
    print("Indistinguishable from baseline on measured metrics:", ", ".join(unclear) or "none")

def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("batch"); ap.add_argument("--baseline", default="velocity-off"); ap.add_argument("--json", default="")
    ap.add_argument("--recommend", action="store_true")
    a = ap.parse_args()
    state, data = collect(Path(a.batch))
    summ = {k: summarize(v) for k, v in data.items()}
    base = summ.get(a.baseline)
    names = [c["name"] for c in state.get("configs", [])] or sorted(summ)
    cols = ["config", "runs"] + [n for _, n, _ in METRICS] + [n for _, n in RES] + ["VRAM MiB", "startup s", "reload s", "menu FPS"]
    print("| " + " | ".join(cols) + " |"); print("|" + "---|" * len(cols))
    report = {"baseline": a.baseline, "configs": {}}
    for name in names:
        s = summ.get(name)
        if not s:
            fails = [r["status"] for r in state["runs"] if r["config"] == name]
            print(f"| {name} | 0 | " + " | ".join(["-"] * (len(cols) - 2)) + f" |  <- {', '.join(sorted(set(fails))) or 'not run'}")
            continue
        cells, flags = [name, str(s["runs"]) + ("" if s["runs"] >= 2 else " (too few)")], []
        s["comparisons"] = {}
        for key, label, sign in METRICS:
            v = s[key]; cell = "-" if v is None else f"{v:.1f}" if v < 100 else f"{v:.0f}"
            if base and name != a.baseline:
                result = compare(data[a.baseline], data[name], key)
                s["comparisons"][key] = result
                if result:
                    cell += " (" + format_change(result, base[key]) + ")"
                    s[key + "_change"] = 100 * result["difference"] / base[key] if base[key] else None
            cells.append(cell)
        for key, _ in RES:
            cells.append("-" if s[key] is None else f"{s[key]:.0f}")
        cells += ["-" if s["vram_game_mib"] is None else f"{s['vram_game_mib']:.0f}",
                  "-" if s["startup_ms"] is None else f"{s['startup_ms'] / 1000:.1f}",
                  "-" if s["reload_ms"] is None else f"{s['reload_ms'] / 1000:.1f}",
                  "-" if s["menu_fps"] is None else f"{s['menu_fps']:.0f}"]
        if base and name != a.baseline:
            avg, *lows = fps_effects(s)
            if avg > 0 and -1 in lows:
                flags.append("lows!")
        print("| " + " | ".join(cells) + " |" + (f"  <- {' '.join(flags)}" if flags else ""))
        report["configs"][name] = dict(s, flags=flags)
    print(FOOTNOTE)
    print("lows! means average FPS rose significantly while at least one low fell significantly.")
    world = str(state.get("world", ""))
    parts = world.replace("\\", "/").rstrip("/").split("/")
    # Only the runner's own normal-terrain templates (.../worlds/seed-<n>) count; any other world keeps the caveat.
    if not (len(parts) >= 2 and parts[-2] == "worlds" and re.fullmatch(r"seed-\d+", parts[-1])):
        print("World:", world or "unknown", "- if this is a superflat world, absolute FPS is higher than in real terrain"
              " and terrain/entity mods are under-tested.")
    else:
        print("World:", world.replace("\\", "/").split("/")[-1], "(normal fixed-seed terrain).")
    if a.recommend:
        recommend(report["configs"], a.baseline)
    if a.json: Path(a.json).write_text(json.dumps(report, indent=1))

if __name__ == "__main__":
    main()
