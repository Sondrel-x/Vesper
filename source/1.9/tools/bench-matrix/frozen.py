"""Emit one frozen matrix pair to stdout. No launch path."""
import argparse
import json
import re
from pathlib import Path

import matrix

SCENES = ("normal", "fly", "combat-hud", "multiplayer", "far")
# Enable the third setup only after real starts, functional clearance and frozen templates.
SETUPS = {
    "sodium": ("Sodium + Vesper engine (OpenGL)", True),
    "vulkanmod": ("VulkanMod + Vesper engine (Vulkan)", True),
    "vesper-vulkan": ("Sodium + Lithium + Vesper engine (Vulkan)", False),
}
RENDERERS = tuple(key for key, (_, active) in SETUPS.items() if active)


def pair(renderer, scene, report=None, omit=None):
    templates = json.loads(Path(__file__).with_name("configs.json").read_text())["configs"]
    name = f"{scene}-{renderer}"
    base = next(c for c in templates if c["name"] == name)
    base["javaVersion"] = matrix.PLAYER_JAVA
    base.pop("hud")
    base.pop("mod_jars")
    base.pop("baseline", None)
    base.pop("expect_on", None)
    if renderer == "vulkanmod":
        base["setup_file"] = "lineups/vulkan-only.json"
    props = {k: v for k, v in base["props"].items() if not k.startswith("vesper.engine")}
    on = dict(base, name=name+"-on", props={**props, "vesper.engine": "on"},
              frozen_mode="discover")
    control = dict(base, name=name+"-off", props={**props, "vesper.engine": "off"},
                   frozen_mode="off")
    if report:
        report = Path(report).resolve()
        data = json.loads(report.read_text(encoding="utf8"))
        config = data.get("config", {})
        if (config.get("overrides") != {"engine": "on"} or "error" in config
                or not isinstance(config.get("values"), dict)
                or any(v != "auto" for v in config["values"].values())
                or data["environment"]["profile"] != renderer or matrix.check_modules(on, report)):
            raise ValueError("need a valid matching engine-on report")
        state = report.parent.parent.parent / "state.json"
        if report.name != "vesper-engine.json" or not state.is_file():
            raise ValueError("need the original discovery batch and state.json")
        batch = json.loads(state.read_text(encoding="utf8"))
        if not any(c["name"] == on["name"] and c.get("scenario") == scene
                   and c.get("frozen_mode") == "discover" for c in batch["configs"]) or not any(
                r["config"] == on["name"] and r["status"] == "valid"
                and r.get("javaVersion") == matrix.PLAYER_JAVA
                and Path(r["out"]).resolve() == report.parent for r in batch["runs"]):
            raise ValueError("report must belong to a valid discovery run for this scene")
        if any(c.get("hud") or c.get("mod_jars") for c in batch["configs"]):
            raise ValueError("split discovery jars")
        snapshots = matrix.snapshot_configs(batch["configs"], state.parent, verify_only=True)
        if not batch.get("identity") or any(batch["identity"] != matrix.identity(
                state.parent / "hud.jar", batch["world"], arms) for arms in (batch["configs"], snapshots)):
            raise ValueError("discovery HUD, source commit or world changed")
        active = [m for m in matrix.engine_summary(report)["engaged"] if m != "videosettings"]
        idle = sorted(matrix.DEFAULTS[renderer] - set(active))
        if idle:
            import sys
            print(f"{renderer}/{scene}: no work for {idle}", file=sys.stderr)
        on.update(frozen_mode="locked", expect_on=active, no_work=idle)
        if omit is not None:
            if omit == "videosettings" or omit not in active or not re.fullmatch("[a-zA-Z0-9_-]+", omit):
                raise ValueError("only an active default may be removed")
            control = dict(on, name=name+"-without-"+omit,
                           props={**on["props"], "vesper.engine."+omit: "off"},
                           expect_on=[m for m in active if m != omit])
    elif omit is not None:
        raise ValueError("ablation requires a default report")
    on["baseline"] = control["name"]
    return {**({"identity": batch["identity"]} if report else {}), "real_terrain": True, "single_attempt": True,
            "rounds": 12 if report else 1, "configs": [control, on]}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("renderer", choices=RENDERERS)
    parser.add_argument("scene", choices=SCENES)
    parser.add_argument("--report", type=Path)
    parser.add_argument("--omit")
    args = parser.parse_args()
    print(json.dumps(pair(**vars(args)), indent=2))
