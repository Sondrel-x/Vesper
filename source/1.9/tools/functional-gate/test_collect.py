"""py -m unittest test_collect   (starts no game and downloads nothing)"""
import contextlib
import hashlib
import io
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
from unittest import mock

import collect


class CollectTest(unittest.TestCase):
    def setUp(self):
        runtime = mock.patch.object(collect.run_local, "runtime", return_value=("java", "21.0.13.1", None))
        runtime.start()
        self.addCleanup(runtime.stop)
        self.plan = collect.load_plan()
        self.step = {s["name"]: s for s in collect.steps(self.plan)}

    def test_flags(self):
        flags = {n: collect.props(s, self.plan) for n, s in self.step.items() if not s.get("refusal")}
        self.assertEqual(len(flags), 10)
        for name, props in flags.items():
            self.assertEqual(props.get("vesper.gate.video") == "true", "videosettings" in self.step[name]["on"])
            if self.step[name].get("defaults"):
                self.assertFalse(any(k.startswith("vesper.engine") for k in props))
        for control in ("vanilla", "sodium", "vulkanmod"):
            self.assertEqual(self.step[control]["on"], ["videosettings"])
            self.assertNotIn("vesper.engine.videosettings", flags[control])
            self.assertEqual(flags[control]["vesper.engine"], "off")
        self.assertEqual(flags["standalone"]["vesper.engine.vesperterrain"], "on")
        self.assertEqual(flags["restart"]["vesper.engine.vesperterrain"], "on")
        self.assertEqual(flags["restart"]["vesper.gate.fail"], self.plan["restart"]["forceFailure"])
        self.assertEqual(flags["restart"]["vesper.gate.shots"], "")
        self.assertEqual([n for n, f in flags.items() if "vesper.gate.change" in f], ["standalone"])
        self.assertEqual([n for n, f in flags.items() if "vesper.preset" in f], ["boost-engine"])

    def test_repeat_preserves_crash_and_checks_identity(self):
        with self.sandbox() as tmp:
            hud, world = tmp / "hud.jar", collect.WORLDS / "seed"
            manifest = dict(java="21.0.13.1", worldPath=str(world.resolve()), hud=collect.sha256(hud), world="seed", partial=False, steps=list(self.step))
            (tmp / "manifest.json").write_text(json.dumps(manifest))
            (tmp / "vanilla").mkdir()
            (tmp / "vanilla/run.json").write_text('{"exitCode":3221225477}')
            (tmp / "sodium").mkdir()
            plan = dict(self.plan, selected=["vanilla"])
            for jar, source in [(hud, tmp / "other"), (hud, tmp / "seed"), (tmp / "manifest.json", world)]:
                with self.assertRaises(collect.Refused):
                    collect.repeat_manifest(tmp, plan, jar, source)
            with self.assertRaises(collect.Refused):
                collect.repeat_manifest(tmp, dict(plan, selected=["../"]), hud, world)
            kept = tmp / "sodium/run.json"
            for key in ("java", "hud", "world", "worldPath"):
                kept.write_text(json.dumps({**manifest, key: "25.0.5"}))
                with self.assertRaisesRegex(collect.Refused, "full run"):
                    collect.repeat_manifest(tmp, plan, hud, world)
            kept.write_text(json.dumps(manifest))
            (tmp / "manifest.json").write_text(json.dumps(dict(manifest, java="25.0.5")))
            with self.assertRaisesRegex(collect.Refused, "Java 25.*full run"):
                collect.repeat_manifest(tmp, plan, hud, world)
            (tmp / "manifest.json").write_text(json.dumps(manifest))
            old = collect.repeat_manifest(tmp, plan, hud, world)
            names = [s["name"] for s in collect.steps(plan)]
            collect.archive_steps(tmp, old, names, "native crash", "head")
            repeat = collect.read_json(tmp / "manifest.json", 0)["repeats"][0]
            self.assertEqual((repeat["steps"], repeat["reason"]), (["vanilla"], "native crash"))
            self.assertTrue((tmp / "sodium").is_dir())
            self.assertEqual(collect.read_json(tmp / repeat["archive"] / "vanilla/run.json", 0)["exitCode"], 3221225477)

    def test_pair_before_archive(self):
        with self.sandbox() as tmp:
            hud, world = tmp / "hud.jar", collect.WORLDS / "seed"
            manifest = dict(java="21.0.13.1", worldPath=str(world.resolve()), hud=collect.sha256(hud),
                            world="seed", partial=False, steps=list(self.step))
            (tmp / "manifest.json").write_text(json.dumps(manifest))
            (tmp / "standalone").mkdir()
            record = tmp / "standalone/run.json"
            pair = ["standalone", "restart"]
            def repeat(names):
                return collect.repeat_manifest(tmp, dict(self.plan, selected=names), hud, world)
            for names in (pair[:1], pair[1:], pair):
                with self.assertRaises(collect.Refused):
                    repeat(names)
            marker = collect.fresh_folder("gate-standalone") / collect.MARKER
            for token, saved in [("wrong", "a"*64), (marker.read_text(), None)]:
                record.write_text(json.dumps(dict(runId=token, savedSettings=saved, exitCode=0)))
                with self.assertRaises(collect.Refused):
                    repeat(pair)
            record.write_text(json.dumps(dict(runId=marker.read_text(), savedSettings="a"*64)))
            self.assertEqual(repeat(pair), manifest)
            self.assertFalse(list(tmp.glob("previous-*")))
            record.write_text(json.dumps(dict(runId=marker.read_text(), exitCode=None)))
            history = repeat(pair)
            collect.archive_steps(tmp, history, pair, "crash", "head")
            archived = tmp / history["repeats"][-1]["archive"]
            self.assertIsNone(json.loads((archived / "standalone/run.json").read_text())["exitCode"])

    def test_wrong_java_override(self):
        with mock.patch.dict(os.environ, VESPER_TEST_JAVA="custom-java"):
            collect.run_local.runtime.return_value = ("custom-java", "25.0.5", None)
            with self.assertRaisesRegex(collect.Refused, "Java 21"):
                collect.gate_java()

    def test_native_crash(self):
        with self.sandbox() as tmp:
            out = tmp / "out"
            out.mkdir()
            run = tmp / "gate-vanilla"

            def runner():
                (run / "logs").mkdir()
                (run / "logs/latest.log").write_text("old\n" + "line\n" * 200)
                (run / "hs_err_pid42.log").write_text("fatal")
                print("Status exited, exit code 3221225477 after 5 s")

            with mock.patch.object(collect.run_local, "main", runner):
                record = collect.play(self.step["vanilla"], self.plan, out, tmp, tmp, tmp)
            self.assertEqual((record["exitHex"], record["crashReports"]), ("0xC0000005", 1))
            self.assertFalse(record["booted"])
            self.assertEqual((out / "latest-tail.log").read_text(), "line\n" * 200)
            self.assertEqual((out / "crash-reports/hs_err_pid42.log").read_text(), "fatal")
            with mock.patch.object(subprocess, "run", return_value=mock.Mock(stdout="<Module>fault.dll</Module>")) as event:
                collect.crash_details(record, run, out, 0, 42)
                self.assertIn("-eq 42", event.call_args.args[0][-1])
                self.assertIn("fault.dll", (out / "application-error.xml").read_text())
            with mock.patch.object(subprocess, "run", side_effect=PermissionError("denied")):
                collect.crash_details(record, run, out, 0, 42)
            self.assertEqual(record["exitCode"], 3221225477)

    def test_no_benchmark(self):
        for step in self.step.values():
            if not step.get("refusal"):
                self.assertFalse([k for k in collect.props(step, self.plan) if k.startswith("vesper.bench.auto")])

    def test_setups(self):
        self.assertEqual(collect.folder(self.step["restart"]), "gate-standalone")
        setup, exclude = collect.spec(self.step["vulkanmod"])
        self.assertEqual(setup["name"], "gate-vulkanmod")
        self.assertIn("AANobbMI", exclude)

    def test_running_games(self):
        listing = ("10\tjavaw.exe\tjavaw -jar Vesper.jar\n11\tjava.exe\tjava net.fabricmc.loader.impl.launch.knot.KnotClient\n"
                   "12\tjavaw.exe\t\n13\tMinecraft.Windows.exe\tx\n")
        self.assertEqual(len(collect.games(listing)), 3)
        self.assertEqual(collect.games(""), [])

    def test_foreign_folder_is_kept(self):
        with tempfile.TemporaryDirectory() as tmp, mock.patch.object(collect, "LOCAL", Path(tmp)):
            (Path(tmp) / "gate-x").mkdir()
            (Path(tmp) / "gate-x" / "file").write_text("keep")
            with self.assertRaises(collect.Refused):
                collect.fresh_folder("gate-x")
            self.assertTrue((Path(tmp) / "gate-x" / "file").exists())
            made = collect.fresh_folder("gate-y")
            (made / "old").write_text("old")
            self.assertFalse((collect.fresh_folder("gate-y") / "old").exists())

    def test_cached_only(self):
        with tempfile.TemporaryDirectory() as tmp:
            jar = Path(tmp) / "a.jar"
            jar.write_bytes(b"a")
            missing = []
            get = collect.cached_only(missing)
            get("https://invalid.example/a.jar", jar, hashlib.sha512(b"a").hexdigest())
            self.assertEqual(missing, [])
            get("https://invalid.example/a.jar", jar, "0" * 128)
            get("https://invalid.example/b.jar", Path(tmp) / "b.jar")
            self.assertEqual(len(missing), 2)

    @contextlib.contextmanager
    def sandbox(self):
        """Own lock files and folders, and a ready --run whose preflight already passed."""
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            (tmp / "hud.jar").write_bytes(b"hud")
            argv = ["collect.py", "--run", "--out", str(tmp / "out"), "--hud", str(tmp / "hud.jar")]
            with mock.patch.multiple(collect.run_local, LOCK=tmp / ".run.lock", GPU_LOCK=tmp / ".gpu.lock"), \
                    mock.patch.multiple(collect, LOCAL=tmp, preflight=lambda *_: ([], tmp / "driver.jar", [])), \
                    mock.patch("sys.argv", argv), contextlib.redirect_stdout(io.StringIO()):
                yield tmp

    @unittest.skipUnless(os.name == "nt", "the runner lock is Windows only")
    def test_lock_covers_the_whole_collection(self):
        take, release = collect.run_local.take_lock, collect.run_local.release_lock
        with self.sandbox() as tmp:
            def collection(*_):
                collect.run_local.take_lock(1)       # what run_local does around each game: neither blocks nor releases
                collect.run_local.release_lock()
                with self.assertRaises(SystemExit):  # another collector
                    take(0)
                return []
            with mock.patch.object(collect, "collect", side_effect=collection) as collected:
                self.assertEqual(collect.main(), 0)
            collected.assert_called_once()
            self.assertIs(collect.run_local.take_lock, take)
            self.assertIs(collect.run_local.release_lock, release)
            self.assertFalse((tmp / ".run.lock").exists())
            take(0)                                  # free again
            release()

    @unittest.skipUnless(os.name == "nt", "the runner lock is Windows only")
    def test_lock_released_after_an_error(self):
        with self.sandbox():
            with self.assertRaises(ValueError), collect.exclusive(0):
                raise ValueError
            collect.run_local.take_lock(0)
            collect.run_local.release_lock()

    def test_busy_lock_leaves_folders_alone(self):
        with self.sandbox() as tmp:
            evidence = collect.fresh_folder("gate-vanilla") / "evidence"
            evidence.write_text("other run")
            with mock.patch.object(collect.run_local, "take_lock", side_effect=SystemExit("busy")), \
                    mock.patch.object(collect, "collect") as collected:
                self.assertEqual(collect.main(), 1)
            collected.assert_not_called()
            self.assertEqual(evidence.read_text(), "other run")
            self.assertFalse((tmp / "out").exists())

    def test_quiet_game_is_not_a_hang(self):
        """run_local must not close a healthy step because its log is silent while the driver takes its images."""
        seen = []

        def runner():
            seen.extend(collect.sys.argv)
            print("Status exited, exit code 0 after 70 s; no test instance left running")
        with self.sandbox() as tmp, mock.patch.object(collect.run_local, "main", runner):
            out = tmp / "evidence"
            out.mkdir()
            record = collect.play(self.step["vanilla"], self.plan, out, tmp / "world", tmp / "hud.jar", tmp / "driver.jar")
        self.assertEqual((record["runner"], record["exitCode"]), ("exited", 0))
        stop = seen[seen.index("--seconds") + 1]
        self.assertEqual(int(stop), self.plan["timeoutSeconds"] - collect.SHUTDOWN)
        self.assertGreaterEqual(int(seen[seen.index("--freeze") + 1]), int(stop))

    def test_restart_pictures(self):
        """The driver's background and three pictures around the failure reach the evidence, an old one of the same name
        does not."""
        pictures = self.plan["restart"]["pictures"]
        self.assertEqual(pictures, ["background", "before", "failed", "after"])
        driver = (collect.HERE / "driver" / "GateDriver.java").read_text(encoding="utf-8")
        for name in pictures:
            self.assertIn(f'capture(mc,"{name}")', driver)
        with self.sandbox() as tmp:
            shots = collect.fresh_folder("gate-standalone") / "screenshots"
            shots.mkdir()
            (tmp / "standalone").mkdir()
            (tmp / "standalone/run.json").write_text(json.dumps(dict(
                runId=(shots.parent / collect.MARKER).read_text(), savedSettings="a"*64)))
            (shots / "gate-after.png").write_bytes(b"old")
            os.utime(shots / "gate-after.png", (1, 1))

            def runner():
                for name in ("background", "before", "failed", "opaque"):
                    (shots / f"gate-{name}.png").write_bytes(b"new")
            out = tmp / "evidence"
            out.mkdir()
            with mock.patch.object(collect.run_local, "main", runner):
                collect.play(self.step["restart"], self.plan, out, tmp / "world", tmp / "hud.jar", tmp / "driver.jar")
            self.assertEqual({p.name for p in out.glob("*.png")}, {"background.png", "before.png", "failed.png"})

    def test_partial_plan(self):
        plan = collect.only_restart(self.plan)
        self.assertEqual([s["name"] for s in collect.steps(plan)], ["standalone", "restart"])
        for step in collect.steps(plan):       # both steps run exactly as in a whole run
            self.assertEqual(collect.props(step, plan), collect.props(step, self.plan))
        self.assertEqual(len(self.plan["providers"]), 10)
        trouble, records = self.collected(plan)
        self.assertEqual((trouble, set(records)), ([], {"standalone", "restart"}))
        trouble, _ = self.collected(plan, restart={"origin": "-4,12"})
        self.assertEqual(len(trouble), 1)

    @unittest.skipUnless(os.name == "nt", "the runner lock is Windows only")
    def test_partial_run_is_marked(self):
        for partial in (True, False):
            with self.subTest(partial), self.sandbox() as tmp, \
                    mock.patch.object(collect, "collect", return_value=[]) as collected:
                collect.sys.argv += ["--partial"] if partial else []
                self.assertEqual(collect.main(), 0)
                manifest = json.loads((tmp / "out" / "manifest.json").read_text(encoding="utf-8"))
                self.assertIs(manifest["partial"], partial)
                self.assertEqual(manifest["java"], "21.0.13.1")
                self.assertEqual(len(manifest["steps"]), 2 if partial else 11)
                self.assertEqual(collect.steps(collected.call_args[0][0])[0]["name"], "standalone" if partial else "vanilla")
                self.assertEqual(collect.PARTIAL in collect.sys.stdout.getvalue(), partial)

    def collected(self, plan=None, **changes):
        """collect() with every game step replaced by a good record, except for the given changes."""
        def play(step, *_):
            return {"booted": True, "exitCode": 0, "runner": "exited", "worldReady": True, "problem": None,
                    "origin": "-3,12", "withinTime": True, "savedSettings": "a" * 64, **changes.get(step["name"], {})}
        with tempfile.TemporaryDirectory() as tmp, contextlib.redirect_stdout(io.StringIO()), \
                mock.patch.multiple(collect, play=play, refuse_if_playing=lambda *_: None,
                                    probe_conflict=lambda *_: ({"booted": False}, "log")), \
                mock.patch.object(collect.run_local, "ensure_no_test_instance"):
            out, work = Path(tmp, "out"), Path(tmp, "work")
            out.mkdir()
            work.mkdir()
            trouble = collect.collect(plan or self.plan, out, None, None, None, work)
            return trouble, {p.parent.name: json.loads(p.read_text(encoding="utf-8")) for p in out.glob("*/run.json")}

    def test_good_steps(self):
        trouble, records = self.collected()
        self.assertEqual(trouble, [])
        self.assertEqual(set(records), set(self.step))
        self.assertEqual({r["java"] for r in records.values()}, {"21.0.13.1"})

    def test_failures_are_reported_and_recorded(self):
        for change in ({"problem": "screenshot not saved"}, {"worldReady": False}, {"runner": "timeout"},
                       {"origin": "-4,12"}, {"origin": None}):
            with self.subTest(change):
                trouble, records = self.collected(sodium=change)
                self.assertEqual(len(trouble), 1)
                self.assertTrue(trouble[0].startswith("sodium: "))
                self.assertLessEqual(change.items(), records["sodium"].items())   # Gate.ps1 reads it from here

    def test_timeout_ends_the_run(self):
        trouble, records = self.collected(sodium={"withinTime": False})
        self.assertEqual(len(trouble), 1)
        self.assertEqual(set(records), {"vanilla", "standalone", "sodium"})
        self.assertFalse(records["sodium"]["withinTime"])

    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "needs a JDK")
    def test_driver_coordinates(self):
        with tempfile.TemporaryDirectory() as tmp:
            collect.javac([collect.HERE / "driver" / n for n in ("GateCoords.java", "GateAim.java", "CoordsCheck.java")], Path(tmp), tmp)
            done = subprocess.run(["java", "-cp", tmp, "vesper.gatedriver.CoordsCheck"], capture_output=True, text=True,
                                  timeout=60)
            self.assertEqual((done.returncode, done.stdout.strip()), (0, "PASS coordinates"), done.stderr)


if __name__ == "__main__":
    unittest.main()
