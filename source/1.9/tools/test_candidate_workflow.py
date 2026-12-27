"""Run with: python3 source/1.9/tools/test_candidate_workflow.py
Reads .github/workflows/candidate-22.yml as text: only by hand, read access only, nothing that publishes,
and every repository file, job and artifact it names exists. It does not run the workflow."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[3]
WORKFLOWS = ROOT / ".github/workflows"
TEXT = (WORKFLOWS / "candidate-22.yml").read_text(encoding="utf-8")
CODE = "\n".join(line for line in TEXT.splitlines() if not line.lstrip().startswith("#"))
# Everything that could change a release, a tag or a branch, or hand the build to another service.
PUBLISHING = re.compile(r"\bgh\s+(release|api|workflow|pr|repo)\b|git\s+(push|tag|commit)\b|softprops|action-gh-release"
                        r"|create-release|upload-release|api\.github\.com|uploads\.github|deploy-pages|\bsecrets\."
                        r"|curl[^\n]*(\s-X|--request|\s-T|--upload|\s-F|\s-d\s|--data)")


def section(name):
    return re.search(rf"^{name}:\n((?:[ #].*\n|\n)*)", TEXT, re.M)[1]


def jobs(text=TEXT):
    body = text[text.index("\njobs:\n") + 7:]
    parts = re.split(r"^  ([a-z][a-z-]*):\n", body, flags=re.M)
    return dict(zip(parts[1::2], parts[2::2]))


class CandidateWorkflow(unittest.TestCase):
    def test_only_by_hand(self):
        self.assertEqual(["workflow_dispatch"], re.findall(r"^  ([a-z_]+):", section("on"), re.M))

    def test_read_access_only(self):
        self.assertEqual("  contents: read\n", section("permissions"))
        self.assertEqual(1, len(re.findall(r"\bpermissions:", CODE)))
        self.assertNotRegex(CODE, r":\s*write\b|write-all")

    def test_nothing_publishes(self):
        self.assertIsNone(PUBLISHING.search(CODE))
        # The pattern finds the publishing steps of the other workflows.
        for name in ("preview-22.yml", "release-21.yml"):
            self.assertIsNotNone(PUBLISHING.search((WORKFLOWS / name).read_text(encoding="utf-8")), name)

    def test_candidate_inputs(self):
        patch = ROOT / "source/1.9/rc/version-2.2.patch"
        self.assertNotIn(b"\r", patch.read_bytes())
        self.assertIn("source/1.9/rc/version-2.2.patch text eol=lf", (ROOT / ".gitattributes").read_text())
        engine = (ROOT / "source/1.9/src/Engine.java").read_text(encoding="utf-8")
        self.assertRegex(engine, r"if\(installed!=null\)\{\s*if\(!vesperHud\(dst\)\).*?\n\s*backupHud\(p,dst,installed\);")

    def test_private_only(self):
        self.assertNotIn("accept_public_artifacts", TEXT)
        self.assertIn('test "$VISIBILITY" = private ||', jobs()["start"])
        everything = jobs()
        start = everything.pop("start")
        self.assertIn("github.event.repository.visibility", start)
        self.assertNotIn("upload-artifact", start)
        for name, body in everything.items():
            self.assertRegex(body, r"(?m)^    needs: ", name)

    def test_mobile_is_optional(self):
        self.assertRegex(section("on"), r"mobile:\n(?:        .*\n)*?        default: false\n")
        for name in ("mobile-content", "mobile"):
            self.assertRegex(jobs()[name], r"\A    if: inputs\.mobile\n")

    def test_names_exist(self):
        for path in set(re.findall(r"(?<![\w/.])(?:source/1\.9|mobile)/[\w./-]+\.(?:py|sh|java|mjs|cjs|tsv|patch)", CODE)):
            self.assertTrue((ROOT / path).is_file(), path)
        everything = jobs()
        for name, body in everything.items():
            for needed in re.search(r"^    needs: \[?([^\]\n]+)", body, re.M)[1].split(", ") if name != "start" else ():
                self.assertIn(needed, everything, name)
        uploads, downloads = (set(re.findall(rf"uses: actions/{kind}-artifact@v4\n(?:        if: .*\n)?        with:\n"
                                             r"          name: (\S+)", CODE)) for kind in ("upload", "download"))
        self.assertTrue(downloads <= uploads, downloads - uploads)
        for name in uploads:
            self.assertRegex(name, r"^(build-|Vesper-2\.2-candidate-)")
        for test in re.findall(r"\b([A-Z]\w+Test)\b", CODE):
            self.assertTrue((ROOT / f"source/1.9/tests/{test}.java").is_file(), test)

    def test_runtime_revisions_match_prepare(self):
        prepare = (ROOT / "mobile/native/prepare.py").read_text(encoding="utf-8")
        self.assertEqual(set(re.findall(r"\b[0-9a-f]{40}\b", prepare)), set(re.findall(r"\b[0-9a-f]{40}\b", CODE)))

    def test_previews_run_the_update_test(self):
        preview = jobs((WORKFLOWS / "preview-22.yml").read_text(encoding="utf-8"))["compile"]
        for body in (preview, jobs()["compile"]):
            fetch = body.index("refs/tags/v2.1:refs/tags/v2.1")
            self.assertGreater(body.index("test-launcher.sh"), fetch)
        self.assertIn("test-launcher.sh UpgradeTest", preview)

    def test_plain_yaml(self):
        try:
            import yaml
        except ImportError:
            self.skipTest("PyYAML is not installed")
        for name in ("candidate-22.yml", "preview-22.yml"):
            loaded = yaml.safe_load((WORKFLOWS / name).read_text(encoding="utf-8"))
            for job in loaded["jobs"].values():
                self.assertTrue(job["runs-on"] and all(("run" in s) != ("uses" in s) for s in job["steps"]))


if __name__ == "__main__":
    unittest.main()
