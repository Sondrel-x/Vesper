"""The desktop HUD that the mobile packages carry: its two file names and what must be inside."""
import json
from zipfile import ZipFile

# The desktop build writes this file (source/1.9/resources).
SOURCE = "vesper-hud.jar"
# The name inside the apps and in every installed phone profile since the first preview. Keep it: the
# apps replace the file under this name, a new name would put a second HUD beside the old one.
INSTALLED = "sonder-hud.jar"

REQUIRED = ("vesper/hud/Menu.class", "vesper/cosmetics/WardrobeScreen.class", "vesper/cosmetics/WorldTrails.class",
            "assets/vesper/cosmetics/catalog.json", "assets/vesper/cosmetics/models/cape.vcm",
            "assets/vesper/textures/gui/sprites/wardrobe/sin_wrath.png",
            "assets/vesper/textures/font/badge.png")


def check(jar):
    """Refuse an old HUD, or one without the baked wardrobe. The committed jar may be such a build."""
    with ZipFile(jar) as hud:
        names = set(hud.namelist())
        missing = [name for name in ("fabric.mod.json", *REQUIRED) if name not in names]
        if missing:
            raise ValueError("Build the desktop HUD with its wardrobe first. Missing in " + str(jar) + ": "
                             + ", ".join(missing))
        mod = json.loads(hud.read("fabric.mod.json"))
    if mod["id"] != "vesperhud":
        raise ValueError("Not the Vesper HUD: " + mod["id"])


def payload(jar):
    """Build the native and mrpack mobile HUD without registering desktop hooks."""
    from io import BytesIO
    from zipfile import ZIP_DEFLATED
    check(jar)
    out = BytesIO()
    with ZipFile(jar) as source, ZipFile(out, "w", ZIP_DEFLATED) as dest:
        mod = json.loads(source.read("fabric.mod.json"))
        if len(source.namelist()) != len(set(source.namelist())):
            raise ValueError("Duplicate HUD entries")
        if mod.get("jars") or mod.get("languageAdapters"):
            raise ValueError("Review nested code before shipping a mobile HUD")
        allowed = {"vesper-hud.mixins.json", "vesper-wardrobe.mixins.json", "vesper-branding.mixins.json"}
        mod["mixins"] = [m for m in mod.get("mixins", []) if m in allowed]
        if "vesper-hud.mixins.json" not in mod["mixins"]:
            raise ValueError("Missing mobile HUD hooks")
        mod.pop("entrypoints", None)
        for name in source.namelist():
            if name.startswith(("vesper/play/", "vesper-play.", "vesper/engine/", "vesper/render/", "vesper-engine.", "vesper-render")):
                continue
            if name.lower().endswith((".dll", ".so", ".dylib", ".jnilib")):
                raise ValueError("Unexpected native library " + name)
            data = source.read(name)
            if name == "fabric.mod.json":
                data = json.dumps(mod, sort_keys=True).encode()
            if name.endswith(".class") and any(x in data.lower() for x in
                    (b"vesper/play/", b"vesper/engine/", b"vesper/render/", b"org/lwjgl/vulkan/", b"discord_rpc")):
                raise ValueError("Desktop dependency in " + name)
            dest.writestr(source.getinfo(name), data)
    return out.getvalue()
