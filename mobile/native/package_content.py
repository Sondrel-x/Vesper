"""Package a content-only Android update and check both deliverables against the staged files."""
from pathlib import Path
import sys
from zipfile import ZIP_DEFLATED, ZipFile

ROOT = Path("runtime/app_pojavlauncher/src/main/assets/vesper")


def update_android(base, output):
    with ZipFile(base) as original, ZipFile(output, "w") as updated:
        if "assets/vesper/mods/sonder-hud.jar" not in original.namelist():
            raise ValueError("Expected a native Vesper Mobile APK")
        for info in original.infolist():
            if info.filename.startswith(("assets/vesper/", "META-INF/")):
                if info.filename.startswith("assets/vesper/") or info.filename.upper().endswith((".SF", ".RSA", ".DSA", ".EC", "/MANIFEST.MF")):
                    continue
            updated.writestr(info, original.read(info))
        for path in sorted(ROOT.rglob("*")):
            if path.is_file():
                updated.write(path, "assets/vesper/" + path.relative_to(ROOT).as_posix(), ZIP_DEFLATED)


def verify(platform):
    android = platform == "android"
    package = Path("Vesper-Mobile.apk" if android else "Vesper-Mobile.ipa")
    root = ROOT if android else Path("runtime/Natives/resources/vesper")
    with ZipFile(package) as archive:
        suffix = "/vesper/mods/sonder-hud.jar"
        matches = [name for name in archive.namelist() if name.endswith(suffix)]
        if len(matches) != 1:
            raise ValueError("Expected one bundled Vesper HUD")
        prefix = matches[0][:-len("mods/sonder-hud.jar")]
        for path in root.rglob("*"):
            if path.is_file() and archive.read(prefix + path.relative_to(root).as_posix()) != path.read_bytes():
                raise ValueError("Packaged content mismatch: " + str(path))
        print("Checked all staged Vesper assets in", package)


if __name__ == "__main__":
    if sys.argv[1] == "--verify":
        verify(sys.argv[2])
    else:
        update_android(*sys.argv[1:])
