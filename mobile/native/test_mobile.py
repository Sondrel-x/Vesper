"""Run with: python3 mobile/native/test_mobile.py
Fixtures only: no download, no Android or iOS build. Covers the desktop HUD on its way into the mobile
packages and whether the names the mobile code uses still exist in the desktop sources."""
import contextlib
import csv
import hashlib
from io import BytesIO
import json
from pathlib import Path
import re
import sys
import tempfile
from types import SimpleNamespace
import unittest
from unittest import mock
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
MOBILE = HERE.parent
ROOT = MOBILE.parent
sys.path[:0] = [str(HERE), str(MOBILE)]
try:
    import PIL  # noqa: F401
except ImportError:  # only the drawn icons need it
    sys.modules["PIL"] = SimpleNamespace(Image=None, ImageDraw=None, ImageFont=None)
import build
import defaults
import desktop_content
import package_content
import prepare
import shared_hud

DESKTOP = ROOT / "source/1.9"
SOURCES = DESKTOP / "hud/src"
RESOURCES = DESKTOP / "hud/resources"


def zipped(files):
    data = BytesIO()
    with ZipFile(data, "w") as archive:
        for name, content in files.items():
            archive.writestr(name, content)
    return data.getvalue()


def hud_jar(without=(), mod_id="vesperhud"):
    files = {"fabric.mod.json": json.dumps({"id": mod_id, "mixins": ["vesper-hud.mixins.json", "vesper-engine.mixins.json"], "entrypoints": {"client": ["vesper.engine.EngineReport"]}}), "vesper-hud.mixins.json": "{}", "vesper/engine/EngineReport.class": "x", **{name: "x" for name in shared_hud.REQUIRED}}
    return zipped({name: data for name, data in files.items() if name not in without})


def catalog_rows():
    with (DESKTOP / "resources/catalog.tsv").open(encoding="utf-8") as rows:
        return [row for row in csv.reader(rows, delimiter="\t") if len(row) > 5]


class DesktopNames(unittest.TestCase):
    """The mobile code against the desktop sources of this checkout."""

    def test_required_files_come_from_the_desktop_sources(self):
        for name in shared_hud.REQUIRED:
            if name.endswith(".class"):
                self.assertTrue((SOURCES / name).with_suffix(".java").is_file(), name)
            elif not name.startswith("assets/vesper/cosmetics/"):
                self.assertTrue((RESOURCES / name).is_file(), name)
        # Baked, so not in the repository: the names must be in the script that writes them.
        bake = (DESKTOP / "art/cosmetics/bake.py").read_text(encoding="utf-8")
        self.assertIn("OUT / 'catalog.json'", bake)
        self.assertIn("OUT / 'models/cape.vcm'", bake)
        self.assertEqual("vesperhud", json.loads((RESOURCES / "fabric.mod.json").read_text(encoding="utf-8"))["id"])

    def test_menu_uses_existing_hud_screens(self):
        found = set()
        for source in (MOBILE / "menu/src/main/java").rglob("*.java"):
            for name in re.findall(r"^import ((?:vesper|sonder)\.[\w.]+);", source.read_text(encoding="utf-8"), re.M):
                found.add(name)
                code = (SOURCES / (name.replace(".", "/") + ".java"))
                self.assertTrue(code.is_file(), f"{source.name} imports {name}")
                self.assertRegex(code.read_text(encoding="utf-8"), r"public " + name.split(".")[-1] + r"\(\)")
        self.assertEqual({"vesper.hud.Menu", "vesper.cosmetics.WardrobeScreen"}, found)
        menu = json.loads((MOBILE / "menu/src/main/resources/fabric.mod.json").read_text(encoding="utf-8"))
        self.assertIn("vesperhud", menu["depends"])
        self.assertIn("desktop-content/" + shared_hud.SOURCE, (MOBILE / "menu/build.gradle").read_text(encoding="utf-8"))

    def test_both_apps_replace_the_installed_hud(self):
        for name in ("native/android.patch", "native/ios.patch", "profiles/VesperProfileSeed.h"):
            text = (MOBILE / name).read_text(encoding="utf-8")
            self.assertIn("mods/" + shared_hud.INSTALLED, text, name)
            self.assertNotIn(shared_hud.SOURCE, text, name)

    def test_every_mobile_mod_is_in_the_catalog(self):
        slugs = [row[1] for row in catalog_rows()]
        for slug in defaults.DEFAULT_MODS | defaults.OPTIONAL_MODS:
            self.assertEqual(1, slugs.count(slug), slug)

    def test_version_patch_still_fits(self):
        """Each hunk of rc/version-2.2.patch matches its file once, before or after it was applied."""
        text = (DESKTOP / "rc/version-2.2.patch").read_text(encoding="utf-8")
        hunks = 0
        for part in text.split("diff --git ")[1:]:
            target = (ROOT / re.search(r"^\+\+\+ b/(.+)$", part, re.M)[1]).read_text(encoding="utf-8")
            for header, body in re.findall(r"^@@ -\d+,(\d+) .*?@@.*\n((?:.*\n)*?)(?=@@|-- ?\n|\Z)", part, re.M):
                lines = [line or " " for line in body.splitlines()]
                # Trailing lines after the counted ones belong to the mail, not to the hunk.
                old, new, left = [], [], int(header)
                for line in lines:
                    if left == 0 and not line.startswith("+"):
                        break
                    if line[0] != "+":
                        old.append(line[1:])
                        left -= 1
                    if line[0] != "-":
                        new.append(line[1:])
                self.assertEqual(0, left)
                self.assertEqual(1, target.count("\n".join(old)) + target.count("\n".join(new)), "\n".join(old))
                hunks += 1
        self.assertEqual(4, hunks)


class Packaging(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.assets = self.root / "source/1.9/resources"
        self.assets.mkdir(parents=True)
        self.content = self.root / "mobile/desktop-content"

    def test_hud_check(self):
        jar = self.root / "hud.jar"
        jar.write_bytes(hud_jar())
        shared_hud.check(jar)
        for name in shared_hud.REQUIRED:
            jar.write_bytes(hud_jar(without=[name]))
            with self.assertRaisesRegex(ValueError, re.escape(name)):
                shared_hud.check(jar)
        jar.write_bytes(hud_jar(mod_id="sonderhud"))
        with self.assertRaisesRegex(ValueError, "Not the Vesper HUD"):
            shared_hud.check(jar)

    def test_profile_pack(self):
        """mobile/build.py from start to finish, with made-up mods instead of downloads."""
        jars, rows = {}, []
        for slug in sorted(defaults.DEFAULT_MODS) + ["not-for-mobile"]:
            url = "https://example.invalid/" + slug
            jars[url] = zipped({"fabric.mod.json": json.dumps({"id": slug})})
            rows.append("\t".join(["core", slug, slug, slug + ".jar", hashlib.sha512(jars[url]).hexdigest(), url, ""]))
        (self.assets / "catalog.tsv").write_text("\n".join(rows) + "\n", encoding="utf-8")
        output = self.root / "out/Vesper.mrpack"
        with mock.patch.object(build, "ASSETS", self.assets), \
                mock.patch.object(build, "summary", lambda *_: "Sodium notice"), \
                mock.patch.object(build.subprocess, "check_output", lambda command, **_: jars[command[-1]]):
            (self.assets / "vesper-hud.jar").write_bytes(hud_jar(without=["vesper/hud/Menu.class"]))
            with self.assertRaisesRegex(ValueError, "Build the desktop HUD"):
                build.build(output)
            self.assertFalse(output.exists())
            (self.assets / "vesper-hud.jar").write_bytes(hud_jar())
            build.build(output)
        with ZipFile(output) as pack:
            self.assertEqual({"modrinth.index.json", "overrides/options.txt", "overrides/mods/sonder-hud.jar",
                              "overrides/vesper-licences/sodium-link.txt"}, set(pack.namelist()))
            with ZipFile(BytesIO(pack.read("overrides/mods/sonder-hud.jar"))) as hud:
                mod = json.loads(hud.read("fabric.mod.json"))
                self.assertNotIn("entrypoints", mod)
                self.assertEqual(["vesper-hud.mixins.json"], mod["mixins"])
                self.assertNotIn("vesper/engine/EngineReport.class", hud.namelist())
                self.assertTrue(set(shared_hud.REQUIRED) <= set(hud.namelist()))
            index = json.loads(pack.read("modrinth.index.json"))
        self.assertEqual({f"mods/{slug}.jar" for slug in defaults.DEFAULT_MODS}, {f["path"] for f in index["files"]})
        self.assertEqual(build.VERSION, index["versionId"])

    def test_shared_content(self):
        (self.assets / "catalog.tsv").write_text("catalog", encoding="utf-8")
        with mock.patch.object(desktop_content, "ROOT", self.root), \
                mock.patch.object(desktop_content, "OUTPUT", self.content):
            (self.assets / "vesper-hud.jar").write_bytes(hud_jar(without=["assets/vesper/cosmetics/catalog.json"]))
            with self.assertRaisesRegex(ValueError, "Build the desktop HUD"):
                desktop_content.stage_shared()
            self.assertFalse(self.content.exists())
            (self.assets / "vesper-hud.jar").write_bytes(hud_jar())
            desktop_content.stage_shared()
        self.assertEqual({"vesper-hud.jar", "catalog.tsv"}, {path.name for path in self.content.iterdir()})

    def test_app_payload(self):
        """prepare.py up to the point where it patches the real runtime."""
        self.content.mkdir(parents=True)
        (self.content / "vesper-hud.jar").write_bytes(hud_jar())
        for name in ("vesper-mobile-ui.jar", "vesper-mobile-menu.jar"):
            (self.content / name).write_bytes(b"jar")
        for name in ("resourcepacks", "shaderpacks"):
            (self.content / name).mkdir()
        jars, rows = {"https://meta.fabricmc.net/v2/versions/loader/1.21.11/0.19.5/profile/json":
                      json.dumps({"id": prepare.VERSION}).encode()}, []
        for slug in sorted(defaults.DEFAULT_MODS | defaults.OPTIONAL_MODS):
            url = "https://example.invalid/" + slug
            jars[url] = zipped({"fabric.mod.json": json.dumps({"id": slug})})
            rows.append("\t".join(["core", slug, slug, slug + ".jar", hashlib.sha512(jars[url]).hexdigest(), url, ""]))
        (self.content / "catalog.tsv").write_text("\n".join(rows) + "\n", encoding="utf-8")
        (self.root / "mobile/options.txt").write_text("maxFps:60\n", encoding="utf-8")

        class Patched(Exception):
            pass

        def stop(command, **_):
            self.assertIn("apply", command)
            raise Patched

        with mock.patch.object(prepare, "MOBILE", self.root / "mobile"), \
                mock.patch.object(prepare, "brand_launcher"), \
                mock.patch.object(prepare, "download", jars.__getitem__), \
                mock.patch.object(prepare.subprocess, "check_output", lambda *_, **__: prepare.REVISIONS["ios"]), \
                mock.patch.object(prepare.subprocess, "run", stop), contextlib.suppress(Patched):
            prepare.stage("ios", self.root / "runtime")
        mods = self.root / "runtime/Natives/resources/vesper/mods"
        self.assertEqual({"sonder-hud.jar", "vesper-mobile-ui.jar", "vesper-mobile-menu.jar",
                          *(slug + ".jar" for slug in defaults.DEFAULT_MODS)}, {path.name for path in mods.iterdir()})
        package_content.check_hud(mods, self.content)

        (mods / "vesper-hud.jar").write_bytes(hud_jar())
        with self.assertRaisesRegex(ValueError, "beside the old one"):
            package_content.check_hud(mods, self.content)
        (mods / "vesper-hud.jar").unlink()
        (mods / "sonder-hud.jar").write_bytes(hud_jar() + b"changed")
        with self.assertRaisesRegex(ValueError, "not the desktop HUD"):
            package_content.check_hud(mods, self.content)


if __name__ == "__main__":
    unittest.main()
