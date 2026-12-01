"""Package a content-only Android update and check both deliverables against the staged files."""
from io import BytesIO
import json
from pathlib import Path
import sys
from urllib.request import urlopen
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


def check_mods(root):
    provided = {"minecraft", "java", "fabricloader"}
    dependencies = {}

    def inspect(jar):
        if "fabric.mod.json" not in jar.namelist():
            return
        mod = json.loads(jar.read("fabric.mod.json"))
        provided.add(mod["id"])
        provided.update(mod.get("provides", []))
        dependencies[mod["id"]] = set(mod.get("depends", {}))
        for nested in mod.get("jars", []):
            with ZipFile(BytesIO(jar.read(nested["file"]))) as child:
                inspect(child)

    profile_path, = (root / "versions").glob("*/*.json")
    profile = json.loads(profile_path.read_text())
    loader, = [lib for lib in profile["libraries"] if lib["name"].startswith("net.fabricmc:fabric-loader:")]
    group, artifact, version = loader["name"].split(":")
    maven_path = f"{group.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}.jar"
    with urlopen(loader["url"].rstrip("/") + "/" + maven_path, timeout=60) as response:
        with ZipFile(BytesIO(response.read())) as jar:
            inspect(jar)

    for path in (root / "mods").glob("*.jar"):
        with ZipFile(path) as jar:
            inspect(jar)
    for mod, required in dependencies.items():
        if required - provided:
            raise ValueError(f"{mod} needs missing dependencies: {sorted(required - provided)}")
    library = root / "vesper-library"
    entries = (library / "catalog.properties").read_text().splitlines()
    if len(entries) != len(list(library.glob("*.jar"))):
        raise ValueError("Performance catalog does not match the packaged mods")
    for entry in entries:
        slug, filename = entry.split("=", 1)
        if not slug or not (library / filename).is_file():
            raise ValueError(entry)


def verify(platform):
    android = platform == "android"
    package = Path("Vesper-Mobile.apk" if android else "Vesper-Mobile.ipa")
    root = ROOT if android else Path("runtime/Natives/resources/vesper")
    check_mods(root)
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
    if sys.argv[1] == "--mods":
        check_mods(Path(sys.argv[2]))
    elif sys.argv[1] == "--verify":
        verify(sys.argv[2])
    else:
        update_android(*sys.argv[1:])
