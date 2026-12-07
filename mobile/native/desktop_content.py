"""Stage the desktop release's pack library and Vesper title branding."""
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from zipfile import ZIP_DEFLATED, ZipFile

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[2]
OUTPUT = ROOT / "mobile/desktop-content"
INSTALLER = "Vesper-Launcher-Setup-1.9-Windows-x64.exe"
HASH = "d509a3505ade71180e3acb5ae1855b9d12e72f6b9c446d1d924b46a336ba1471"


def stage_packs(work):
    installer = work / INSTALLER
    subprocess.run(["curl", "-fLSs", "--retry", "3", "-o", installer,
                    "https://github.com/Sondrel-x/Vesper/releases/download/v1.9/" + INSTALLER],
                   check=True)
    if hashlib.sha256(installer.read_bytes()).hexdigest() != HASH:
        raise ValueError("Desktop installer checksum mismatch")
    subprocess.run(["7z", "x", "-y", "-o" + str(work), installer, "packs/*.zip", "Source.zip"], check=True)
    OUTPUT.mkdir(parents=True, exist_ok=True)
    with ZipFile(work / "Source.zip") as release:
        setup = release.read("installer/setup.nsi").decode()
        for asset in ("sonder-hud.jar", "catalog.tsv"):
            (OUTPUT / asset).write_bytes(release.read("resources/" + asset))
    # Apply the shared 1.9 companion renderer until the next desktop installer ships it.
    classes = work / "companion-classes"
    with ZipFile(Path(__file__).with_name("wardrobe") / "companion-1.9.zip") as patch:
        filenames = patch.namelist()
        if "vesper/cosmetics/Wearables.class" not in filenames or not all(
            re.fullmatch(r"vesper/cosmetics/Wearables(?:\$[A-Za-z0-9_]+)?\.class", name) for name in filenames
        ):
            raise ValueError("Unexpected companion patch contents")
        patch.extractall(classes)
    subprocess.run(["jar", "uf", OUTPUT / "sonder-hud.jar", "-C", classes, "."], check=True)
    names = re.findall(r'^\s*File "../../upload/([^"]+\.zip)"', setup, re.MULTILINE)
    if not names:
        raise ValueError("Desktop pack inventory is empty")
    for name in names:
        source = work / "packs" / name
        with ZipFile(source) as pack:
            entries = pack.namelist()
            shader = any(path.startswith("shaders/") for path in entries)
        folder = OUTPUT / ("shaderpacks" if shader else "resourcepacks")
        folder.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(source, folder / name)


def stage_icons():
    logo = Image.open(ROOT / "assets/vesper-logo.png").convert("RGBA")
    bg = Image.new("RGB", logo.size, "#171321")
    bg.paste(logo, mask=logo.getchannel("A"))
    icons = OUTPUT / "icons"
    icons.mkdir(exist_ok=True)
    for size in (48, 72, 96, 120, 144, 152, 192, 256, 1024):
        bg.resize((size, size), Image.Resampling.LANCZOS).save(icons / f"{size}.png")


def stage_title(work):
    # Minecraft draws the title from the top half of a 512x128 texture.
    image = Image.new("RGBA", (512, 128))
    logo = Image.open(ROOT / "assets/vesper-logo.png").convert("RGBA")
    logo.thumbnail((58, 58), Image.Resampling.LANCZOS)
    face = ImageFont.truetype("DejaVuSans-Bold.ttf", 57)
    draw = ImageDraw.Draw(image)
    label = "VESPER"
    width = round(draw.textlength(label, font=face))
    x = (512 - width - logo.width - 12) // 2
    image.alpha_composite(logo, (x, (64 - logo.height) // 2))
    draw.text((x + logo.width + 12, 32), label, font=face, fill="white",
              stroke_width=2, stroke_fill="#50316b", anchor="lm")
    image.save(work / "title.png")
    with ZipFile(OUTPUT / "vesper-mobile-ui.jar", "w", ZIP_DEFLATED) as jar:
        jar.writestr("fabric.mod.json", json.dumps({
            "schemaVersion": 1, "id": "vesper_mobile_ui", "version": "1.0.0",
            "name": "Vesper Mobile", "environment": "client",
            "icon": "assets/vesper_mobile/icon.png"
        }))
        jar.write(ROOT / "assets/vesper-logo.png", "assets/vesper_mobile/icon.png")
        jar.write(work / "title.png", "assets/minecraft/textures/gui/title/minecraft.png")


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as temp:
        stage_packs(Path(temp))
        stage_title(Path(temp))
        stage_icons()
