"""Campaign contract checks. No game, downloads or performance measurements."""
import json
import unittest
from unittest.mock import patch

import matrix


class Campaign(unittest.TestCase):
    def test_scenarios(self):
        spec = json.loads((matrix.HERE / "configs.json").read_text())
        self.assertGreater(spec["rounds"], 0)
        scenes = {"normal", "fly", "menus", "far", "combat-hud", "multiplayer", "particles", "soak"}
        for scene in scenes:
            arms = [c for c in spec["configs"] if c["scenario"] == scene]
            names = {c["name"] for c in arms}
            self.assertEqual(len(names), 9)
            for arm in arms:
                self.assertFalse(matrix.validate_config(arm))
                self.assertTrue(matrix.wants_shot(arm))
                self.assertEqual(arm["props"]["vesper.bench.lift"], "true")
                if "baseline" in arm:
                    self.assertIn(arm["baseline"], names)
                self.assertIn(arm["expect_environment"]["profile"], {"standalone", "sodium", "vulkanmod"})
            with patch("sys.argv", ["matrix", "--world", "offline", "--scenario", scene, "--dry-run"]), \
                    patch.object(matrix, "run_one") as run, patch("builtins.print") as output:
                matrix.main()
                self.assertEqual(output.call_args_list[0].args[0], f"45 planned runs (5 rounds)")
                run.assert_not_called()

    def test_dedicated_commands(self):
        spec = json.loads((matrix.HERE / "configs.json").read_text())
        for arm in spec["configs"]:
            driver = arm.get("requires_driver")
            if not driver:
                continue
            cmd = matrix.command(arm, "unused", None, 180, "fixture", "--setup-file")
            self.assertNotIn("--world", cmd)
            self.assertEqual(cmd[cmd.index("--fixture")+1], driver)
            if driver == "combat":
                self.assertIn("vesper.engine.latencyprobe=on", cmd)
                self.assertIn("latencyprobe", arm["expect_on"])
                self.assertIn("vesper.bench.path=menus", cmd)
            self.assertTrue(matrix.validate_config(dict(arm, requires_driver="unknown")))

    def test_signature(self):
        f = matrix.fixture
        self.assertIn("server-ip=127.0.0.1", f.properties(12345))
        self.assertIn("force-gamemode=true", f.properties(12345))
        original = f.signature("combat")
        self.assertEqual(original, f.signature("combat"))
        self.assertNotEqual(original, f.signature("multiplayer"))
        with patch.object(f, "properties", return_value="changed seed"):
            self.assertNotEqual(original, f.signature("combat"))

    def test_evidence_errors(self):
        from unittest.mock import Mock
        f = matrix.fixture
        scene = f.Fixture("multiplayer", Mock(), Mock())
        client = Mock()
        client.read.return_value = ""
        scene.server.poll.return_value = 1
        self.assertIn("server exited", f.check(scene.tick, client))
        scene.server.poll.return_value = None
        scene.log = client
        self.assertIn("incomplete", f.check(scene.verify, client))

    def test_tail_and_snapshot(self):
        import tempfile
        from pathlib import Path
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / "test.jar"
            path.write_bytes(b"one\npart")
            tail = matrix.fixture.LogTail(path)
            self.assertEqual(tail.read(), "one")
            with path.open("ab") as stream:
                stream.write(b"ial\n")
            self.assertEqual(tail.read(), "partial")
            cfg = {"hud": str(path), "mod_jars": [str(path)]}
            arm, = matrix.snapshot_configs([cfg], Path(root))
            path.write_bytes(b"changed")
            self.assertEqual(matrix.snapshot_configs([cfg], Path(root)), [arm])
            self.assertEqual(Path(arm["hud"]).read_bytes(), b"one\npartial\n")
            self.assertEqual(arm["mod_jars"], [arm["hud"]])

    def test_nine_arm_order(self):
        arms = list(range(9))
        for rnd in range(1, 6):
            state = {"balanced": True, "runs": [{}]}
            self.assertEqual(matrix.round_order(arms, rnd, state), arms if rnd % 2 else arms[::-1])

    def test_script(self):
        from unittest.mock import Mock
        f = matrix.fixture
        server = Mock()
        server.poll.return_value = None
        scene = f.Fixture("multiplayer", server, Mock())
        scene.log = Mock()
        scene.log.read.return_value = f.PLAYER + " joined the game"
        with patch.object(f.time, "monotonic", return_value=0) as clock:
            scene.tick("Vesper fixture measuring")
            self.assertEqual(server.stdin.write.call_count, 1)
            for t in range(5, 45, 5):
                clock.return_value = t
                scene.tick("")
                self.assertIn(f" {t*32} -60 ".encode(), server.stdin.write.call_args.args[0])
        with self.assertRaises(RuntimeError):
            scene.verify("Vesper fixture complete")
        scene.log.read.return_value = "Summoned new Husk\n" * 189
        scene.verify("Vesper fixture complete")

    def test_startup_timeout_reaps_server(self):
        import tempfile
        from pathlib import Path
        from unittest.mock import MagicMock
        f = matrix.fixture
        server = MagicMock()
        server.poll.return_value = None
        with tempfile.TemporaryDirectory() as root, patch.object(f, "server_jar", return_value="fake.jar"), \
                patch.object(f.socket, "socket") as sock, patch.object(f.subprocess, "Popen", return_value=server), \
                patch.object(f.time, "monotonic", side_effect=[0, 121]):
            sock.return_value.__enter__.return_value.getsockname.return_value = (f.HOST, 12345)
            with self.assertRaises(TimeoutError):
                with f.dedicated("combat", Path(root), "java"):
                    self.fail("unready server")
            server.terminate.assert_called_once()
            server.stdin.close.assert_called_once()

    def test_stuck_child(self):
        from unittest.mock import Mock
        f = matrix.fixture
        child = Mock()
        child.poll.return_value = None
        child.wait.side_effect = [f.subprocess.TimeoutExpired("client", 10), 0]
        f.close_child(child)
        child.kill.assert_called_once()
        child.poll.return_value = 0
        f.close_child(child)
        child.terminate.assert_called_once()
