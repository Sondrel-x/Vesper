"""Build Vesper's Android Java Edition profile from its desktop release assets."""
import argparse
import csv
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "source/1.9/resources"
from defaults import DEFAULT_MODS as SELECTED
sys.path.insert(0, str(ROOT / "mobile/native"))
from licences import sodium_pin, summary
VERSION = "2.1.0"


def mods(catalog):
    """Return the linked files and a notice naming Sodium's licence."""
    notice = ""
    entries = []
    found = set()
    for _, slug, _, name, sha512, url, *_ in catalog:
        if slug not in SELECTED:
            continue
        if slug in found:
            raise ValueError(f"Duplicate catalog entry for {slug}")
        found.add(slug)
        data = subprocess.check_output(["curl", "--fail", "--silent", "--show-error",
                                       "--location", "--retry", "2", "--max-time", "90", url])
        if hashlib.sha512(data).hexdigest() != sha512:
            raise ValueError(f"Desktop catalog checksum mismatch for {name}")
        if slug == "sodium":
            notice = summary(data, sodium_pin(), "This profile links to the unmodified jar and does not contain it.")
        entries.append({"path": f"mods/{name}", "downloads": [url], "fileSize": len(data),
                        "hashes": {"sha1": hashlib.sha1(data).hexdigest(), "sha512": sha512},
                        "env": {"client": "required", "server": "unsupported"}})
    if found != SELECTED:
        raise ValueError(f"Missing desktop catalog entries: {SELECTED - found}")
    return entries, notice


def build(output):
    with ZipFile(ASSETS / "sonder-hud.jar") as hud:
        if "assets/vesper/models/solid/v132.bin" not in hud.namelist():
            raise ValueError("Build the shared wardrobe before packaging mobile profiles.")
    with (ASSETS / "catalog.tsv").open() as catalog:
        files, notice = mods(csv.reader(catalog, delimiter="\t"))
    index = {"formatVersion": 1, "game": "minecraft", "name": "Vesper Mobile",
             "versionId": VERSION, "dependencies": {"minecraft": "1.21.11", "fabric-loader": "0.19.5"},
             "files": files}
    entries = {"modrinth.index.json": json.dumps(index, indent=2).encode(),
               "overrides/options.txt": Path(__file__).with_name("options.txt").read_bytes(),
               "overrides/mods/sonder-hud.jar": (ASSETS / "sonder-hud.jar").read_bytes()}
    if notice:
        entries["overrides/vesper-licences/sodium-link.txt"] = notice.encode("utf-8")
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as workspace:
        temp = Path(workspace) / "preview.mrpack"
        with ZipFile(temp, "w") as archive:
            for name, data in entries.items():
                archive.writestr(ZipInfo(name), data, compress_type=ZIP_DEFLATED)
        temp.replace(output)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    build(parser.parse_args().output)
