#!/usr/bin/env python3
"""Leave-one-out ablation of a Vesper lineup: which groups or mods help, hurt, or do nothing.

  py ablate.py plan  --setup velocity --level group [--prop vesper.render=on] [--only a,b] > ablation-plan.json
  py ablate.py run   --setup velocity --level group --world <world> --rounds 3 [--batch <dir>]
  py ablate.py report <batch dir>

`plan` prints a matrix config file: "base" (the whole lineup) plus one config per removed group or mod. Removing
something also removes every mod that depends on it (otherwise the game cannot start); Fabric API, its language
adapters and pure libraries are never removed on their own. `run` plans and hands the configs to matrix.py.
`report` compares every config with "base" (medians over valid runs) and gives a verdict per removed item:

  costs FPS     removing it RAISES average FPS beyond noise (candidate to drop from the preset)
  helps         removing it LOWERS average FPS beyond noise (keep)
  hurts lows    removing it raises the 1% / 0.1% lows beyond noise even if the average does not move
  neutral       every change within noise: redundant or irrelevant in this scene (check it is not needed elsewhere)

Noise = under 3% or within the run-to-run spread. Superflat test worlds under-test terrain, entity and
chunk-loading mods: a neutral verdict there is not proof a mod is useless in real worlds.
"""
import re
import argparse, importlib.util, json, subprocess, sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
BASE = HERE.parent.parent
NEVER = {"fabric-api", "fabric-language-kotlin", "fzzy_config", "zconfig", "cloth-config", "placeholder-api",
         "yet_another_config_lib_v3", "forgeconfigapiport", "collective"}

def runner():
    spec = importlib.util.spec_from_file_location("run_local", BASE / "tools" / "local-game" / "run_local.py")
    mod = importlib.util.module_from_spec(spec); spec.loader.exec_module(mod)
    return mod

def catalog():
    rows = [r.split("\t") for r in (BASE / "resources" / "catalog.tsv").read_text(encoding="utf-8").splitlines() if r.strip()]
    return {r[2]: {"group": r[0], "name": r[1], "id": r[2], "deps": [d for d in (r[6].split(",") if len(r) > 6 else []) if d]}
            for r in rows}

def resolve(spec, cat, fps_mods):
    groups, names = set(spec.get("groups", [])), set(spec.get("slugs", []))
    if spec.get("fps_defaults"): names |= set(fps_mods)
    picked = {i for i, m in cat.items() if m["group"] in groups or m["name"] in names or i in names}
    todo = list(picked)
    while todo:
        for d in cat.get(todo.pop(), {}).get("deps", []):
            if d in cat and d not in picked: picked.add(d); todo.append(d)
    return picked

def dependents(ids, picked, cat):
    """ids plus every picked mod that (transitively) depends on one of them."""
    out = set(ids); changed = True
    while changed:
        changed = False
        for i in picked - out:
            if any(d in out for d in cat[i]["deps"]): out.add(i); changed = True
    return out

def is_library(i, picked, cat):
    m = cat[i]
    return m["name"] in NEVER or m["group"] == "perf-dep" or (m["name"] == m["id"] and any(i in cat[o]["deps"] for o in picked))

def plan(a):
    rl = runner(); cat = catalog()
    spec = rl.SETUPS[a.setup]
    fps = rl.fps_mods() if spec.get("fps_defaults") else []
    picked = {i for i in resolve(spec, cat, fps) if cat[i]["name"] != "dynamic-fps"}  # always excluded from test runs
    props = dict(p.split("=", 1) for p in a.prop)
    configs = [{"name": "base", "setup": a.setup, "props": props, "note": f"whole {a.setup} lineup ({len(picked)} mods)"}]
    items = []
    if a.level == "group":
        for g in sorted({cat[i]["group"] for i in picked}):
            ids = {i for i in picked if cat[i]["group"] == g}
            if any(cat[i]["name"] == "fabric-api" for i in ids) or all(is_library(i, picked, cat) for i in ids):
                continue  # core holds Fabric API: ablate it per mod instead
            items.append((f"no-{g}", ids))
    else:
        for i in sorted(picked, key=lambda i: cat[i]["name"]):
            if not is_library(i, picked, cat) and cat[i]["name"] != "dynamic-fps": items.append((f"no-{cat[i]['name']}", {i}))
    want = set(a.only.split(",")) if a.only else None
    for name, ids in items:
        if want and name[3:] not in want and name not in want: continue
        gone = dependents(ids, picked, cat)
        configs.append({"name": name, "setup": a.setup, "props": props, "exclude": sorted(gone),
                        "note": "without " + ", ".join(sorted(cat[i]["name"] for i in gone))})
    return {"configs": configs, "ablation": {"setup": a.setup, "level": a.level}}

def report(batch):
    sys.path.insert(0, str(HERE)); import analyze
    state, data = analyze.collect(Path(batch))
    summ = {k: analyze.summarize(v) for k, v in data.items()}
    base = summ.get("base")
    if not base: sys.exit("no valid 'base' runs in this batch")
    notes = {c["name"]: c.get("note", "") for c in state.get("configs", [])}
    metrics = analyze.METRICS
    print(f"base: {base['runs']} runs")
    labels = ["removed", "runs"] + [label for _, label, _ in metrics] + ["verdict"]
    print("| " + " | ".join(labels) + " |")
    print("|" + "---|" * len(labels))
    for name in notes or data:
        if name == "base":
            continue
        s = summ.get(name)
        cells = [notes.get(name) or name, str(s["runs"] if s else 0)]
        if not s or not s["runs"]:
            statuses = {r["status"] for r in state["runs"] if r["config"] == name}
            cells.extend(["-"] * len(metrics))
            verdict = ", ".join(sorted(statuses - {"valid"})) or "no measurements"
        else:
            effects = []
            for key, _, sign in metrics:
                result = analyze.compare(data["base"], data[name], key)
                cells.append(analyze.format_change(result, base[key]))
                effects.append(sign * analyze.direction(result))
            # A benefit from removal means the removed item hurts performance.
            first = next((x for x in effects if x), 0)
            verdict = {1: "hurts", -1: "helps", 0: "no measurable effect"}[first]
            if not first:
                # Too few runs for p < 0.05, but the average's bootstrap CI excludes zero: report the direction.
                avg = analyze.compare(data["base"], data[name], "average_fps")
                if avg and (avg["ci"][0] > 0 or avg["ci"][1] < 0):
                    verdict = ("likely hurts" if avg["ci"][0] > 0 else "likely helps") + f" (CI excludes 0; needs >=5 runs to confirm)"
            if first and -first in effects:
                verdict += " (mixed effects)"
            if min(s["runs"], base["runs"]) < 2:
                verdict += " (too few runs)"
        print("| " + " | ".join(cells + [verdict]) + " |")
    print("Changes show removal vs base. Verdict describes the item, prioritizing the first significant column.")
    print(analyze.FOOTNOTE)
    world = str(state.get("world", ""))
    parts = world.replace("\\", "/").rstrip("/").split("/")
    # Only the runner's own normal-terrain templates (.../worlds/seed-<n>) count; any other world keeps the caveat.
    if not (len(parts) >= 2 and parts[-2] == "worlds" and re.fullmatch(r"seed-\d+", parts[-1])):
        print("World:", world or "unknown", "- if this is a superflat world, absolute FPS is higher than in real terrain"
              " and terrain/entity mods are under-tested.")
    else:
        print("World:", world.replace("\\", "/").split("/")[-1], "(normal fixed-seed terrain).")

def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("cmd", choices=["plan", "run", "report"]); ap.add_argument("batch", nargs="?")
    ap.add_argument("--setup", default="velocity"); ap.add_argument("--level", choices=["group", "mod"], default="group")
    ap.add_argument("--prop", action="append", default=[]); ap.add_argument("--only", default="")
    ap.add_argument("--world"); ap.add_argument("--rounds", type=int, default=3)
    a = ap.parse_args()
    if a.cmd == "report": return report(a.batch)
    cfg = plan(a)
    if a.cmd == "plan": print(json.dumps(cfg, indent=1)); return
    if not a.world: sys.exit("--world is required for run")
    out = Path(a.batch) if a.batch else None
    path = (out or HERE) / f"ablation-{a.setup}-{a.level}.json"
    from batch_paths import refuse_links
    refuse_links(out or path, inside=True)
    if out: out.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(cfg, indent=1))
    cmd = [sys.executable, str(HERE / "matrix.py"), "--configs", str(path), "--world", a.world, "--rounds", str(a.rounds), "--tag", "ab"]
    if out: cmd += ["--batch", str(out)]
    subprocess.run(cmd)

if __name__ == "__main__":
    main()
