import json
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

import campaign as c


class Night(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        for change in (patch.object(c, "ROOT", root), patch.object(c, "GAME", root),
                       patch.dict(c.os.environ, {"VESPER_UNTIL": "inf", "VESPER_BENCH_EULA": ""})):
            change.start()
            self.addCleanup(change.stop)
        self.args = SimpleNamespace(phase="night", jar="fake", accepted=False)

    def test_plain(self):
        self.assertEqual(c.band("average_fps", [-100+100/.967, 5, -100+100/.928]),
                         "FPS: between 7.2% lower (worse) and 3.3% lower (worse) with the engine.")
        self.assertIn("24 pairs", c.power(12, 4))
        rows = [({k: 100 for k in c.paired.PRIMARY},
                 dict.fromkeys(c.paired.PRIMARY, 100+i%2)) for i in range(12)]
        for a, b in rows:
            b["peak_ram_mib"] *= 2
            a["stutter_flag"] = 1
        result = c.paired.estimate(rows)
        self.assertEqual(result["stutters"], [12, 0])
        self.assertEqual(result["verdict"], "no relevant difference")

    def test_cooldowns(self):
        batch = c.ROOT / "cooldown"
        batch.mkdir()
        for count, waits in enumerate((20, 80, 0)):
            c.matrix.save_state(batch, dict(runs=[dict(round=1, status="disturbed", config="on")],
                                            replacements={"1": count}))
            with patch.object(c.night_guard, "wait") as wait, patch.object(
                    c.subprocess, "run", return_value=SimpleNamespace(returncode=0)) as launch:
                if count == 2:
                    with self.assertRaises(c.Exhausted):
                        c.run(self.args, batch, {}, "normal", 4)
                    launch.assert_not_called()
                else:
                    c.run(self.args, batch, {}, "normal", 4)
                self.assertEqual(wait.call_count, waits)

    def test_small_loss(self):
        rows = [(dict.fromkeys(c.paired.PRIMARY, 100),
                 dict(average_fps=98+i%2*.1, low_1_percent=100+i%2*.1, p99_ms=90+i%2*.1))
                for i in range(12)]
        self.assertEqual(c.paired.estimate(rows)["verdict"], "mixed")
        self.assertNotIn("vesper-vulkan", c.frozen.RENDERERS)

    def test_batch_link(self):
        batch = c.ROOT / "batch"
        batch.mkdir()
        target = c.ROOT / "outside"
        target.write_text("safe")
        (batch / "state.json.tmp").hardlink_to(target)
        with self.assertRaisesRegex(SystemExit, "link"):
            c.matrix.save_state(batch, {})
        with self.assertRaisesRegex(SystemExit, "link"):
            c.matrix.refuse_links(batch, inside=True)
        self.assertEqual(target.read_text(), "safe")

    def test_recovery(self):
        import control_recovery as recovery
        state = c.ROOT / "control.json"
        state.write_text('{"paused_machines":["desktop"]}')
        args = c.ROOT, "desktop", "fake", state
        marker = c.ROOT / "bench-resume-desktop"
        with patch.object(recovery, "arm") as arm, patch.object(recovery, "startup"), patch.object(
                c.time, "sleep"), patch.object(c.subprocess, "run") as ctl:
            with recovery.ownership(*args):
                pass
            arm.assert_not_called()
            ctl.assert_not_called()
            marker.touch()
            ctl.side_effect = OSError("offline")
            with recovery.ownership(*args):
                pass
            self.assertEqual(ctl.call_count, 3)
            self.assertTrue(marker.exists())
            ctl.side_effect = None
            with recovery.ownership(*args, recovery=True):
                pass
            self.assertFalse(marker.exists())
            self.assertEqual(ctl.call_args.args[0][1], "resume")

    def test_resume(self):
        with patch.object(c.subprocess, "run", side_effect=[
                SimpleNamespace(returncode=i) for i in (22, 0, 20, 21)]) as fake:
            args = self.args, c.ROOT / "batch", {}, "normal", 4
            c.run(*args)
            self.assertEqual(fake.call_count, 2)
            for _ in range(2):
                with self.assertRaises(c.Pause):
                    c.run(*args)

    def test_consent(self):
        with patch.object(c, "ask", return_value="no") as ask:
            for _ in range(2):
                self.assertIn("skipped", c.server(self.args))
            ask.assert_called_once()

    def test_order_and_failure(self):
        seen = []

        def fake(args, batch, plan, scene, n):
            seen.append(batch.name)
            if batch.name == "short-sodium-fly":
                raise ValueError("native crash")

        with patch.object(c, "prepare"), patch.object(c, "server", return_value=""), \
                patch.object(c, "run", fake), patch.object(c, "pilot", return_value=({}, 12, 2, 90)):
            retry = c.schedule(self.args)
        self.assertEqual(retry, {"sodium/fly"})
        self.assertEqual(len(seen), 19)
        self.assertEqual(seen[10:13], ["A-sodium-normal", "A-sodium-combat-hud", "A-vulkanmod-normal"])
        self.assertIn("native crash", (c.ROOT / "night.txt").read_text(encoding="utf8"))

    def test_partial(self):
        self.args.phase = "report"
        batch = c.ROOT / "A-sodium-normal"
        batch.mkdir()
        (c.ROOT / "design.json").write_text(json.dumps({"sodium/normal": dict(
            plan={"identity": {}}, pairs=12, detectable_pct=4)}))
        (batch / "state.json").write_text(json.dumps(dict(identity={}, runs=[dict(round=1, status="valid")])))
        with patch.object(c.paired, "report", side_effect=AssertionError) as judge:
            c.schedule(self.args)
            judge.assert_not_called()
        report = (c.ROOT / "report.txt").read_text(encoding="utf8")
        for word in ("in progress", "not started", "finished"):
            self.assertIn(word, report)

    def test_exit(self):
        for status in ("timeout, exit code 0", "frozen, exit code 0", "exited, exit code 10",
                       "failed (exit 1), exit code 1", ""):
            self.assertFalse(c.matrix.clean_exit("Status " + status))
        self.assertTrue(c.matrix.clean_exit("Status exited, exit code 0 after 10 s"))

    def test_inputs(self):
        with patch.object(c.matrix, "check_idle"), patch.object(c.matrix, "digest", return_value=c.SHA), \
                patch.object(c.shutil, "disk_usage") as disk, patch.object(c.subprocess, "check_output") as java, \
                patch.object(c.socket, "create_connection", side_effect=OSError):
            disk.return_value.free = 0
            with self.assertRaisesRegex(SystemExit, "Disk"):
                c.preflight(self.args)
            disk.return_value.free = 50 * 2**30
            java.return_value = "javac 17"
            with self.assertRaisesRegex(SystemExit, "JDK 21"):
                c.preflight(self.args)
            java.return_value = "javac 21.0.1"
            with self.assertRaisesRegex(SystemExit, "internet"):
                c.preflight(self.args)
        with patch.object(c, "guard", side_effect=c.Pause("stop")), self.assertRaises(c.Pause):
            c.prepare(self.args, "normal")

    def test_worlds(self):
        with patch.object(c.matrix, "check_idle"), patch.object(c.matrix, "require_terrain"), \
                patch.object(c.subprocess, "run") as fake:
            with self.assertRaises(ValueError):
                c.prepare(self.args, "far")
            self.assertIn("--cpu-scene", fake.call_args.args[0])
            normal = Path(c.world("normal"))
            normal.mkdir(parents=True)
            (normal / "level.dat").write_bytes(b"seed")
            c.prepare(self.args, "fly")
            self.assertEqual((Path(c.world("fly")) / "level.dat").read_bytes(), b"seed")

    def test_power_and_review(self):
        import math
        noise = math.log1p(.03)*math.sqrt(12)/(c.paired.critical(12)+.842)
        rows = [(dict.fromkeys(c.paired.PRIMARY, 1),
                 dict.fromkeys(c.paired.PRIMARY, math.exp(sign*noise*math.sqrt(.75))))
                for sign in (-1, 1, -1, 1)]
        message = c.power(*c.paired.design(rows))
        self.assertIn("6.09%", message)
        self.assertIn("4.76%", message)
        rows = [(dict.fromkeys(c.paired.PRIMARY, 1),
                 dict.fromkeys(c.paired.PRIMARY, 1.2+i*.0001)) for i in range(12)]
        self.assertEqual(c.paired.estimate(rows)["verdict"], "mixed")
        for arm, verdict in (("off", "faster"), ("on", "needs a look")):
            result = dict(verdict="faster")
            c.paired.review(result, dict(runs=[dict(config="test-"+arm, status="excluded",
                                                    excluded="failed (native crash)")]))
            self.assertEqual(result["verdict"], verdict)

    def test_server_download(self):
        for value in ("yes", "y"):
            with patch.object(c, "ask", return_value=value):
                answer = c.consent(self.args)
                self.assertEqual(answer.read_text(), "yes")
                answer.unlink()
        manifest, meta = c.ROOT / "manifest", c.ROOT / "version"
        manifest.write_text(json.dumps(dict(versions=[dict(id="1.21.11", url="v", sha1="a")])))
        meta.write_text(json.dumps(dict(downloads=dict(server=dict(url="s", sha1="b")))))
        with patch.object(c.run_local, "get", side_effect=[manifest, meta, None]) as get:
            c.download_server("out")
            get.assert_called_with("s", "out", "b", "sha1")

    def test_waits(self):
        with patch.object(c.night_guard.time, "sleep") as sleep, patch.object(
                c.night_guard, "mains", return_value="mains"), patch.object(
                c.matrix, "idle_probe", side_effect=[SystemExit("busy"), None]):
            c.matrix.check_idle(c.ROOT)
            runner = c.run_local
            with patch.object(runner, "take_lock", side_effect=[SystemExit("GPU lock busy"), None]), \
                    patch.object(runner, "release_lock"), patch.object(runner, "ensure_no_test_instance"), \
                    patch.object(runner, "_run_locked") as launch:
                runner.run_once(self.args, {}, [])
                launch.assert_called_once()
            self.assertEqual([call.args for call in sleep.call_args_list], [(30,), (30,)])

    def test_pause_resume(self):
        home = c.ROOT / "VesperControl"
        workers = home / "state/control/state/workers"
        workers.mkdir(parents=True)
        (home / "local.json").write_text('{"machine":"laptop"}')
        (workers.parent / "control.json").write_text('{"paused_machines":[]}')
        task = workers / "laptop-test.json"
        with patch("control_recovery.arm"), patch.dict(c.os.environ, LOCALAPPDATA=str(c.ROOT)), patch.object(
                c.shutil, "which", return_value="fake"), patch.object(c.subprocess, "run") as ctl, \
                patch.object(c.night_guard, "wait", side_effect=lambda _: task.write_text("{}")):
            for error in (SystemExit, RuntimeError, c.Pause):
                task.write_text('{"current_task":"x"}')
                with self.assertRaises(error), c.control():
                    raise error()
                self.assertEqual([call.args[0][1:] for call in ctl.call_args_list],
                                 [[v, "--machine", "laptop"] for v in ("pause", "resume")])
                ctl.reset_mock()

    def test_stop(self):
        with patch.object(c.night_guard, "mains", return_value="battery"), self.assertRaises(SystemExit) as exc:
            c.night_guard.check()
        with self.assertRaisesRegex(c.Pause, "battery"):
            c.stop(exc.exception.code)
        import sys
        from unittest.mock import Mock
        keys = Mock()
        keys.getwch.side_effect = ["x", "Q"]
        with patch.dict(sys.modules, msvcrt=keys), patch.object(sys.stdin, "isatty", return_value=True), \
                patch.object(c.os, "name", "nt"):
            self.assertTrue(c.night_guard.quit_requested())
            with patch.object(c.time, "monotonic", side_effect=[0, 61]):
                self.assertEqual(c.ask(), "")

    def test_simulated_night(self):
        def fake_run(command):
            batch = Path(command[command.index("--batch")+1])
            batch.mkdir(exist_ok=True)
            state = c.matrix.load_state(batch)
            if batch.name == "short-sodium-normal" and len(state["runs"]) < 3:
                i = len(state["runs"])
                reason = "disturbed" if i != 1 else "failed (native crash)"
                state["runs"].append(dict(round=i+1, config="normal-on", status="excluded", excluded=reason))
                state["replacements"] = {str(j+1): 1 for j in range(i+1)}
                c.matrix.save_state(batch, state)
                return SimpleNamespace(returncode=22)
            return SimpleNamespace(returncode=21 if batch.name == "A-vulkanmod-far" else 0)

        with patch.object(c, "prepare"), patch.object(c, "server", return_value=""), \
                patch.object(c, "pilot", return_value=({}, 12, 3, 90)), \
                patch.object(c.subprocess, "run", side_effect=fake_run):
            with self.assertRaises(c.Pause) as pause:
                c.schedule(self.args)
            self.args.phase = "report"
            c.schedule(self.args)
            print(pause.exception)
            report = (c.ROOT / "report.txt").read_text()
            for text in ("3 replacement pairs", "normal-on failed (native crash)", "disturbed"):
                self.assertIn(text, report)

    @unittest.skipUnless(c.os.name == "nt", "Windows start line")
    def test_start_line(self):
        import hashlib
        import sys
        here = Path(__file__).parent
        line = next(s.strip() for s in (here / "FROZEN.md").read_text(encoding="utf8").splitlines()
                    if s.strip().startswith('$d='))
        home = c.ROOT / "fake home"
        tool = home / ".cache/vesper-dev/bench-COMMIT/source/1.9/tools/bench-matrix"
        tool.mkdir(parents=True)
        jar = home / "VesperControl/state/control/state/builds/hud-7e24bd19c3-82ab/vesper-hud.jar"
        jar.parent.mkdir(parents=True)
        data = b"fixture\r\n"
        jar.write_bytes(data)
        (tool / "bench.ps1").write_text((here / "bench.ps1").read_text().replace(
            c.SHA, hashlib.sha256(data).hexdigest()).replace("$Jar git -C", "$Jar git.cmd -C").replace('"-3","-B"', '"-B"'))
        (tool / "campaign.py").write_text("import sys; print('fake campaign', *sys.argv[1:])")
        (home / "py.cmd").write_text('@echo off\n"' + sys.executable + '" %*\n')
        (home / "git.cmd").write_text('@echo off\nif "%3"=="show" echo fixture\n')
        env = dict(c.os.environ, USERPROFILE=str(home), LOCALAPPDATA=str(home),
                   PATH=str(home)+";"+c.os.environ["PATH"])
        env.pop("VESPER_DEV_CACHE", None)
        def start():
            return c.subprocess.check_output(["powershell", "-NoProfile", "-Command", line],
                                             cwd=home, env=env, text=True, timeout=30)
        output = start()
        self.assertIn("fake campaign night --jar", output)
        self.assertIn("08:00", output)
        jar.write_bytes(b"bad")
        self.assertIn("frozen HUD is missing", start())
        jar.unlink()
        self.assertIn("fake campaign night --jar", start())

    def test_pair_boundary(self):
        m = c.matrix
        spec = c.ROOT / "plan.json"
        spec.write_text(json.dumps(c.frozen.pair("sodium", "normal")))
        hud = c.ROOT / "fake.jar"
        hud.write_bytes(b"fake")
        batch = c.ROOT / "batch"
        argv = ["matrix", "--configs", str(spec), "--world", "offline", "--batch", str(batch),
                "--hud", str(hud), "--expect-hud-sha256", m.digest(hud), "--rounds", "2"]
        def valid(*args):
            return dict(status="valid", engine=dict(engaged=[]), javaVersion=m.PLAYER_JAVA)
        with patch("sys.argv", argv), patch.object(m, "check_idle"), patch.object(m, "keep_awake"), patch.object(m, "require_terrain"), \
                patch.object(m, "CACHE", c.ROOT), patch.object(m, "runner_flags"), \
                patch.object(m, "identity", return_value=dict(sourceCommit="fake", hudSha256=[m.digest(hud)])), \
                patch.object(m, "snapshot_configs", side_effect=lambda configs, batch: configs), \
                patch.object(c.night_guard, "check", side_effect=[None, SystemExit(20)]), \
                patch.object(c.night_guard, "check_power"), patch.object(c.time, "sleep"), \
                patch("analyze.validate_terrain", return_value=[]), patch.object(m, "run_one", side_effect=valid):
            with self.assertRaises(SystemExit) as stop:
                m.main()
            self.assertEqual(stop.exception.code, 20)
            self.assertEqual([r["round"] for r in m.load_state(batch)["runs"]], [1, 1])
