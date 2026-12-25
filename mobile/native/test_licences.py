"""Run with: python3 mobile/native/test_licences.py
Most tests use made-up jars. PinnedJar checks the real Sodium jar and is skipped without it.
Set VESPER_SODIUM_JAR to its path, or keep it in ~/.cache/vesper-dev/mods."""
import hashlib
from io import BytesIO
import json
import os
from pathlib import Path
import tempfile
import unittest
from zipfile import ZipFile

import licences

NAME = "sodium-fabric-test.jar"
TITLE, *SECTIONS = licences.HEADINGS
TEXT = (f"# {TITLE}\n\n<test stand-in, not the licence>\nRequired Notice: Test & Co\n"
        + "".join(f"\n## {name}\n\n{'filler ' * 40}\n" for name in SECTIONS))
SOURCE = licences.MOBILE / "profiles/content.html"


def make_jar(files, mod_id="sodium"):
    data = BytesIO()
    with ZipFile(data, "w") as archive:
        archive.writestr("fabric.mod.json", json.dumps({
            "id": mod_id, "version": "test", "license": "Test-Licence",
            "authors": ["Ada", {"name": "Grace"}], "contact": {"sources": "https://example.invalid/"}}))
        for name, content in files.items():
            archive.writestr(name, content)
    return data.getvalue()


class LicenceText(unittest.TestCase):
    """Needs no temporary directory."""
    def text(self, files):
        return licences.licence_text(make_jar(files), NAME, Path("no-reviewed-copy"))

    def test_title_with_unrelated_text_is_rejected(self):
        other = "Some other licence.\n" * 300
        for files in ({"NOTICE": "Uses PolyForm Shield License 1.0.0", "LICENSE-other": other},
                      {"NOTICE": TITLE, "LICENSE-other": other},
                      {"LICENSE.md": TITLE + "\n" + other}):
            with self.assertRaisesRegex(ValueError, "No PolyForm Shield"):
                self.text(files)

    def test_incomplete_text_is_rejected(self):
        for name in SECTIONS:
            with self.subTest(missing=name):
                self.assertFalse(licences.is_full_licence(TEXT.replace(f"## {name}\n", "") + "filler " * 40))
        self.assertFalse(licences.is_full_licence("\n".join(licences.HEADINGS) + "\n" + "filler " * 1000))
        self.assertFalse(licences.is_full_licence(TEXT.replace("filler ", "x ")))

    def test_full_text_keeps_separate_notices(self):
        shipped = self.text({"LICENSE.md": TEXT.replace("\n", "\r\n"), "NOTICE": "Required Notice: Extra"})
        self.assertIn(TEXT.strip(), shipped)
        self.assertIn("Required Notice: Extra", shipped)


class PinnedJar(unittest.TestCase):
    def test_pinned_sodium_carries_its_licence(self):
        pin = licences.sodium_pin()
        given = os.environ.get("VESPER_SODIUM_JAR")
        path = Path(given) if given else Path.home() / ".cache/vesper-dev/mods" / pin["name"]
        if not given and not path.is_file():
            self.skipTest("The pinned Sodium jar is not on this machine")
        jar = path.read_bytes()
        licences.summary(jar, pin, "")  # refuses any jar but the pinned one
        licences.licence_text(jar, pin["name"], Path("no-reviewed-copy"))


class Licences(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.payload = self.root / "vesper"
        (self.payload / "mods").mkdir(parents=True)
        self.target = self.root / "vesper-content.html"
        self.options = {"catalog": self.root / "catalog.tsv", "reviewed": self.root / "reviewed"}

    def bundle(self, jar, name=NAME):
        (self.payload / "mods" / name).write_bytes(jar)
        self.options["catalog"].write_text("\t".join(
            ["core", "sodium", "PROJECT", NAME, hashlib.sha512(jar).hexdigest(), "https://example.invalid/jar", ""]))

    def stage(self):
        texts = licences.notices(self.payload, **self.options)
        (self.payload / licences.FOLDER).mkdir(exist_ok=True)
        for name, text in texts.items():
            (self.payload / licences.FOLDER / name).write_bytes(text.encode())
        self.target.write_bytes(licences.page(SOURCE, texts))

    def check(self):
        licences.check(self.payload, SOURCE, self.target, **self.options)

    def test_notice_is_packaged_and_shown(self):
        self.bundle(make_jar({"LICENSE.md": TEXT}))
        self.stage()
        self.check()
        html = self.target.read_text(encoding="utf-8")
        self.assertIn("Authors: Ada, Grace", html)
        self.assertIn("Required Notice: Test &amp; Co", html)
        self.assertNotIn("<test stand-in", html)

    def test_missing_text_fails_until_reviewed_copy_exists(self):
        self.bundle(make_jar({"NOTICE": "Uses PolyForm Shield 1.0.0"}))
        with self.assertRaisesRegex(ValueError, "No PolyForm Shield"):
            self.stage()
        self.options["reviewed"].mkdir()
        (self.options["reviewed"] / "sodium-fabric-test.txt").write_text(TEXT)
        self.stage()
        self.check()

    def test_missing_notice_file_fails(self):
        self.bundle(make_jar({"LICENSE": TEXT}))
        self.stage()
        next((self.payload / licences.FOLDER).iterdir()).unlink()
        with self.assertRaisesRegex(ValueError, "without its licence notice"):
            self.check()

    def test_unfilled_screen_fails(self):
        self.bundle(make_jar({"LICENSE": TEXT}))
        self.stage()
        self.target.write_bytes(SOURCE.read_bytes())
        with self.assertRaisesRegex(ValueError, "screen does not show"):
            self.check()

    def test_modified_renamed_and_nested_copies_fail(self):
        jar = make_jar({"LICENSE": TEXT})
        self.bundle(jar)
        (self.payload / "mods" / NAME).write_bytes(make_jar({"LICENSE": TEXT, "extra": "x"}))
        with self.assertRaisesRegex(ValueError, "not the unmodified"):
            self.stage()
        (self.payload / "mods" / NAME).unlink()
        for data in (jar, make_jar({"META-INF/jars/inner.jar": jar}, "other")):
            self.bundle(data, "other.jar")
            with self.assertRaisesRegex(ValueError, "Unexpected copy"):
                self.stage()

    def test_without_sodium_no_notice_is_needed(self):
        self.stage()
        self.check()


if __name__ == "__main__":
    unittest.main()
