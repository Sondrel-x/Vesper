"""Run with: python3 mobile/native/test_licences.py
Most tests use made-up jars with their own pinned hash. PinnedJar checks the real Sodium jar.
Set VESPER_SODIUM_JAR to its path, or keep it in ~/.cache/vesper-dev/mods. With the variable set,
a missing jar is a failure. Without it, PinnedJar is skipped. prepare.py always sets it."""
import hashlib
from io import BytesIO
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest import mock
from zipfile import ZipFile

import licences

NAME = "sodium-fabric-test.jar"
STEM = "sodium-fabric-test"
TITLE, *SECTIONS = licences.HEADINGS
TEXT = (f"# {TITLE}\n\n<test stand-in, not the licence>\nRequired Notice: Test & Co\n"
        + "".join(f"\n## {name}\n\n{'filler ' * 40}\n" for name in SECTIONS))
INVENTED = TEXT.replace("filler", "invented")  # passes the structure check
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


def pin_for(jar):
    return {"project": "PROJECT", "name": NAME, "sha512": hashlib.sha512(jar).hexdigest(),
            "url": "https://example.invalid/jar"}


class LicenceText(unittest.TestCase):
    """Needs no temporary directory."""
    def text(self, files):
        jar = make_jar(files)
        return licences.licence_files(jar, pin_for(jar))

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

    def test_exact_bytes_and_separate_notices_are_kept(self):
        windows = TEXT.replace("\n", "\r\n").encode()
        self.assertEqual({"LICENSE.md": windows, "NOTICE": b"Required Notice: Extra"},
                         self.text({"LICENSE.md": windows, "NOTICE": "Required Notice: Extra"}))

    def test_wrong_hash_is_refused_before_reading(self):
        pin = pin_for(make_jar({"LICENSE.md": TEXT}))
        for jar in (make_jar({"LICENSE.md": INVENTED}), b"not even a zip"):
            for read in (lambda: licences.licence_files(jar, pin), lambda: licences.summary(jar, pin, "")):
                with self.assertRaisesRegex(ValueError, "not the unmodified pinned jar"):
                    read()


class PinnedJar(unittest.TestCase):
    def test_pinned_sodium_carries_its_licence(self):
        pin = licences.sodium_pin()
        given = os.environ.get("VESPER_SODIUM_JAR")
        path = Path.home() / ".cache/vesper-dev/mods" / pin["name"] if given is None else Path(given)
        if given is None and not path.is_file():
            self.skipTest("The pinned Sodium jar is not on this machine")
        self.assertTrue(path.is_file(), f"VESPER_SODIUM_JAR is not a file: {given!r}")
        jar = path.read_bytes()
        licences.summary(jar, pin, "")
        for name, data in licences.licence_files(jar, pin).items():
            print(f"Pinned Sodium jar: {name}, {len(data)} bytes, SHA-256 {hashlib.sha256(data).hexdigest()}")

    def test_missing_jar_fails_when_the_build_names_one(self):
        for value in ("", "no-such-folder/sodium.jar"):
            with mock.patch.dict(os.environ, VESPER_SODIUM_JAR=value):
                result = unittest.TestResult()
                PinnedJar("test_pinned_sodium_carries_its_licence").run(result)
            self.assertEqual((1, 0), (len(result.failures), len(result.skipped)), value)


class Licences(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.payload = self.root / "vesper"
        self.folder = self.payload / licences.FOLDER
        (self.payload / "mods").mkdir(parents=True)
        self.target = self.root / "vesper-content.html"
        self.catalog = self.root / "catalog.tsv"

    def bundle(self, jar, name=NAME):
        (self.payload / "mods" / name).write_bytes(jar)
        pin = pin_for(jar)
        self.catalog.write_text("\t".join(["core", "sodium", pin["project"], NAME, pin["sha512"], pin["url"], ""]))

    def stage(self):
        licences.stage(self.payload, SOURCE, self.target, self.catalog)

    def check(self):
        licences.check(self.payload, SOURCE, self.target, self.catalog)

    def package(self):
        """Pack the staged files as they are now, and check them the way the finished app is checked."""
        data = BytesIO()
        with ZipFile(data, "w") as archive:
            for path in self.payload.rglob("*"):
                if path.is_file():
                    archive.write(path, "assets/vesper/" + path.relative_to(self.payload).as_posix())
            archive.write(self.target, "assets/vesper-content.html")
        with ZipFile(data) as archive:
            licences.check_package(archive, "assets/vesper/", "assets/vesper-content.html", SOURCE, self.catalog)

    def refused(self, message):
        for check in (self.check, self.package):
            with self.assertRaisesRegex(ValueError, message):
                check()

    def test_notice_is_packaged_and_shown(self):
        text = TEXT.replace("\n", "\r\n").encode()
        self.bundle(make_jar({"LICENSE.md": text}))
        self.stage()
        self.check()
        self.package()
        self.assertEqual(text, (self.folder / (STEM + "-LICENSE.md")).read_bytes())
        html = self.target.read_text(encoding="utf-8")
        self.assertIn("Authors: Ada, Grace", html)
        self.assertIn("Required Notice: Test &amp; Co", html)
        self.assertNotIn("<test stand-in", html)

    def test_no_licence_in_the_jar_stops_the_build(self):
        self.bundle(make_jar({"NOTICE": "Uses PolyForm Shield 1.0.0"}))
        # Invented text with the right structure does not help, wherever it lies.
        self.folder.mkdir()
        (self.folder / (STEM + "-LICENSE.md")).write_text(INVENTED)
        (self.payload / "mods/LICENSE.md").write_text(INVENTED)
        (self.payload / "mods" / (STEM + ".txt")).write_text(INVENTED)
        with self.assertRaisesRegex(ValueError, "No PolyForm Shield"):
            self.stage()
        self.assertFalse(self.target.exists())

    def test_text_changed_after_staging_fails(self):
        self.bundle(make_jar({"LICENSE.md": TEXT}))
        self.stage()
        staged = self.folder / (STEM + "-LICENSE.md")
        for changed in (INVENTED.encode(), TEXT.replace("\n", "\r\n").encode(), TEXT.encode() + b"\n"):
            staged.write_bytes(changed)
            self.refused("differs from the pinned jar")
        staged.write_bytes(TEXT.encode())
        self.check()
        self.target.write_bytes(self.target.read_bytes().replace(b"filler", b"invented", 1))
        self.refused("screen does not show")

    def test_invented_text_next_to_the_genuine_jar_fails(self):
        self.bundle(make_jar({"LICENSE.md": TEXT}))
        self.stage()
        (self.folder / "sodium-reviewed.txt").write_text(INVENTED)
        self.refused("not from the pinned jar")
        with self.assertRaisesRegex(ValueError, "not from the pinned jar"):
            self.stage()

    def test_missing_notice_file_fails(self):
        for name in (STEM + ".txt", STEM + "-LICENSE"):
            self.bundle(make_jar({"LICENSE": TEXT}))
            self.stage()
            (self.folder / name).unlink()
            self.refused("without its licence notice")

    def test_unfilled_screen_fails(self):
        self.bundle(make_jar({"LICENSE": TEXT}))
        self.stage()
        self.target.write_bytes(SOURCE.read_bytes())
        self.refused("screen does not show")

    def test_modified_renamed_and_nested_copies_fail(self):
        jar = make_jar({"LICENSE": TEXT})
        self.bundle(jar)
        self.stage()
        (self.payload / "mods" / NAME).write_bytes(make_jar({"LICENSE": INVENTED}))
        self.refused("not the unmodified")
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
        self.package()


if __name__ == "__main__":
    unittest.main()
