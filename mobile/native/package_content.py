"""Package a content-only Android update and check both deliverables against the staged files."""
from io import BytesIO
import json
from pathlib import Path
import subprocess
import sys
import tempfile
from urllib.request import urlopen
from zipfile import ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import shared_hud

ROOT = Path("runtime/app_pojavlauncher/src/main/assets/vesper")


def check_menu(path):
    # Mixin owns its whole configured package, including subpackages.
    # Ordinary screens in that namespace crash at runtime even if javac succeeds.
    with ZipFile(path) as jar:
        config = json.loads(jar.read("vesper-mobile.mixins.json"))
        prefix = config["package"].replace(".", "/") + "/"
        declared = {prefix + name.replace(".", "/") for key in ("mixins", "client", "server")
                    for name in config.get(key, [])}
        classes = {name[:-6] for name in jar.namelist()
                   if name.startswith(prefix) and name.endswith(".class")}
        if not declared <= classes or any(name.split("$", 1)[0] not in declared for name in classes):
            raise ValueError("Unexpected classes in Vesper Mixin package: " + str(sorted(classes - declared)))
        screen = "dev/sondrel/vesperui/MobileMenu.class"
        if "dev/sondrel/vesperui/MobileVoice.class" not in jar.namelist():
            raise ValueError("Missing optional voice chat controls")
        if screen not in jar.namelist():
            raise ValueError("Missing standalone Vesper menu screen")


def check_hud(mods, content):
    """One HUD, verified against the mobile payload, under the name that installed phones already have."""
    if (mods / shared_hud.SOURCE).exists():
        raise ValueError("This HUD would be installed beside the old one: " + shared_hud.SOURCE)
    installed = mods / shared_hud.INSTALLED
    if installed.read_bytes() != shared_hud.payload(content / shared_hud.SOURCE):
        raise ValueError("The packaged HUD is not the desktop HUD")
    shared_hud.check(installed)


def check_mods(root):
    import csv, re, hashlib
    desktop = Path("source/1.9")
    from defaults import DEFAULT_MODS, OPTIONAL_MODS
    required = DEFAULT_MODS | OPTIONAL_MODS
    assert len(required) >= 16
    with (desktop / "resources/catalog.tsv").open() as catalog:
        for _,slug,_,name,digest,*_ in csv.reader(catalog, delimiter="\t"):
            if slug in required:
                assert hashlib.sha512((root / ("mods" if slug in DEFAULT_MODS else "vesper-library") / name).read_bytes()).hexdigest()==digest, slug
                required.remove(slug)
    if required: raise ValueError("Missing default performance mods: "+str(required))
    check_hud(root / "mods", Path("mobile/desktop-content"))
    print("Mobile defaults and optional choices and shared HUD verified in",root)
    import licences
    licences.check(root, licences.MOBILE / "profiles/content.html", root.parent / "vesper-content.html")
    print("Sodium licence notice verified in", root)
    check_menu(root / "mods" / "vesper-mobile-menu.jar")
    provided = {"minecraft", "java", "fabricloader"}
    dependencies = {}
    loader_requirements = {}

    def inspect(jar):
        if "fabric.mod.json" not in jar.namelist():
            return
        mod = json.loads(jar.read("fabric.mod.json"))
        provided.add(mod["id"])
        provided.update(mod.get("provides", []))
        dependencies[mod["id"]] = set(mod.get("depends", {}))
        if "fabricloader" in mod.get("depends", {}):
            loader_requirements[mod["id"]] = mod["depends"]["fabricloader"]
        for nested in mod.get("jars", []):
            with ZipFile(BytesIO(jar.read(nested["file"]))) as child:
                inspect(child)

    profile_path, = (root / "versions").glob("*/*.json")
    profile = json.loads(profile_path.read_text())
    loader, = [lib for lib in profile["libraries"] if lib["name"].startswith("net.fabricmc:fabric-loader:")]
    group, artifact, version = loader["name"].split(":")
    maven_path = f"{group.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}.jar"
    with urlopen(loader["url"].rstrip("/") + "/" + maven_path, timeout=60) as response:
        loader_bytes = response.read()
    with ZipFile(BytesIO(loader_bytes)) as jar:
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
    # Optional mods must also support the loader before they can be enabled in-game.
    for path in library.glob("*.jar"):
        with ZipFile(path) as jar:
            inspect(jar)
    with tempfile.TemporaryDirectory() as working:
        loader_jar = Path(working) / "loader.jar"
        loader_jar.write_bytes(loader_bytes)
        checker = Path(__file__).with_name("CheckLoader.java").resolve()
        subprocess.run(["javac", "-proc:none", "-cp", str(loader_jar), "-d", working, str(checker)], check=True)
        requirements = []
        for mod, constraints in sorted(loader_requirements.items()):
            alternatives = constraints if isinstance(constraints, list) else [constraints]
            requirements.extend([mod, str(len(alternatives)), *alternatives])
        subprocess.run(["java", "-cp", str(loader_jar) + ":" + working, "CheckLoader", version, *requirements], check=True)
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
        suffix = "/vesper/mods/" + shared_hud.INSTALLED
        matches = [name for name in archive.namelist() if name.endswith(suffix)]
        if len(matches) != 1:
            raise ValueError("Expected one bundled Vesper HUD")
        prefix = matches[0][:-len("mods/" + shared_hud.INSTALLED)]
        for path in root.rglob("*"):
            if path.is_file() and archive.read(prefix + path.relative_to(root).as_posix()) != path.read_bytes():
                raise ValueError("Packaged content mismatch: " + str(path))
        # The profile manager lives beside the shared game payload in each native app.
        html_path = prefix.removesuffix("vesper/") + "vesper-content.html"
        # check_mods has already matched the staged page to the shared source plus notices.
        expected_html = root.parent / "vesper-content.html"
        if archive.read(html_path) != expected_html.read_bytes():
            raise ValueError("Packaged profile manager does not match shared source")
        # Once more from the finished app alone: its licence files against the pinned jar inside it.
        import licences
        licences.check_package(archive, prefix, html_path, licences.MOBILE / "profiles/content.html")
        print("Checked all staged Vesper assets and profile manager in", package)


if __name__ == "__main__":
    if sys.argv[1] == "--mods":
        check_mods(Path(sys.argv[2]))
    elif sys.argv[1] == "--verify":
        verify(sys.argv[2])
    else:
        raise SystemExit("Expected --mods or --verify")
