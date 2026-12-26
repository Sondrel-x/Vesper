import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from unittest.mock import patch

import analyze
import frozen
import matrix


def pilot(root, configs):
    for arm in configs:
        arm["hud"] = str(root / "hud.jar")
        arm["mod_jars"] = [str(root / "engine.jar")]
        for jar in [arm["hud"], *arm["mod_jars"]]:
            Path(jar).write_bytes(b"jar")
    matrix.snapshot_configs(configs, root)
    world = root / "world"
    world.mkdir(exist_ok=True)
    for cfg in configs:
        if cfg.get("requires_driver"):
            cfg["server_sha256"] = "a"*64
    return dict(world=str(world), identity=matrix.identity(None, world, configs))


class FrozenTests(unittest.TestCase):
    def test_pairs(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "pair.json"
            for renderer in frozen.RENDERERS:
                for scene in frozen.SCENES:
                    spec = frozen.pair(renderer, scene)
                    off, on = spec["configs"]
                    self.assertIs(spec["single_attempt"], True)
                    evidence = Path(folder) / "vesper-engine.json"
                    evidence.write_text(json.dumps({"finalReport": True, "modules": {"latencyprobe": {"state": "off"}}}))
                    self.assertEqual(matrix.check_modules(off, evidence), [])
                    self.assertEqual(off["props"], {**on["props"], "vesper.engine": "off"})
                    self.assertFalse(matrix.toggled_modules(on))
                    self.assertEqual(off["setup_file"], on["setup_file"])
                    self.assertEqual(matrix.balanced_order([off, on], 2), [on, off])
                    path.write_text(json.dumps(spec))
                    subprocess.run([sys.executable, "-B", matrix.__file__, "--dry-run",
                                    "--configs", str(path), "--world", "offline"],
                                   check=True, stdout=subprocess.DEVNULL)

    def test_locked_plans(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            report = root / "runs" / "pilot" / "vesper-engine.json"
            report.parent.mkdir(parents=True)
            for renderer in frozen.RENDERERS:
                modules = dict.fromkeys(("videosettings", "lightscan", "entityvis"), {"state": "on"})
                if renderer == "sodium":
                    modules.update(dict.fromkeys(("entityglow", "regionscan", "renderstack"), {"state": "on"}))
                for key in modules.keys() & matrix.ENGAGED.keys():
                    modules[key] = dict(state="on", **{k: 1 for k in matrix.ENGAGED[key]})
                report.write_text(json.dumps(dict(finalReport=True, modules=modules,
                    environment=dict(profile=renderer), config=dict(overrides={"engine": "on"}, values={}))))
                for scene in frozen.SCENES:
                    configs = frozen.pair(renderer, scene)["configs"]
                    run = dict(config=configs[1]["name"], status="valid", out=str(report.parent),
                               javaVersion=matrix.PLAYER_JAVA)
                    (root / "state.json").write_text(json.dumps(dict(configs=configs, runs=[run], **pilot(root, configs))))
                    with self.assertRaises(ValueError):
                        frozen.pair(renderer, scene, report, "videosettings")
                    for omit in [None, *(modules.keys() - {"videosettings"})]:
                        spec = frozen.pair(renderer, scene, report, omit)
                        control, full = spec["configs"]
                        self.assertEqual(set(full["expect_on"]), set(modules) - {"videosettings"})
                        if omit:
                            self.assertEqual(set(control["expect_on"]), set(modules) - {omit, "videosettings"})
                        path = root / "pair.json"
                        path.write_text(json.dumps(spec))
                        result = subprocess.check_output([sys.executable, "-B", matrix.__file__,
                            "--dry-run", "--configs", str(path), "--world", "offline"], text=True)
                        self.assertIn("24 planned runs", result)
                        self.assertIn(matrix.PLAYER_JAVA, result)

    def test_evidence(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "runs" / "pilot" / "vesper-engine.json"
            path.parent.mkdir(parents=True)
            off, on = frozen.pair("sodium", "normal")["configs"]
            (Path(folder) / "state.json").write_text(json.dumps(dict(configs=[off, on], **pilot(Path(folder), [off, on]),
                runs=[dict(config=on["name"], status="valid", javaVersion=matrix.PLAYER_JAVA, out=str(path.parent))])))
            config = dict(overrides={"engine": "on"}, values={"new": "auto"})
            self.assertTrue(matrix.check_modules(on, path))

            def write(**states):
                path.write_text(json.dumps(dict(finalReport=True, environment=dict(profile="sodium"), config=config,
                                                modules={k: dict(state=v) for k, v in states.items()})))

            write()
            self.assertTrue(matrix.check_modules(off, path))
            write(new="off")
            self.assertTrue(matrix.check_modules(on, path))
            self.assertFalse(matrix.check_modules(off, path))
            write(new="on", other="on", dormant="off")
            state_path = Path(folder) / "state.json"
            state = json.loads(state_path.read_text())
            for version in ("25.0.1", None):
                state["runs"][0]["javaVersion"] = version
                state_path.write_text(json.dumps(state))
                with self.assertRaises(ValueError):
                    frozen.pair("sodium", "normal", path)
                checked, results = analyze.collect(Path(folder))
                self.assertFalse(results)
                self.assertEqual(checked["runs"][0]["status"], "invalid")
            state["runs"][0]["javaVersion"] = matrix.PLAYER_JAVA
            state_path.write_text(json.dumps(state))
            self.assertEqual(analyze.attempt_rows(state, {})[0]["javaVersion"], matrix.PLAYER_JAVA)
            for flag in (False, None, "true", 1):
                data = json.loads(path.read_text())
                data["finalReport"] = flag
                path.write_text(json.dumps(data))
                self.assertTrue(matrix.check_modules(on, path))
            write(new="on", other="on", dormant="off")
            with self.assertRaises(ValueError):
                frozen.pair("sodium", "fly", path)
            for key in ("overrides", "values"):
                original = config[key]
                config[key] = {**original, "new": "on"}
                write(new="on")
                with self.assertRaises(ValueError):
                    frozen.pair("sodium", "normal", path)
                config[key] = original
            write(new="on", other="on", dormant="off")
            self.assertTrue(matrix.check_modules(off, path))
            self.assertTrue(matrix.check_modules(on, path, path.stat().st_mtime + 10))
            with self.assertRaises(ValueError):
                frozen.pair("sodium", "normal", path, "dormant")
            reduced, full = frozen.pair("sodium", "normal", path, "new")["configs"]
            self.assertFalse(matrix.check_modules(full, path))
            self.assertTrue(matrix.check_modules(reduced, path))
            write(new="off", other="on")
            self.assertFalse(matrix.check_modules(reduced, path))
            self.assertTrue(matrix.check_modules(full, path))

    def test_launch_java(self):
        from types import SimpleNamespace
        args = SimpleNamespace(tag="test", validation_shot=False, world="", hud="", seconds=1)
        with tempfile.TemporaryDirectory() as folder, patch.dict(matrix.os.environ, {"VESPER_TEST_JAVA": "custom"}), \
                patch.object(matrix, "CACHE", Path(folder)), patch.object(matrix, "command", return_value=["mock"]), \
                patch.object(matrix.subprocess, "run") as run:
            for mode, version, expected in [("off", "", "failed (exit 1)"),
                    ("off", matrix.PLAYER_JAVA, "failed (exit 1)"), ("off", "25", "failed (Java)"),
                    (None, "25", "failed (exit 1)")]:
                banner = f"Game Java {version} (java)" if version else ""
                run.return_value = subprocess.CompletedProcess([], 1, banner, "")
                result = matrix.run_one(dict(name="test", frozen_mode=mode), 1, Path(folder), args, [])
                self.assertEqual(result["status"], expected)
                self.assertEqual(result["javaVersion"], version or "unknown")
                self.assertEqual(run.call_args.kwargs["env"].get("VESPER_TEST_JAVA"), None if mode else "custom")

    def test_control_reports(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "report.json"
            path.write_text(json.dumps(dict(finalReport=False, modules=dict(lightscan=dict(state="off")))))
            self.assertEqual(matrix.check_modules(dict(props={"vesper.engine.lightscan": "off"}), path), [])
            path.write_text(json.dumps(dict(finalReport=True, modules=dict(videosettings=dict(state="on")))))
            self.assertEqual(matrix.check_modules(frozen.pair("sodium", "normal")["configs"][0], path), [])

            off, on = frozen.pair("sodium", "normal")["configs"]
            locked = dict(on, frozen_mode="locked", expect_on=["lightscan"])
            for cfg in (off, on, locked):
                for reason in ("no settings screen built", "settings failed", "no settings screen built "):
                    modules = dict(videosettings=dict(state="off", reason=reason),
                                   lightscan=dict(state="off" if cfg == off else "on"))
                    path.write_text(json.dumps(dict(finalReport=True, modules=modules)))
                    self.assertEqual(bool(matrix.check_modules(cfg, path)), reason != "no settings screen built")

    def test_drift(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            configs = frozen.pair("sodium", "normal")["configs"]
            evidence = pilot(root, configs)
            world = Path(evidence["world"])
            for path in (root / "hud.jar", root / "engine.jar", world / "level.dat"):
                path.write_bytes(b"changed")
                self.assertNotEqual(evidence["identity"], matrix.identity(None, world, configs))
                path.write_bytes(b"jar")
            with patch("sys.argv", ["matrix", "--world", tmp, "--hud", str(root / "missing"), "--dry-run"]):
                with self.assertRaisesRegex(SystemExit, "Missing HUD"):
                    matrix.main()

    def test_discovery_drift(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            configs = frozen.pair("sodium", "normal")["configs"]
            evidence = pilot(root, configs)
            path = root / "runs" / "pilot" / "vesper-engine.json"
            path.parent.mkdir(parents=True)
            path.write_text(json.dumps(dict(finalReport=True, environment=dict(profile="sodium"),
                config=dict(overrides={"engine": "on"}, values={}),
                modules=dict(lightscan=dict(state="on"), videosettings=dict(
                    state="off", reason="no settings screen built")))))
            run = dict(config=configs[1]["name"], status="valid", out=str(path.parent),
                       javaVersion=matrix.PLAYER_JAVA)
            state = root / "state.json"
            state.write_text(json.dumps(dict(configs=configs, runs=[run], **evidence)))
            self.assertEqual(frozen.pair("sodium", "normal", path)["identity"], evidence["identity"])
            for target in (root / "world" / "level.dat", root / "hud.jar",
                           next((root / "jars").rglob("engine.jar"))):
                target.write_bytes(b"changed")
                with self.assertRaisesRegex(ValueError, "discovery HUD"):
                    frozen.pair("sodium", "normal", path)
                if target.name == "level.dat":
                    target.unlink()
                else:
                    target.write_bytes(b"jar")
            evidence["identity"]["sourceCommit"] = "0"*40
            state.write_text(json.dumps(dict(configs=configs, runs=[run], **evidence)))
            with self.assertRaisesRegex(ValueError, "discovery HUD"):
                frozen.pair("sodium", "normal", path)

    def test_native_stop(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            for code in ("0", "-1", "-2", "4294967295"):
                self.assertIsNone(matrix.native_failure(out, "exit code " + code))
            for code in ("3221225477", "-1073741819"):
                self.assertTrue(matrix.native_failure(out, "exit code " + code))
            (out / "hs_err_pid123.log").touch()
            self.assertTrue(matrix.native_failure(out, ""))
            spec = out / "spec.json"
            spec.write_text(json.dumps({"configs": [{"name": "a"}, {"name": "b"}]}))
            argv = ["matrix", "--configs", str(spec), "--world", str(matrix.HERE / "lineups"), "--batch", tmp,
                    "--gap", "0", "--hud", __file__, "--fresh-retries"]
            crash = dict(status="failed (native crash)", out=tmp)
            with patch("sys.argv", argv), patch.object(matrix, "keep_awake"), \
                    patch.object(matrix, "run_one", return_value=crash) as run:
                for _ in range(2):
                    with self.assertRaisesRegex(SystemExit, "native crash|Native crash"):
                        matrix.main()
                self.assertEqual(run.call_count, 1)
