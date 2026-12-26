#!/usr/bin/env python3
"""Report a matrix batch: medians per config, change against a baseline config, and warnings.

  py analyze.py <batch dir> [--baseline <config>] [--json out.json] [--rows rows.csv]

Per config (valid runs only): runs, median average FPS, 1% and 0.1% lows, p99 / p99.9 frame time, frame-time spread,
GC time, process CPU %, RAM, GPU %, VRAM used by the game, startup (JVM start -> title screen) when the engine reported
it, the paused-menu FPS when the GUI self-test ran, and which engine modules engaged (from each run's archived
vesper-engine.json). Use --recommend to compare measured FPS and lows.

Baselines: each config is compared with its own baseline: the config's declared "baseline", else its off twin (the
last "-on" token in the name replaced by "-off": far-fly-on -> far-fly-off). --baseline X compares every config with X
instead (only when X has valid runs; otherwise a warning and the per-config pairing). Off configs are baselines.

Also writes <batch>/rows.csv (one line per attempt, every status, with an engaged_modules column) and
<batch>/report.json unless --rows / --json name other files. With --alternate-baseline, each
declared alternate_baseline takes precedence and defaults become rows-alternate.csv and report-alternate.json.
"""
import re
import itertools, math, random
import argparse, csv, json, statistics as st, sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from matrix import PLAYER_JAVA, check_modules, load_state, valid_traversal, profile_errors, engine_summary, engaged_label, unsafe_player  # one definition of "engaged" for the matrix and the report

METRICS = [("average_fps", "avg FPS", +1), ("low_1_percent", "1% low", +1), ("low_0_1_percent", "0.1% low", +1),
           ("p99_ms", "p99 ms", -1), ("p999_ms", "p99.9 ms", -1), ("frame_time_spread_ms", "spread ms", -1),
           ("gc_count", "GC count", -1), ("gc_ms", "GC ms", -1), ("median_fps", "median FPS", +1)]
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

def run_metrics(d):
    """Median of each METRICS key over one run's benchmark rows (None when the run wrote no usable row)."""
    rows = d / "benchmark-rows.csv"
    if not rows.exists(): return None
    text = rows.read_text(encoding="utf-8").strip().splitlines()
    # benchmark-rows.csv holds data rows only; the header lives in the setup's vesper-benchmarks.csv.
    header = header_for(text)
    rows = [dict(zip(header, row)) for row in csv.reader(text) if row and row[0] != "time"]
    # The independent sampling unit is a run, even with multiple benchmark rows.
    run = {k: med([num(row.get(k)) for row in rows]) for k, _, _ in METRICS}
    return run if run["average_fps"] is not None else None

def read_json(p):
    try: return json.loads(p.read_text(encoding="utf-8"))
    except (OSError, ValueError): return None

def run_engine(r):
    """Engine summary of one attempt: its archived vesper-engine.json, else what matrix.py recorded at run time."""
    if r.get("out") and (Path(r["out"]) / "vesper-engine.json").exists():
        return engine_summary(Path(r["out"]) / "vesper-engine.json")
    return r.get("engine") or {"report": False, "engaged": [], "refused": {}}

def validate_terrain(state):
    """Only new opt-in batches. Return newly invalidated slots for bounded retries."""
    if not state.get("real_terrain"): return []
    rejected = []
    props = {c["name"]: c.get("props", {}) for c in state.get("configs", [])}
    def reject(run, reason):
        run.update(status="invalid", reasons=[reason])
        rejected.append((run["config"], run.get("round")))

    groups = {}
    for r in state["runs"]:
        if r["status"] != "valid" or not r.get("out"): continue
        if "measurements" not in r:
            d = Path(r["out"])
            m = run_metrics(d) or {}
            report = read_json(d / "vesper-engine.json") or {}
            modules = report.get("modules") if isinstance(report, dict) else None
            for module in modules.values() if isinstance(modules, dict) else ():
                if not isinstance(module, dict) or module.get("state") != "on": continue
                if num(module.get("sectionsAdmitted")) is not None:
                    m["sectionsAdmitted"] = num(module["sectionsAdmitted"])
            settings = props.get(r["config"], {})
            if settings.get("vesper.bench.path") == "fly":
                # HUD checks the client chunk two chunks ahead before advancing.
                # Distance includes warmup, held time only covers measurement.
                try:
                    logfile = d / "local-run.log"
                    if not logfile.exists(): logfile = Path(r["dir"]) / "local-run.log"
                    log = logfile.read_text(encoding="utf-8", errors="replace")
                except (OSError, KeyError, TypeError):
                    log = ""
                match = re.search(r"Vesper benchmark fly: (\d+) blocks, waited (\d+\.\d+) s for terrain", log)
                if match:
                    m.update(fly_blocks=int(match[1]), terrain_wait_s=float(match[2]))
                length = float(settings.get("vesper.bench.length", 45))
                speed = float(settings.get("vesper.bench.flySpeed", 16))
                if not match or m["fly_blocks"] < .9 * speed * max(0, length - m["terrain_wait_s"]):
                    reject(r, "missing flight summary or distance inconsistent with moving time")
            r["measurements"] = m
        if r["status"] == "valid":
            groups.setdefault(r["config"], []).append(r)
    for name, runs in groups.items():
        # A low section count is independent evidence of missing work.
        sections = [(r, r["measurements"].get("sectionsAdmitted")) for r in runs]
        sections = [(r, v) for r, v in sections if v is not None]
        centers = state.setdefault("terrain_centers", {}).setdefault(name, {})
        if len(sections) >= 3:
            centers.setdefault("sectionsAdmitted", med([v for _, v in sections[:3]]))
        for r, v in sections:
            if v < .5 * centers.get("sectionsAdmitted", 0):
                reject(r, f"possible terrain streaming failure: sectionsAdmitted {v:g}")
        # FPS is an outcome. Flag both tails without censoring the comparison.
        values = []
        for r in runs:
            m = r["measurements"]
            m.pop("fps_outlier", None)
            if r["status"] == "valid" and m.get("average_fps") is not None:
                values.append(m["average_fps"])
        if len(values) >= 3:
            center = med(values)
            for r in runs:
                m = r["measurements"]
                fps = m.get("average_fps")
                if r["status"] == "valid" and fps is not None and abs(fps - center) > .5 * center:
                    m["fps_outlier"] = "high" if fps > center else "low"
    return rejected

def collect(batch):
    state = load_state(batch)
    if any(c.get("frozen_mode") for c in state.get("configs", [])):
        configs = {c["name"]: c for c in state["configs"]}
        for r in state["runs"]:
            if r["status"] == "valid":
                problems = check_modules(configs[r["config"]], Path(r["out"]) / "vesper-engine.json")
                if r.get("javaVersion") != PLAYER_JAVA:
                    problems.append("missing or mismatched player Java")
                if problems:
                    r.update(status="invalid", reasons=problems)
    validate_terrain(state)
    out = {}
    configs = {c["name"]: c for c in state.get("configs", [])}
    for r in state["runs"]:
        if r["status"] != "valid" or not r.get("out"): continue
        problems = profile_errors(configs.get(r["config"], {}), Path(r["out"]))
        if problems:
            r.update(status="invalid", reasons=problems)
            continue
        if unsafe_player(r["out"]):
            r["status"] = "invalid"
            continue
        d = Path(r["out"]); c = out.setdefault(r["config"], {"rows": [], "res": [], "startup": [], "gui": [], "engine": []})
        run = run_metrics(d)
        if run is not None:
            c["rows"].append({k: run[k] for k, _, _ in METRICS})
        if (d / "resources.json").exists(): c["res"].append(json.loads((d / "resources.json").read_text()))
        if (d / "vesper-startup.json").exists():
            try: c["startup"].append(json.loads((d / "vesper-startup.json").read_text()))
            except ValueError: pass
        if (d / "vesper-render-gui.json").exists():
            try: c["gui"].append(json.loads((d / "vesper-render-gui.json").read_text()))
            except ValueError: pass
        c["engine"].append(run_engine(r))
    return state, out

ROW_COLS = ["config", "javaVersion", "round", "attempt", "status", "baseline", "average_fps", "low_1_percent", "low_0_1_percent",
            "median_fps", "p99_ms", "p999_ms", "frame_time_spread_ms", "startup_s", "ram_ws_mib", "vram_game_mib", "engine_report", "engaged_modules",
            "refused_modules", "gc_count", "gc_ms", "fly_blocks", "terrain_wait_s", "sectionsAdmitted", "fps_outlier", "reasons", "traversal_samples", "traversal_ms_per_frame"]

def attempt_rows(state, baselines):
    """One row per attempt (every status), so invalid and failed attempts stay visible next to the valid ones."""
    rows = []
    for r in state.get("runs", []):
        d = Path(r["out"]) if r.get("out") else None
        m = (run_metrics(d) if d else None) or {}
        m.update(r.get("measurements", {}))
        eng = run_engine(r)
        startup = startup_ms(read_json(d / "vesper-startup.json") or {}) if d else None
        res = (read_json(d / "resources.json") or {}) if d else {}
        scene = read_json(d / "benchmark-scene.json") if d and r.get("status") == "valid" else None
        if not valid_traversal(scene): scene = None
        def cell(v): return "" if v is None else (f"{v:.2f}" if isinstance(v, float) else str(v))
        rows.append({"javaVersion": r.get("javaVersion", "unknown"), "config": r.get("config", ""), "round": r.get("round", ""),
                     "attempt": d.name if d else "", "status": r.get("status", ""),
                     "baseline": baselines.get(r.get("config")) or "",
                     **{k: cell(m.get(k)) for k in ("average_fps", "low_1_percent", "low_0_1_percent", "median_fps",
                                                     "p99_ms", "p999_ms", "frame_time_spread_ms", "gc_ms", "gc_count",
                                                     "fly_blocks", "terrain_wait_s", "sectionsAdmitted", "fps_outlier")},
                     "startup_s": cell(startup / 1000 if startup is not None else None),
                     "ram_ws_mib": cell(num((res.get("ram_ws_mib") or {}).get("avg")) if isinstance(res.get("ram_ws_mib"), dict) else None),
                     "vram_game_mib": cell(num(res.get("vram_game_mib"))),
                     "engine_report": "yes" if eng.get("report") else "no",
                     "engaged_modules": engaged_label(eng),
                     "refused_modules": "; ".join(f"{k}: {v}" for k, v in sorted((eng.get("refused") or {}).items())),
                     "traversal_samples": scene["samples"] if scene else "",
                     "traversal_ms_per_frame": scene["totalNs"] / scene["frames"] / 1e6 if scene else "",
                     "reasons": "; ".join(r.get("reasons") or [])})
    return rows

def off_twin(name):
    """far-fly-on -> far-fly-off (last "on" token). None when the name has no "on" token."""
    toks = name.split("-")
    if "on" not in toks: return None
    i = len(toks) - 1 - toks[::-1].index("on"); toks[i] = "off"
    return "-".join(toks)

def baselines_for(names, cfgs, available, forced="", alternate=False):
    """{config: baseline name or None}. forced (when it has valid runs) wins; else the config's declared "baseline";
    else its off twin. A config is never its own baseline. Off configs (no "on" token, nothing declared) get None."""
    out = {}
    for name in names:
        cfg = cfgs.get(name) or {}
        if forced and forced in available:
            pick = forced
        else:
            pick = (cfg.get("alternate_baseline") if alternate else None) or cfg.get("baseline") or off_twin(name)
        out[name] = pick if pick and pick != name else None
    return out

def engine_cell(engines):
    """Engaged modules common to every valid run with a report, plus how many runs had a report."""
    have = [e for e in engines if e.get("report")]
    if not engines: return "-"
    if not have: return f"0/{len(engines)} reports"
    common = set(have[0].get("engaged") or [])
    for e in have[1:]: common &= set(e.get("engaged") or [])
    return f"{len(have)}/{len(engines)}: " + ("+".join(sorted(common)) or "none")

def engine_summary_of(engines):
    counts = {}
    for e in engines:
        for m in e.get("engaged") or []: counts[m] = counts.get(m, 0) + 1
    return {"runs": len(engines), "reports": sum(1 for e in engines if e.get("report")),
            "engaged_runs": dict(sorted(counts.items()))}

HEADER = ("time,average_fps,low_1_percent,low_0_1_percent,frames,tuning,preset,frame_time_spread_ms,median_fps,p99_ms,"
          "p999_ms,gc_count,gc_ms,heap_avg_mb,heap_max_mb,label,path,render_flags,sodium").split(",")
def header_for(lines):
    for l in lines:
        if l.startswith("time,"): return l.split(",")
    return HEADER

def startup_ms(doc):
    """JVM start -> first screen after loading (title screen), from StartupTimer's vesper-startup.json."""
    return num(((doc.get("latest") or {}).get("milestonesMs") or {}).get("firstScreen"))

def per_run_startup(c):
    return {"rows": [{"startup_ms": v} for v in (startup_ms(d) for d in c["startup"]) if v is not None]}

def per_run_ram(c):
    return {"rows": [{"ram_ws_mib": v} for v in (num((r.get("ram_ws_mib") or {}).get("avg")) for r in c["res"]
                                                    if isinstance(r.get("ram_ws_mib"), dict)) if v is not None]}

def per_run_vram(c):
    return {"rows": [{"vram_game_mib": num(r.get("vram_game_mib"))} for r in c["res"]]}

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
    """Ranks only configs that share a baseline: per-config pairing mixes workloads (far-fly vs a stationary scene),
    so absolute FPS across different baselines says nothing about which alternative is faster."""
    eligible, tradeoffs, unclear, likely = {}, [], [], []
    for name, s in configs.items():
        if name == baseline or s["runs"] < 2 or not s.get("baseline"):
            continue
        results = s["comparisons"]
        if any(not results.get(k) or min(results[k]["n"]) < 2 for k, _, _ in METRICS[:3]):
            continue
        avg, *lows = fps_effects(s)
        if -1 not in lows:
            eligible.setdefault(s["baseline"], []).append((s["average_fps"], name))
        elif avg > 0:
            tradeoffs.append(name)
        if not any(map(direction, results.values())):
            a = results.get("average_fps")
            # Too few runs for any p < 0.05, but every bootstrap resample points the same way: report the direction.
            if a and (a["ci"][0] > 0 or a["ci"][1] < 0):
                likely.append(f"{name} ({(a['ratio'] - 1) * 100:+.0f}% avg, n={min(a['n'])})")
            else:
                unclear.append(name)
    if not eligible:
        print("Fastest alternative without a significant drop in lows: none")
    for bname in sorted(eligible):
        group = eligible[bname]
        best = max(v for v, _ in group)
        fastest = ", ".join(name for v, name in group if v == best) + f" ({best:g} FPS)"
        print(f"Fastest alternative to {bname} without a significant drop in lows:", fastest)
    print("Raises average, hurts consistency:", ", ".join(tradeoffs) or "none")
    print("Clear direction in the average, too few runs to confirm (rerun with >=5 per side):", ", ".join(likely) or "none")
    print("Indistinguishable from baseline on measured metrics:", ", ".join(unclear) or "none")

def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("batch")
    pairing = ap.add_mutually_exclusive_group()
    pairing.add_argument("--alternate-baseline", action="store_true", help="prefer each config's alternate_baseline when declared")
    pairing.add_argument("--baseline", default="", help="compare every config with this one (default: per-config pairing)")
    ap.add_argument("--json", default="", help="report file (default <batch>/report.json)")
    ap.add_argument("--rows", default="", help="per-attempt CSV (default <batch>/rows.csv)")
    ap.add_argument("--recommend", action="store_true")
    a = ap.parse_args()
    batch = Path(a.batch)
    if a.recommend and any(c.get("frozen_mode") for c in load_state(batch).get("configs", [])):
        ap.error("Frozen batches require paired.py")
    state, data = collect(batch)
    summ = {k: summarize(v) for k, v in data.items()}
    names = [c["name"] for c in state.get("configs", [])] or sorted(summ)
    cfgs = {c["name"]: c for c in state.get("configs", [])}
    if a.baseline and a.baseline not in summ:
        print(f"Baseline '{a.baseline}' has no valid runs in this batch: comparing each config with its own baseline.")
    baselines = baselines_for(names, cfgs, summ, a.baseline, a.alternate_baseline)
    cols = (["config", "runs", "baseline"] + [n for _, n, _ in METRICS] + [n for _, n in RES]
            + ["VRAM MiB (GPU-wide peak minus idle)", "startup s", "reload s", "menu FPS", "engaged (reports/runs: common modules)"])
    print("| " + " | ".join(cols) + " |"); print("|" + "---|" * len(cols))
    forced = a.baseline if a.baseline in summ else ""
    report = {"baseline": forced or "per-config", "configs": {}}
    scopes = sorted({c["scope"] for c in cfgs.values() if c.get("scope")})
    if scopes:
        report["scope"] = ", ".join(scopes)
        print(report["scope"])
    for name in names:
        s = summ.get(name)
        if not s:
            fails = [r["status"] for r in state["runs"] if r["config"] == name]
            print(f"| {name} | 0 | " + " | ".join(["-"] * (len(cols) - 2)) + f" |  <- {', '.join(sorted(set(fails))) or 'not run'}")
            continue
        bname = baselines.get(name)
        base = summ.get(bname) if bname else None
        bcell = "-" if not bname else bname if base else f"{bname} (no valid runs)"
        cells, flags = [name, str(s["runs"]) + ("" if s["runs"] >= 2 else " (too few)"), bcell], []
        s["comparisons"] = {}
        s["baseline"] = bname if base else None
        if bname and not base: flags.append(f"baseline {bname} missing")
        s["engine"] = engine_summary_of(data[name]["engine"])
        for key, label, sign in METRICS:
            v = s[key]; cell = "-" if v is None else f"{v:.1f}" if v < 100 else f"{v:.0f}"
            if base:
                result = compare(data[bname], data[name], key)
                s["comparisons"][key] = result
                if result:
                    cell += " (" + format_change(result, base[key]) + ")"
                    s[key + "_change"] = 100 * result["difference"] / base[key] if base[key] else None
            cells.append(cell)
        if base:  # startup and RAM per run (the Vulkan question), same CI / permutation test as the frame metrics
            for key, values in (("startup_ms", per_run_startup), ("ram_ws_mib", per_run_ram),
                                ("vram_game_mib", per_run_vram)):
                result = compare(values(data[bname]), values(data[name]), key)
                s["comparisons"][key] = result
                if result and base.get(key): s[key + "_change"] = 100 * result["difference"] / base[key]
        for key, _ in RES:
            cells.append("-" if s[key] is None else f"{s[key]:.0f}")
        cells += ["-" if s["vram_game_mib"] is None else f"{s['vram_game_mib']:.0f}"
                  + (f" ({format_change(s['comparisons']['vram_game_mib'], base['vram_game_mib'])})"
                     if base and s["comparisons"].get("vram_game_mib") else ""),
                  "-" if s["startup_ms"] is None else f"{s['startup_ms'] / 1000:.1f}"
                  + (f" ({format_change(s['comparisons'].get('startup_ms'), base['startup_ms'])})"
                     if base and s["comparisons"].get("startup_ms") else ""),
                  "-" if s["reload_ms"] is None else f"{s['reload_ms'] / 1000:.1f}",
                  "-" if s["menu_fps"] is None else f"{s['menu_fps']:.0f}",
                  engine_cell(data[name]["engine"])]
        if base:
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
        recommend(report["configs"], forced)
    rows = attempt_rows(state, {n: (report["configs"].get(n) or {}).get("baseline") or baselines.get(n) for n in
                                set(names) | {r.get("config") for r in state.get("runs", [])}})
    suffix = "-alternate" if a.alternate_baseline else ""
    with open(a.rows or batch / f"rows{suffix}.csv", "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=ROW_COLS); w.writeheader(); w.writerows(rows)
    Path(a.json or batch / f"report{suffix}.json").write_text(json.dumps(report, indent=1))
    if not any(c["rows"] for c in data.values()):
        sys.exit("No valid benchmark rows in batch.")

if __name__ == "__main__":
    main()
