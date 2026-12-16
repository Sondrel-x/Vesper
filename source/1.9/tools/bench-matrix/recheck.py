#!/usr/bin/env python3
"""Mark runs of an existing batch that were disturbed by other work on the PC, so a resumed matrix.py reruns them.

  py recheck.py <batch dir> [--dry-run]

Uses each run's resources.json (sampler.py). Runs sampled before the background check existed have no verdict and are
left as they are: check their spread in analyze.py instead. The original status is kept in "was".
"""
import json, sys
from pathlib import Path

def main():
    batch = Path(sys.argv[1]); dry = "--dry-run" in sys.argv
    state = json.loads((batch / "state.json").read_text(encoding="utf-8"))
    changed = unknown = 0
    for r in state["runs"]:
        if r.get("status") != "valid" or not r.get("out"): continue
        out = Path(r["out"]) if Path(r["out"]).is_absolute() else batch.parent / r["out"]
        try: bg = json.loads((out / "resources.json").read_text()).get("background")
        except (OSError, ValueError): bg = None
        if not bg or bg.get("disturbed") is None: unknown += 1; continue
        if bg["disturbed"]:
            print(f"{r['config']} r{r['round']}: disturbed - {'; '.join(bg['reasons'])}")
            if not dry: r.update(was="valid", status="disturbed", reasons=bg["reasons"]); changed += 1
    if not dry and changed: (batch / "state.json").write_text(json.dumps(state, indent=1), encoding="utf-8")
    print(f"{changed} run(s) marked disturbed; {unknown} valid run(s) have no background data.")

if __name__ == "__main__":
    main()
