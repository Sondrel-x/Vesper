"""Engine module checks in matrix.py: an "on" arm must not pass with the engine disabled, a broken hook, or a stale report,
and every shipped engine config must declare what each forced-on module is expected to do."""
import json, os, tempfile, time, unittest
from pathlib import Path
import matrix

HERE = Path(__file__).resolve().parent
IDS = ["regionscan", "cullreuse", "taskbudget", "lightscan", "lightbudget", "farbudget", "entityvis", "renderstack",
       "frameclock", "entityglow"]

def on_cfg(**extra):
    cfg = {"name": "x-on", "props": {f"vesper.engine.{m}": "on" for m in IDS},
           "expect_on": ["taskbudget", "renderstack"],
           "allow_off": {m: "" for m in IDS if m not in ("taskbudget", "renderstack")}}
    cfg["allow_off"]["lightbudget"] = "requires ScalableLux"
    cfg.update(extra); return cfg

def report(states, **counters):
    mods = {m: {"state": s[0], "reason": s[1]} for m, s in states.items()}
    for m, c in counters.items(): mods[m].update(c)
    d = Path(tempfile.mkdtemp()); p = d / "vesper-engine.json"
    p.write_text(json.dumps({"modules": mods})); return p

def all_on():
    s = {m: ("on", "explicit on") for m in IDS}
    s["lightbudget"] = ("off", "requires ScalableLux")
    return s

class Checks(unittest.TestCase):
    def test_engaged_on_arm_passes(self):
        p = report(all_on(), renderstack={"fastPushes": 5, "threadSwitches": 0})
        self.assertEqual(matrix.check_modules(on_cfg(), p, time.time() - 60), [])
    def test_disabled_engine_fails(self):
        p = report({m: ("off", "engine disabled") for m in IDS})
        problems = matrix.check_modules(on_cfg(), p)
        self.assertTrue(any("taskbudget: expected on" in x for x in problems))
        self.assertTrue(any("hook broken: engine disabled" in x for x in problems))
    def test_unavailable_hook_fails_even_when_allowed_off(self):
        s = all_on(); s["cullreuse"] = ("off", "culler hook unavailable: java.lang.NoSuchFieldException")
        p = report(s, renderstack={"fastPushes": 1})
        self.assertTrue(any(x.startswith("cullreuse: hook broken") for x in matrix.check_modules(on_cfg(), p)))
    def test_wrong_refusal_reason_fails(self):
        s = all_on(); s["lightbudget"] = ("off", "awaiting light")
        p = report(s, renderstack={"fastPushes": 1})
        self.assertTrue(any("lightbudget: expected to refuse" in x for x in matrix.check_modules(on_cfg(), p)))
    def test_on_without_counters_fails(self):
        p = report(all_on(), renderstack={"fastPushes": 0, "threadSwitches": 0})
        self.assertTrue(any("renderstack: reports on but its hook never ran" in x for x in matrix.check_modules(on_cfg(), p)))
    def test_untoggled_module_must_be_off(self):
        cfg = {"name": "sub", "props": {"vesper.engine.taskbudget": "on"}, "expect_on": ["taskbudget"]}
        p = report({"taskbudget": ("on", "explicit on"), "frameclock": ("on", "auto")})
        self.assertTrue(any("frameclock: not toggled" in x for x in matrix.check_modules(cfg, p)))
    def test_stale_report_rejected(self):
        p = report(all_on(), renderstack={"fastPushes": 1})
        old = time.time() - 3600; os.utime(p, (old, old))
        self.assertIn("predates", matrix.check_modules(on_cfg(), p, time.time() - 60)[0])
    def test_missing_report_rejected(self):
        self.assertIn("no engine report", matrix.check_modules(on_cfg(), Path(tempfile.mkdtemp()) / "vesper-engine.json")[0])

class Validation(unittest.TestCase):
    def test_undeclared_on_module(self):
        cfg = on_cfg(); del cfg["allow_off"]["cullreuse"]
        self.assertTrue(any("cullreuse: forced on" in x for x in matrix.validate_config(cfg)))
    def test_on_arm_without_expect_on(self):
        cfg = on_cfg(expect_on=[], allow_off={m: "" for m in IDS})
        self.assertTrue(any("a disabled engine would pass" in x for x in matrix.validate_config(cfg)))
    def test_off_arm_needs_nothing(self):
        self.assertEqual(matrix.validate_config({"name": "o", "props": {f"vesper.engine.{m}": "off" for m in IDS}}), [])
    def test_shipped_configs_are_valid(self):
        for name in ("configs-compatbench.json", "configs-engine-compat.json", "configs-farbudget.json", "configs-modulesab.json"):
            spec = json.loads((HERE / name).read_text(encoding="utf-8"))
            for cfg in matrix.apply_expectations(spec["configs"], spec.get("expectations", {})):
                self.assertEqual(matrix.validate_config(cfg), [], f"{name}: {cfg['name']}")
                if any(v == "on" for k, v in cfg.get("props", {}).items() if k.startswith("vesper.engine.")):
                    self.assertTrue(cfg.get("expect_on"), f"{name}: {cfg['name']} has no expect_on")
    def test_compatbench_toggles_all_ten(self):
        spec = json.loads((HERE / "configs-compatbench.json").read_text(encoding="utf-8"))
        for cfg in spec["configs"]:
            self.assertEqual(sorted(matrix.toggled_modules(cfg)), sorted(IDS), cfg["name"])

if __name__ == "__main__":
    unittest.main()
