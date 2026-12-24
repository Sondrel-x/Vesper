"""Emit one frozen matrix pair to stdout. No launch path."""
import argparse
import json
import re
from pathlib import Path

import matrix

SCENES = ("normal", "fly", "combat-hud", "multiplayer", "far")
RENDERERS = ("sodium", "vulkanmod")


def pair(renderer, scene, report=None, omit=None):
    templates = json.loads(Path(__file__).with_name("configs.json").read_text())["configs"]
    name = f"{scene}-{renderer}"
    base = next(c for c in templates if c["name"] == name)
    base.pop("baseline", None)
    if renderer == "vulkanmod":
        base["setup_file"] = "lineups/vulkan-only.json"
    props = {k: v for k, v in base["props"].items() if not k.startswith("vesper.engine")}
    on = dict(base, name=name+"-on", props={**props, "vesper.engine": "on"},
              frozen_mode="discover")
    control = dict(base, name=name+"-off", props={**props, "vesper.engine": "off"},
                   frozen_mode="off")
    if report:
        data = json.loads(Path(report).read_text(encoding="utf8"))
        if data["environment"]["profile"] != renderer or matrix.check_modules(on, Path(report)):
            raise ValueError("need a valid matching engine-on report")
        active = matrix.engine_summary(report)["engaged"]
        on.update(frozen_mode="locked", expect_on=active)
        if omit is not None:
            if omit not in active or not re.fullmatch("[a-zA-Z0-9_-]+", omit):
                raise ValueError("only an active default may be removed")
            control = dict(on, name=name+"-without-"+omit,
                           props={**on["props"], "vesper.engine."+omit: "off"},
                           expect_on=[m for m in active if m != omit])
    elif omit is not None:
        raise ValueError("ablation requires a default report")
    on["baseline"] = control["name"]
    return {"real_terrain": True, "rounds": 12 if report else 1, "configs": [control, on]}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("renderer", choices=RENDERERS)
    parser.add_argument("scene", choices=SCENES)
    parser.add_argument("--report", type=Path)
    parser.add_argument("--omit")
    args = parser.parse_args()
    print(json.dumps(pair(**vars(args)), indent=2))
