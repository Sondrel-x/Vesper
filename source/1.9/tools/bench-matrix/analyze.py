#!/usr/bin/env python3
"""Report a matrix batch: medians per config, change against a baseline config, and warnings.

  py analyze.py <batch dir> [--baseline velocity-off] [--json out.json]

Per config (valid runs only): runs, median average FPS, 1% and 0.1% lows, p99 / p99.9 frame time, frame-time spread,
GC time, process CPU %, RAM, GPU %, VRAM used by the game, startup (JVM start -> title screen) when the engine reported
it, and the paused-menu FPS when the GUI self-test ran. Each change against the baseline is flagged:
  noise    |change| < 3% or the run-to-run spread of either side is larger than the change
  lows!    average FPS improves but the 1% or 0.1% lows get worse by more than 3% (smoothness regression)
Only measured values are printed. Configs with fewer than 2 valid runs are marked as such.
"""
import argparse, csv, io, json, statistics as st, sys
from pathlib import Path

METRICS = [("average_fps", "avg FPS", +1), ("low_1_percent", "1% low", +1), ("low_0_1_percent", "0.1% low", +1),
           ("p99_ms", "p99 ms", -1), ("p999_ms", "p99.9 ms", -1), ("frame_time_spread_ms", "spread ms", -1),
           ("gc_ms", "GC ms", -1)]
RES = [("cpu_pct", "CPU %"), ("ram_ws_mib", "RAM MiB"), ("gpu_pct", "GPU %")]

def num(v):
    try: return float(v)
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
            for line in text:
                if line.startswith("time,"): continue
                c["rows"].append(dict(zip(header, next(csv.reader(io.StringIO(line))))))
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

def pct(a, b):
    return (b / a - 1) * 100 if a and b is not None else None

def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("batch"); ap.add_argument("--baseline", default="velocity-off"); ap.add_argument("--json", default="")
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
        for key, label, sign in METRICS:
            v = s[key]; cell = "-" if v is None else f"{v:.1f}" if v < 100 else f"{v:.0f}"
            if base and name != a.baseline and v is not None and base.get(key):
                d = pct(base[key], v); noisy = abs(d) < 3 or any((x or 0) > abs(d) for x in (s[key + "_spread"], base[key + "_spread"]))
                cell += f" ({d:+.0f}%{' ~' if noisy else ''})"
                s[key + "_change"] = d; s[key + "_noise"] = noisy
            cells.append(cell)
        for key, _ in RES:
            cells.append("-" if s[key] is None else f"{s[key]:.0f}")
        cells += ["-" if s["vram_game_mib"] is None else f"{s['vram_game_mib']:.0f}",
                  "-" if s["startup_ms"] is None else f"{s['startup_ms'] / 1000:.1f}",
                  "-" if s["reload_ms"] is None else f"{s['reload_ms'] / 1000:.1f}",
                  "-" if s["menu_fps"] is None else f"{s['menu_fps']:.0f}"]
        if base and name != a.baseline:
            if (s.get("average_fps_change") or 0) > 3 and any((s.get(k + "_change") or 0) < -3 for k in ("low_1_percent", "low_0_1_percent")):
                flags.append("lows!")
        print("| " + " | ".join(cells) + " |" + (f"  <- {' '.join(flags)}" if flags else ""))
        report["configs"][name] = dict(s, flags=flags)
    print("\n~ = within noise (under 3% or smaller than the run-to-run spread). lows! = average up but 1%/0.1% lows down."
          "\nSuperflat test worlds: absolute FPS is higher than in real terrain; compare configs, not worlds.")
    if a.json: Path(a.json).write_text(json.dumps(report, indent=1))

if __name__ == "__main__":
    main()
