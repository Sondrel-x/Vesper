"""Unit tests with made-up evidence. Starts no game, asks no GPU and downloads nothing.

  py -m unittest discover -s source/1.9/tools/vulkan-start -p test_start.py
"""
import contextlib
import io
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import unittest
from unittest import mock
import zipfile
import zlib

sys.path.insert(0, str(Path(__file__).resolve().parent))
import start  # noqa: E402

READY = (start.run_local.HUD_CACHE / "mapped.jar").is_file() and shutil.which("javac")
SODIUM = start.CACHE / "mods" / start.SODIUM_JAR


def png(path, width, height, colour):
    """colour: (x, y) -> (r, g, b)"""
    raw = b"".join(b"\0" + b"".join(bytes(colour(x, y)) for x in range(width)) for y in range(height))
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
                     + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))


class Folder(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.dir = Path(self.tmp.name)

    def evidence(self, vkgame=None, log="", run=None, state=None, numbers="", sodium=False, reference=None):
        out = self.dir / "evidence"
        shutil.rmtree(out, ignore_errors=True)
        ok = {"exitCode": 0, "ended": "exited", "crashReports": [], "crashMarkLeft": False, "switchStored": False}
        done = {"joined": True, "allSteps": True, "askedToCloseAfter": 90, "steps": ["prepare", "blocks"]}
        for name in ("opengl", "vulkan", "compared"):
            (out / name).mkdir(parents=True)
        (out / "manifest.json").write_text(json.dumps({"commit": "a" * 40, "time": "2026-12-26 12:00", "sodium": sodium}))
        (out / "opengl/run.json").write_text(json.dumps({**ok, **(reference or {})}))
        (out / "opengl/vesper-start.json").write_text(json.dumps(done))
        (out / "vulkan/run.json").write_text(json.dumps({**ok, **(run or {})}))
        if state != {}:
            (out / "vulkan/vesper-start.json").write_text(json.dumps(state or done))
        (out / "vulkan/local-run.log").write_text(log)
        if vkgame is not None:
            (out / "vulkan/vesper-engine.json").write_text(json.dumps({"modules": {"vkgame": vkgame}}))
        (out / "compared/numbers.txt").write_text(numbers)
        return out


class Result(Folder):
    ON = {"state": "on", "reason": "explicit on", "decided": True, "drawsTheGame": True, "device": "Vulkan, RTX", "framesShown": 900,
          "postEffectsLeftOut": []}

    @staticmethod
    def rows(**other):
        """Every picture the same, but for these: name=(problem, pixels of 1000)."""
        return "".join("{}\t{}\t{}\t1000\n".format(n, *other.get(n, ("ok", 0))) for n in start.PICTURES)

    def test_vulkan_ran_but_pictures_differ(self):
        code, text = start.result(self.evidence(self.ON, numbers=self.rows(water=("ok", 30), night=("ok", 400), hud=("no Vulkan picture", 0))))
        self.assertEqual(start.PICTURES_DIFFER, code)
        for part in ("Result 3: started on Vulkan, but pictures differ", "RAN ON VULKAN", "Vulkan, RTX", "End of the game: closed by itself", "Steps: all 2 done",
                     "As OpenGL (up to 1%): blocks 0%", "A little different (up to 5%): water 3.0%", "CLEARLY DIFFERENT: night 40.0%",
                     "hud (no Vulkan picture)", "not stored in the test folder", "Both starts checked in the game"):
            self.assertIn(part, text)

    def test_only_a_full_set_of_like_pictures_is_fine(self):
        def code(numbers):
            return start.result(self.evidence(self.ON, numbers=numbers))[0]
        self.assertEqual(0, code(self.rows()))
        self.assertEqual(0, code(self.rows(water=("ok", 50), night=("ok", 10))))     # at the limits
        for bad in (self.rows(water=("ok", 51)), self.rows(night=("ok", 11)), self.rows(hud=("one single colour on Vulkan", 0)),
                    self.rows().split("\n", 1)[1], ""):
            self.assertEqual(start.PICTURES_DIFFER, code(bad), bad)

    def test_a_bad_end_after_the_last_step(self):
        """The driver has written its file, and all pictures are fine: still no good start."""
        late = {"exitCode": 1, "ended": "timeout", "seconds": 300}
        code, text = start.result(self.evidence(self.ON, run=late, numbers=self.rows()))
        self.assertEqual(start.CRASH_OR_HANG, code)
        for part in ("Steps: all 2 done", "HANG while closing", "limit of 300 seconds", "210 seconds after it was asked to close"):
            self.assertIn(part, text)
        self.assertNotIn("closed by itself", text)
        for run, words in (({"exitCode": 1, "ended": "failed (exit 1)"}, "CRASH while closing, exit code 1"),
                           ({"crashMarkLeft": True}, "NOT CLOSED PROPERLY"), ({"exitCode": None, "ended": None}, "not known")):
            code, text = start.result(self.evidence(self.ON, run=run, numbers=self.rows()))
            self.assertEqual(start.CRASH_OR_HANG, code)
            self.assertIn(words, text)
        # In the OpenGL start: told, but it is not Vulkan's.
        code, text = start.result(self.evidence(self.ON, reference=late, numbers=self.rows()))
        self.assertEqual(start.FINE, code)
        self.assertIn("comparison had a problem. Steps: all 2 done. End: HANG while closing", text)

    def test_exit_codes_are_told_apart(self):
        codes = [start.FINE, start.PICTURES_DIFFER, start.NOT_VULKAN, start.CRASH_OR_HANG]
        self.assertEqual(sorted(start.VERDICT), codes)
        self.assertEqual(6, len({1, 2, *codes}))                 # 1: no result, 2: argparse
        readme = (start.HERE / "README.md").read_text(encoding="utf-8")
        for code in (*codes, 1, 2):
            self.assertRegex(readme, rf"(?m)^\| {code} \|")

    def test_opengl_gives_the_reasons(self):
        off = {"state": "off", "reason": "OpenGL is used: x", "decided": True, "drawsTheGame": False, "reasonsForOpenGl": ["no GPU", "a pack"]}
        code, text = start.result(self.evidence(off, numbers=self.rows()))
        self.assertEqual(start.NOT_VULKAN, code)
        self.assertIn("ran on OPENGL", text)
        self.assertIn("Why: no GPU; a pack", text)
        self.assertIn("say nothing about Vulkan", text)
        self.assertNotIn("As OpenGL", text)

    def test_module_off_and_log_only(self):
        self.assertEqual(("opengl", "conflicts with sodium"),
                         start.renderer(self.evidence({"state": "off", "reason": "conflicts with sodium"}) / "vulkan"))
        log = "Vesper engine: vkgame the game uses OpenGL: no real GPU\n"
        self.assertEqual(("opengl", "no real GPU"), start.renderer(self.evidence(log=log) / "vulkan"))
        self.assertEqual("unknown", start.renderer(self.evidence() / "vulkan")[0])

    def test_window_without_a_picture(self):
        entry = {"state": "off", "reason": "no frame was shown yet", "drawsTheGame": True, "framesShown": 0}
        code, text = start.result(self.evidence(entry, run={"exitCode": -1073741819, "ended": "failed (exit -1073741819)"}, state={}))
        self.assertEqual(start.CRASH_OR_HANG, code)
        self.assertIn("NO PICTURE", text)
        self.assertIn("CRASH before the test world was open, exit code -1073741819", text)
        self.assertIn("Not both starts came far enough", text)
        self.assertEqual(start.NOT_VULKAN, start.result(self.evidence(entry))[0])

    def test_crash_and_lost_device(self):
        lost = {**self.ON, "state": "off", "reason": "the Vulkan device was lost: vkQueueSubmit"}
        log = "Vesper start: step blocks\nVesper start: step water\n"
        code, text = start.result(self.evidence(lost, log, {"exitCode": 1, "ended": "failed (exit 1)", "crashReports": ["crash-1.txt"],
                                                           "crashMarkLeft": True}, {}))
        self.assertEqual(start.CRASH_OR_HANG, code)
        for part in ("RAN ON VULKAN", "CRASH at step water, report: crash-1.txt", "NOT all, it came to an end at step water", "device was lost"):
            self.assertIn(part, text)

    def test_hang_is_not_called_a_crash(self):
        entry = {**self.ON, "lastCallThatHung": "vkQueuePresentKHR"}
        code, text = start.result(self.evidence(entry, "Vesper start: step fullscreen\n", {"exitCode": 1, "ended": "timeout"}, {}))
        self.assertEqual(start.CRASH_OR_HANG, code)
        for part in ("HANG at step fullscreen", "vkQueuePresentKHR"):
            self.assertIn(part, text)
        self.assertNotIn("CRASH", text)

    def test_driver_problem_and_bad_reference(self):
        out = self.evidence(self.ON, "Vesper start: step walk\n", state={"allSteps": False, "problem": "step walk did not finish"},
                            reference={"ended": None, "exitCode": None}, numbers=self.rows())
        code, text = start.result(out)
        self.assertEqual(start.PICTURES_DIFFER, code)
        self.assertIn("stopped at step walk: step walk did not finish", text)
        self.assertIn("OpenGL start for comparison had a problem", text)

    def test_stored_switch_warns_and_text_is_plain(self):
        entry = {**self.ON, "device": "Grafik\u00fc\u201c"}
        text = start.result(self.evidence(entry, run={"switchStored": True}, sodium=True))[1]
        self.assertIn("WARNING", text)
        self.assertIn("no terrain on Vulkan yet", text)
        text.encode("ascii")

    def test_nothing_at_all(self):
        code, text = start.result(self.dir)
        self.assertEqual(start.NOT_VULKAN, code)
        self.assertIn("NOT KNOWN", text)
        self.assertIn("not looked at", text)                     # nothing is promised about the switch
        self.assertNotIn("Both starts checked", text)


def link(at, target):
    """A junction on Windows, which needs no special rights; a symbolic link elsewhere."""
    if os.name == "nt":
        import _winapi
        _winapi.CreateJunction(str(target), str(at))
    else:
        at.symlink_to(target)


class Links(Folder):
    """Real links in a made-up cache."""
    def setUp(self):
        super().setUp()
        self.outside = self.dir / "outside"
        self.outside.mkdir()
        (self.outside / "private.txt").write_text("x")
        self.local = self.dir / "cache/local-game"
        self.world = self.local / "worlds/seed-1"
        (self.world / "region").mkdir(parents=True)
        (self.world / "level.dat").write_text("x")

    def refused(self, path, inside=False):
        with self.assertRaisesRegex(start.Refused, "is a link"):
            start.refuse_links(path, inside)

    def test_a_world_without_links(self):
        start.refuse_links(self.world, inside=True)
        self.assertIsNone(start.run_local.first_link(self.world))

    def test_a_link_deep_in_the_world(self):
        link(self.world / "region/more", self.outside)
        self.refused(self.world, inside=True)
        start.refuse_links(self.world)                           # that one only looks upwards

    def test_a_link_to_nothing(self):
        link(self.world / "gone", self.outside)
        (self.outside / "private.txt").unlink()
        self.outside.rmdir()
        self.refused(self.world, inside=True)

    def test_a_file_with_a_second_name(self):
        os.link(self.outside / "private.txt", self.world / "level2.dat")
        self.refused(self.world, inside=True)

    def test_the_world_or_a_folder_above_it(self):
        for at, below in ((self.dir / "a", "worlds/seed-1"), (self.dir / "b", "local-game/worlds/seed-1")):
            link(at, self.local if at.name == "a" else self.local.parent)
            self.assertTrue((at / below / "level.dat").is_file())
            self.refused(at / below, inside=True)
        link(self.local / "worlds/seed-2", self.world)
        self.refused(self.local / "worlds/seed-2")

    def test_the_users_own_folder_may_be_one(self):
        link(self.dir / "home", self.dir / "cache")
        with mock.patch.object(start.Path, "home", return_value=self.dir / "home"):
            start.refuse_links(self.dir / "home/local-game/worlds/seed-1", inside=True)

    def test_a_game_folder_behind_a_link_is_not_emptied(self):
        (self.outside / start.MARKER).write_text("x")
        link(self.local / "vulkan-start-vulkan", self.outside)
        link(self.dir / "other", self.local)
        for local in (self.local, self.dir / "other"):
            with mock.patch.object(start, "LOCAL", local), self.assertRaisesRegex(start.Refused, "is a link"):
                start.fresh_folder("vulkan-start-vulkan" if local == self.local else "vulkan-start-opengl")
        self.assertTrue((self.outside / "private.txt").is_file())
        self.assertFalse((self.local / "vulkan-start-opengl").exists())

    def test_the_launcher_does_not_copy_it(self):
        link(self.world / "region/more", self.outside)
        run = self.local / "x"
        args = mock.Mock(setup="x", no_hud=True, mod_jar=[], make_world=None, world=str(self.world))
        with mock.patch.object(start.run_local, "CACHE", self.dir / "cache"), mock.patch.object(start.run_local, "mods", return_value=[]), \
                self.assertRaisesRegex(SystemExit, "there is a link in it"):
            start.run_local._run_locked(args, {}, ())
        self.assertFalse((run / "saves").exists())

    def test_play_looks_again(self):
        link(self.world / "region/more", self.outside)
        with mock.patch.object(start, "LOCAL", self.local), mock.patch.object(start.run_local, "main") as main, self.assertRaises(start.Refused):
            start.play("vulkan", *start.starts(False)[1][1:], [], self.dir / "out", self.world, Path("hud.jar"))
        main.assert_not_called()


class Safety(Folder):
    def test_folders(self):
        with mock.patch.object(start, "LOCAL", self.dir):
            made = start.fresh_folder("vulkan-start-vulkan")
            (made / start.CRASH_MARK).write_text("x")
            self.assertFalse((start.fresh_folder("vulkan-start-vulkan") / start.CRASH_MARK).exists())
            (self.dir / "other").mkdir()
            (self.dir / "other/keep").write_text("x")
            with self.assertRaises(start.Refused):
                start.fresh_folder("other")
            self.assertTrue((self.dir / "other/keep").exists())

    def test_running_games(self):
        lines = "1\tjavaw.exe\tjavaw net.minecraft.client.main.Main\n2\tjava.exe\tjava -jar gradle.jar\n3\tjava.exe\t\n4\tMinecraft.Windows.exe\tx\n"
        self.assertEqual(["javaw.exe (PID 1)", "java.exe (PID 3)", "Minecraft.Windows.exe (PID 4)"], start.games(lines))

    def test_the_two_starts_differ_in_the_switch_only(self):
        for sodium in (False, True):
            gl, vk = start.starts(sodium)
            self.assertEqual({}, gl[2])
            self.assertEqual("on", vk[2]["vesper.engine.vkgame"])
            self.assertEqual(gl[1]["slugs"], vk[1]["slugs"])
            self.assertTrue(all(s[1]["name"].startswith("vulkan-start") for s in (gl, vk)))   # StartDriver plays nowhere else
        self.assertEqual(["fabric-api"], start.starts(False)[0][1]["slugs"])
        self.assertEqual(["fabric-api", "sodium", "lithium"], start.starts(True)[0][1]["slugs"])

    def test_java_21_only(self):
        def make(name, version):
            (self.dir / name / "bin").mkdir(parents=True)
            (self.dir / name / "bin/java.exe").write_text("")
            (self.dir / name / "release").write_text(f'IMPLEMENTOR="x"\nJAVA_VERSION="{version}"\n')
            return self.dir / name / "bin/java.exe"
        old, new, right = make("a", "17.0.1"), make("b", "25.0.5"), make("c", "21.0.12.1")
        self.assertEqual(str(right), start.java21([old, new, right]))
        with self.assertRaises(start.Refused):
            start.java21([old, new, self.dir / "none/bin/java.exe"])

    def test_one_start_is_kept_and_limited(self):
        """The runner is replaced: what it is asked for, and what is copied out of the game folder."""
        seen = {}
        def runner():
            seen["argv"] = sys.argv[1:]
            run = start.LOCAL / "vulkan-start-vulkan"
            for folder in ("logs", "screenshots", "crash-reports"):
                (run / folder).mkdir()
            (run / "logs/latest.log").write_text("x")
            (run / "screenshots/start-blocks.png").write_text("x")
            (run / "crash-reports/crash-1.txt").write_text("x")
            (run / start.CRASH_MARK).write_text("x")
            print("Status failed (exit 1), exit code 1 after 9 s; no test instance left running")
            raise subprocess.TimeoutExpired("crash analysis", 120)   # must not cost the evidence
        _, setup, props = start.starts(False)[1]
        with mock.patch.object(start, "LOCAL", self.dir / "local"), mock.patch.object(start.run_local, "main", runner):
            before = sys.argv
            record = start.play("vulkan", setup, props, [Path("driver.jar")], self.dir / "out", Path("world"), Path("hud.jar"))
            self.assertIs(before, sys.argv)
        self.assertEqual({"exitCode": 1, "ended": "failed (exit 1)", "seconds": 9, "crashReports": ["crash-1.txt"], "crashMarkLeft": True, "switchStored": False}, record)
        self.assertTrue((self.dir / "out/blocks.png").is_file() and (self.dir / "out/latest.log").is_file())
        text = " ".join(seen["argv"])
        for part in (f"--seconds {start.SECONDS}", "--prop vesper.engine.vkgame=on", "--mod-jar driver.jar", "--collector legacy", "--world world"):
            self.assertIn(part, text)

    def test_preflight_names_every_obstacle(self):
        """Made-up cache; the launcher's file lists and the compilers are replaced."""
        local = self.dir / "local-game"
        world = local / "worlds/seed-1"
        world.mkdir(parents=True)
        (world / "level.dat").write_text("x")
        jar = self.dir / "mod.jar"
        jar.write_text("x")
        download = start.run_local.get
        def check(world):
            with mock.patch.multiple(start, CACHE=self.dir, LOCAL=local, WORLDS=local / "worlds", SPARE=0, java21=lambda: "java21",
                                     check_hud=lambda hud: [], build_driver=lambda work: jar, build_sodium_part=lambda work, hud: Path("part.jar"),
                                     javac=mock.DEFAULT, refuse_if_playing=mock.DEFAULT), mock.patch.dict(os.environ), \
                    mock.patch.object(start.run_local, "classpath", return_value=([jar], "main")), \
                    mock.patch.object(start.run_local, "mods", return_value=[jar]), mock.patch.object(start.shutil, "which", return_value="javac"):
                return start.preflight(start.starts(True), world, Path("hud.jar"), self.dir / "work")
        problems, extra, _ = check(world)
        self.assertEqual([], problems)
        self.assertEqual({"opengl": [jar], "vulkan": [jar, Path("part.jar")]}, extra)   # the part for Sodium is not in the OpenGL start
        self.assertIs(download, start.run_local.get)
        (local / "NO-BENCHMARKS").write_text("")
        (local / "vulkan-start-opengl-sodium").mkdir()
        elsewhere = self.dir / "saves/My World"
        elsewhere.mkdir(parents=True)
        (elsewhere / "level.dat").write_text("x")
        link(world / "more", elsewhere)
        self.assertIn("is a link", " | ".join(check(world)[0]))
        problems = " | ".join(check(elsewhere)[0])
        for part in ("not allowed to start the game", "was not made by this tool", "no test world at"):
            self.assertIn(part, problems)

    @unittest.skipUnless(shutil.which("powershell"), "needs Windows PowerShell")
    def test_the_owners_line_takes_this_branchs_build_only(self):
        """The line from the README in a made-up home folder; git and py are replaced."""
        line = re.search(r"```powershell\n\s*(.+)\n", (start.HERE / "README.md").read_text(encoding="utf-8")).group(1)
        wanted, other = "0123456789" + "a" * 30, "9876543210" + "b" * 30
        def build(commit, jar=True):
            base = self.dir / f"Projects/worktrees/vc-build-{commit[:10]}/source/1.9"
            (base / "tools/vulkan-start").mkdir(parents=True)
            (base / "tools/vulkan-start/start.py").write_text("")
            (base / "build").mkdir()
            if jar:
                (base / "build/vesper-hud.jar").write_text("")
            return base
        def paste(commit):
            fakes = f"function git{{if(($args -join ' ') -like '*rev-parse*origin/claude/vesper-2.2-vulkan'){{'{commit}'}}}}; function py{{'PY '+($args -join ' ')}}; "
            if not commit:
                fakes = "function git{}; function py{'PY '+($args -join ' ')}; "
            done = subprocess.run(["powershell", "-NoProfile", "-Command", fakes + line.replace("$HOME", str(self.dir))],
                                  capture_output=True, text=True, timeout=60)
            self.assertEqual("", done.stderr)
            return done.stdout.strip()
        base = build(wanted, jar=False)
        build(other)                                             # newer, and complete
        self.assertIn("not ready", paste(wanted))                # its jar is missing: not the other one instead
        (base / "build/vesper-hud.jar").write_text("")
        os.utime(base / "tools/vulkan-start/start.py", (1, 1))
        self.assertEqual(f"PY {base / 'tools/vulkan-start/start.py'} --run", paste(wanted))
        self.assertIn("not ready", paste("f" * 40))
        self.assertIn("not ready", paste(""))                    # git does not know the branch

    def test_dry_run_starts_nothing(self):
        with mock.patch.object(start, "preflight", return_value=([], {}, ["fine"])), mock.patch.object(start, "play") as play, \
                mock.patch.object(start, "clipboard") as clip, contextlib.redirect_stdout(io.StringIO()) as text:
            self.assertEqual(0, start.main([]))
        play.assert_not_called()
        clip.assert_not_called()
        self.assertIn("no game was started", text.getvalue())

    def test_a_refusal_is_told_and_starts_nothing(self):
        with mock.patch.object(start, "preflight", return_value=(["Minecraft is already running"], {}, [])), mock.patch.object(start, "play") as play, \
                mock.patch.object(start.run_local, "classpath"), mock.patch.object(start.run_local, "mods"), \
                mock.patch.object(start, "clipboard", return_value=True) as clip, contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(1, start.main(["--run"]))
        play.assert_not_called()
        self.assertIn("Minecraft is already running", clip.call_args[0][0])
        self.assertIn("No game was started", clip.call_args[0][0])

    def test_a_full_run_with_a_made_up_game(self):
        order = []
        def play(name, setup, props, extra, out, world, hud):
            order.append(name)
            out.mkdir(parents=True)
            (out / "run.json").write_text(json.dumps({"exitCode": 0, "ended": "exited", "crashReports": []}))
            (out / "vesper-start.json").write_text(json.dumps({"allSteps": True, "steps": ["a"]}))
            if name == "vulkan":
                (out / "vesper-engine.json").write_text(json.dumps({"modules": {"vkgame": Result.ON}}))
        hud = self.dir / "hud.jar"
        hud.write_text("x")
        lock = contextlib.nullcontext()
        with mock.patch.object(start, "CACHE", self.dir), mock.patch.object(start, "preflight", return_value=([], {"opengl": [], "vulkan": []}, [])), \
                mock.patch.object(start, "play", play), mock.patch.object(start, "exclusive", return_value=lock), \
                mock.patch.object(start, "refuse_if_playing"), mock.patch.object(start, "compare"), \
                mock.patch.object(start.run_local, "ensure_no_test_instance"), mock.patch.object(start.run_local, "get"), \
                mock.patch.object(start.run_local, "classpath"), mock.patch.object(start.run_local, "mods"), \
                mock.patch.object(start, "clipboard", return_value=True) as clip, contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(start.PICTURES_DIFFER, start.main(["--run", "--hud", str(hud)]))   # nothing was compared here
        self.assertEqual(["opengl", "vulkan"], order)
        self.assertIn("RAN ON VULKAN", clip.call_args[0][0])
        self.assertEqual(1, len(list(self.dir.glob("vulkan-start/*/result.txt"))))


class Jars(Folder):
    def test_picture_list_is_the_drivers(self):
        source = (start.HERE / "driver/StartDriver.java").read_text(encoding="utf-8")
        self.assertEqual(start.PICTURES, re.findall(r'add\("([a-z-]+)",[\d.]+,true,', source))

    def test_no_build_script_knows_the_sodium_part(self):
        root = start.BASE.parent.parent
        files = [*(start.TOOLS.glob("*.sh")), *(start.TOOLS.glob("*.py")), *root.glob(".github/workflows/*.yml")]
        self.assertGreater(len(files), 5)
        for f in files:
            text = f.read_text(encoding="utf-8")
            self.assertFalse("sodium-vulkan" in text or "sodiumvk" in text or "vulkan-start" in text, f)

    def test_a_vesper_jar_with_the_sodium_part_is_refused(self):
        jar = self.dir / "hud.jar"
        with zipfile.ZipFile(jar, "w") as z:
            for p in (start.BASE / "hud/src/vesper/engine").glob("*.java"):
                z.writestr(f"vesper/engine/{p.stem}.class", "")
        self.assertEqual([], start.check_hud(jar))
        self.assertIn("vesper/engine/vulkan/SodiumTerrainGpu", start.sodium_classes())
        self.assertEqual(len(list(start.SODIUM_PART.rglob("*.java"))), len(start.sodium_classes()))
        # Each class of the folder alone, whatever its package, one inside another class, and one the folder does not have any more.
        for name in (*start.sodium_classes(), "vesper/engine/vulkan/SodiumTerrainGpu$1", "vesper/engine/sodiumvk/Old"):
            bad = self.dir / "bad.jar"
            shutil.copy2(jar, bad)
            with zipfile.ZipFile(bad, "a") as z:
                z.writestr(name + ".class", "")
            problems = start.check_hud(bad)
            self.assertEqual(1, len(problems), name)
            self.assertIn(name, problems[0])
        self.assertEqual(1, len(start.check_hud(self.dir / "none.jar")))
        with mock.patch.object(start, "SODIUM_PART", self.dir / "none"):
            self.assertIn("cannot be checked", start.check_hud(jar)[0])    # no list is no permission

    @unittest.skipUnless(READY, "needs the game's classes in the dev cache")
    def test_driver_jar(self):
        with zipfile.ZipFile(start.build_driver(self.dir)) as jar:
            names = set(jar.namelist())
            self.assertEqual("vesper_start_driver", json.loads(jar.read("fabric.mod.json"))["id"])
            mixins = json.loads(jar.read("startdriver.mixins.json"))
            for m in mixins["client"]:
                self.assertIn(mixins["package"].replace(".", "/") + f"/{m}.class", names)
            # vkgame refuses mods that call OpenGL (GlScan), this one included.
            for n in names:
                self.assertNotIn(b"org/lwjgl/opengl/", jar.read(n))

    @unittest.skipUnless(READY and SODIUM.is_file(), "needs the game's classes and Sodium in the dev cache")
    def test_sodium_jar(self):
        classes = self.dir / "hud"
        src = start.BASE / "hud/src"
        start.javac([src / "vesper/engine/VkSodium.java", *sorted((src / "vesper/engine/vulkan").glob("*.java"))], classes,
                    start.game_classes(), "-sourcepath", str(src))
        jar = start.build_sodium_part(self.dir, classes)
        # vkgame's own two scans, on both test jars: a hit would send the start back to OpenGL.
        both = self.dir / "both"
        both.mkdir()
        shutil.copy2(jar, both)
        shutil.copy2(start.build_driver(self.dir), both)
        start.javac([start.TOOLS / "start-probe/ModList.java"], self.dir / "scan", [classes])
        path = [self.dir / "scan", classes, start.run_local.HUD_CACHE / "libs" / "*"]
        scan = subprocess.run(["java", "-cp", os.pathsep.join(map(str, path)), "ModList", str(both)],
                              capture_output=True, text=True, timeout=60)
        self.assertIn("2 jars", scan.stdout, scan.stderr)
        self.assertIn("call OpenGL: 0", scan.stdout)
        self.assertIn("bring shaders: 0", scan.stdout)
        self.assertIn("TEST-ONLY", jar.name)
        with zipfile.ZipFile(jar) as z:
            names = z.namelist()
            meta = json.loads(z.read("fabric.mod.json"))
        self.assertIn("vesper/engine/sodiumvk/SodiumDevice.class", names)
        self.assertIn("vesper/engine/vulkan/SodiumTerrainGpu.class", names)
        self.assertEqual({"minecraft", "sodium", "vesperhud"}, set(meta["depends"]))
        # Nothing of Sodium, and none of the classes that are in vesper-hud.jar already.
        for n in names:
            self.assertTrue(n == "fabric.mod.json" or n.startswith("vesper/engine/sodiumvk/") or n.startswith("vesper/engine/vulkan/SodiumTerrainGpu"), n)

    @unittest.skipUnless(shutil.which("javac"), "needs javac")
    def test_compare(self):
        for side in ("opengl", "vulkan"):
            (self.dir / side).mkdir()
        shade = lambda x, y: (x, y, 50)
        png(self.dir / "opengl/blocks.png", 100, 50, shade)
        png(self.dir / "vulkan/blocks.png", 100, 50, lambda x, y: (x + 5, y, 50))                      # rounding: not counted
        png(self.dir / "opengl/water.png", 100, 50, shade)
        png(self.dir / "vulkan/water.png", 100, 50, lambda x, y: (255, y, 50) if x < 10 else (x, y, 50))   # 10 of 100 columns
        png(self.dir / "opengl/mobs.png", 100, 50, shade)
        png(self.dir / "vulkan/mobs.png", 100, 50, lambda x, y: (0, 0, 0))
        png(self.dir / "opengl/hud.png", 100, 50, shade)
        png(self.dir / "vulkan/hud.png", 90, 50, shade)
        png(self.dir / "opengl/night.png", 100, 50, shade)
        start.javac([start.HERE / "Compare.java"], self.dir / "compare", ["."])
        start.compare(self.dir, self.dir)
        rows = {n: (bad, share) for n, bad, share in start.pictures(self.dir)}
        self.assertEqual(start.PICTURES, list(rows))
        self.assertEqual((None, 0), rows["blocks"])
        self.assertEqual((None, 0.1), rows["water"])
        self.assertIn("one single colour on Vulkan", rows["mobs"][0])
        self.assertIn("100x50 on OpenGL, 90x50 on Vulkan", rows["hud"][0])
        self.assertEqual("no Vulkan picture", rows["night"][0])
        self.assertEqual("no OpenGL picture", rows["chat"][0])
        self.assertTrue((self.dir / "compared/water.png").is_file())


if __name__ == "__main__":
    unittest.main()
