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
