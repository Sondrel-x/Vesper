"""Apply Vesper's native integration and stage its shared game files."""
import csv
from io import BytesIO
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
MOBILE = HERE.parent
VERSION = "fabric-loader-0.19.5-1.21.11"
REVISIONS = {"android": "9423d6054115767b56de7ed0b83ed18fc1eba3c2",
             "ios": "f98c4133c72d39e06ceac42b57cc4477c52105fc"}


def download(url):
    return subprocess.check_output(["curl", "-fsSL", "--retry", "3", "--max-time", "120", url])


def brand_launcher(platform, root):
    icons = MOBILE / "desktop-content/icons"
    if platform == "ios":
        assets = root / "Natives/Assets.xcassets"
        for icon in assets.glob("AppIcon*.appiconset/*.png"):
            shutil.copyfile(icons / "1024.png", icon)
        for icon in (root / "Natives/resources").glob("AppIcon*.png"):
            shutil.copyfile(icons / ("152.png" if "ipad" in icon.name else "120.png"), icon)
        for icon in (assets / "DefaultProfile.imageset").glob("*.png"):
            shutil.copyfile(icons / "256.png", icon)
    else:
        res = root / "app_pojavlauncher/src/main/res"
        for density, size in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
            folder = res / ("mipmap-" + density)
            for name in ("ic_launcher", "ic_launcher_round"):
                (folder / (name + ".webp")).unlink()
                shutil.copyfile(icons / f"{size}.png", folder / (name + ".png"))
        # Use the same launcher mark on devices with adaptive icon support.
        for name in ("ic_launcher", "ic_launcher_round"):
            icon = res / "mipmap-anydpi-v26" / (name + ".xml")
            icon.unlink()


def stage(platform, root):
    if subprocess.check_output(["git", "-C", root, "rev-parse", "HEAD"], text=True).strip() != REVISIONS[platform]:
        raise ValueError("Unexpected native runtime revision")
    brand_launcher(platform, root)
    dest = root / ("app_pojavlauncher/src/main/assets" if platform == "android" else "Natives/resources")
    payload = dest / "vesper"
    version_dir = payload / "versions" / VERSION
    version_dir.mkdir(parents=True, exist_ok=True)
    manifest = download("https://meta.fabricmc.net/v2/versions/loader/1.21.11/0.19.5/profile/json")
    if json.loads(manifest)["id"] != VERSION:
        raise ValueError("Unexpected Fabric version")
    (version_dir / (VERSION + ".json")).write_bytes(manifest)
    mods = payload / "mods"
    mods.mkdir(exist_ok=True)
    shared = MOBILE / "desktop-content"
    shutil.copyfile(shared / "sonder-hud.jar", mods / "sonder-hud.jar")
    shutil.copyfile(MOBILE / "options.txt", payload / "options.txt")
    # Both profile seeders copy mods/ and respect .disabled and .removed markers.
    sys.path.insert(0, str(MOBILE))
    from defaults import DEFAULT_MODS, OPTIONAL_MODS
    enabled = DEFAULT_MODS
    optional = OPTIONAL_MODS
    library = payload / "vesper-library"
    library.mkdir()
    inventory = {}
    metadata = {}
    wanted = enabled | optional
    with (shared / "catalog.tsv").open() as f:
        for _, slug, _, name, sha, url, *_ in csv.reader(f, delimiter="\t"):
            if slug in wanted:
                jar = download(url)
                if hashlib.sha512(jar).hexdigest() != sha:
                    raise ValueError(name)
                destination = mods if slug in enabled else library
                (destination / name).write_bytes(jar)
                if slug in optional:
                    inventory[slug] = name
                    with ZipFile(BytesIO(jar)) as archive:
                        metadata[slug] = json.loads(archive.read("fabric.mod.json"))
                wanted.remove(slug)
    if wanted:
        raise ValueError(wanted)
    (library / "catalog.properties").write_text("".join(
        f"{slug}={name}\n" for slug, name in sorted(inventory.items())), encoding="ascii")
    ids = {mod["id"]: slug for slug, mod in metadata.items()}
    dependencies = {
        slug: sorted(ids[key] for key in mod.get("depends", {}) if key in ids)
        for slug, mod in metadata.items()
    }
    (library / "dependencies.properties").write_text("".join(
        f"{slug}={','.join(required)}\n" for slug, required in sorted(dependencies.items())
    ), encoding="ascii")
    for folder in ("resourcepacks", "shaderpacks"):
        shutil.copytree(shared / folder, payload / folder, dirs_exist_ok=True)
    shutil.copyfile(shared / "vesper-mobile-ui.jar", mods / "vesper-mobile-ui.jar")
    shutil.copyfile(shared / "vesper-mobile-menu.jar", mods / "vesper-mobile-menu.jar")
    with ZipFile(mods / "sonder-hud.jar") as hud:
        for asset in ("vesper/cosmetics/WardrobeScreen.class", "vesper/cosmetics/WorldTrails.class", "assets/vesper/models/solid/v132.bin",
                      "assets/vesper/textures/gui/sprites/wardrobe/sin_wrath.png",
                      "assets/vesper/textures/font/badge.png"):
            if asset not in hud.namelist():
                raise ValueError("Missing desktop wardrobe content: " + asset)
    subprocess.run(["git", "-C", root, "apply", HERE / (platform + ".patch")], check=True)
    manager = MOBILE / "profiles"
    # Fails when the pinned Sodium jar has no licence text. The tests get the staged jar, so none of them is skipped.
    import licences
    licences.stage(payload, manager / "content.html", dest / "vesper-content.html")
    subprocess.run([sys.executable, HERE / "test_licences.py"], check=True,
                   env={**os.environ, "VESPER_SODIUM_JAR": str(mods / licences.sodium_pin()["name"])})
    subprocess.run(["git", "-C", root, "apply", manager / (platform + ".patch")], check=True)
    if platform == "ios":
        from launcher_design import apply_ios_design
        apply_ios_design(root)
        import plistlib
        info = root / "Natives/Info.plist"
        props = plistlib.loads(info.read_bytes())
        props.update(CFBundleShortVersionString="2.1.0", CFBundleVersion="210")
        info.write_bytes(plistlib.dumps(props))
        for name in ("VesperContent.h", "VesperProfileSeed.h"):
            shutil.copyfile(manager / name, root / "Natives" / name)
    else:
        fragments = root / "app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/fragments"
        shutil.copyfile(manager / "VesperHome.java", fragments / "VesperHome.java")
        shutil.copyfile(manager / "VesperContent.java", fragments / "VesperContent.java")
    if platform == "android":
        from launcher_design import apply_android_design, improve_android_login_diagnostics
        apply_android_design(root)
        improve_android_login_diagnostics(root)
        sys.path.insert(0, str(MOBILE))
        from touch_layout import add_button
        path = dest / "default.json"
        controls = json.loads(path.read_text())
        add_button(controls)
        path.write_text(json.dumps(controls))


if __name__ == "__main__":
    stage(sys.argv[1], Path(sys.argv[2]).resolve())
