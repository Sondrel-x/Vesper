import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import run_local as runner


class GameJavaTest(unittest.TestCase):
    def setUp(self):
        runner.runtime.cache_clear()
        self.addCleanup(runner.runtime.cache_clear)
        env = patch.dict(os.environ, {"VESPER_TEST_JAVA": ""})
        env.start()
        self.addCleanup(env.stop)

    def test_corrupt_cache(self):
        with tempfile.TemporaryDirectory() as tmp, patch.object(runner, "CACHE", Path(tmp)):
            folder = Path(tmp) / "java21"
            folder.mkdir()
            (folder / "zulu21.54.201-ca-jre21.0.13.1-win_x64.zip").write_bytes(b"bad")
            with patch.object(runner, "get", side_effect=AssertionError), self.assertRaisesRegex(SystemExit, "SHA-256"):
                runner.runtime()

    def test_default_and_opt_in(self):
        with patch.object(runner, "pinned_java", return_value=(None, "pinned")), patch.object(runner.subprocess, "run") as probe:
            probe.return_value.stdout = ""
            probe.return_value.stderr = 'openjdk version "21.0.13.1"'
            self.assertEqual((runner.game_java(), runner.java_feature()), ("pinned", 21))
            runner.runtime.cache_clear()
            probe.return_value.stderr = 'openjdk version "25.0.5.1"'
            with self.assertRaises(SystemExit):
                runner.runtime()
            os.environ["VESPER_TEST_JAVA"] = "custom"
            self.assertEqual((runner.game_java(), runner.java_feature()), ("custom", 25))
