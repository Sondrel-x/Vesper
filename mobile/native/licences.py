"""Ship the licence notice of the Sodium jar bundled in the mobile apps.

The licence text has one source: the licence files inside the Sodium jar itself. The jar must
match the SHA-512 pinned in catalog.tsv before anything in it is read. No other file can supply
or replace the text. If the pinned jar has no licence text, staging and packaging fail.
"""
import csv
import hashlib
from html import escape
from io import BytesIO
import json
from pathlib import Path
import re
from zipfile import ZipFile

MOBILE = Path(__file__).resolve().parents[1]
CATALOG = MOBILE.parent / "source/1.9/resources/catalog.tsv"
LICENCE = "PolyForm Shield 1.0.0"
# Title and section headings of the licence, in order.
HEADINGS = ("PolyForm Shield License 1.0.0", "Acceptance", "Copyright License", "Distribution License",
            "Notices", "Changes and New Works License", "Patent License", "Noncompete", "Competition",
            "New Products", "Discontinued Products", "Sales of Business", "Fair Use", "No Other Rights",
            "Patent Defense", "Violations", "No Liability", "Definitions")
MINIMUM_LENGTH = 4000
PLACEHOLDER = "<!-- VESPER_LICENCES -->"
FOLDER = "vesper-licences"


def sodium_pin(catalog=CATALOG):
    with Path(catalog).open(encoding="utf-8") as rows:
        pins = [row for row in csv.reader(rows, delimiter="\t") if len(row) > 5 and row[1] == "sodium"]
    if len(pins) != 1:
        raise ValueError("Expected one Sodium entry in the catalog")
    _, _, project, name, sha512, url, *_ = pins[0]
    return {"project": project, "name": name, "sha512": sha512, "url": url}


def open_pinned(jar, pin):
    """The only way into the jar: refuses any bytes other than the pinned download."""
    if hashlib.sha512(jar).hexdigest() != pin["sha512"]:
        raise ValueError("Sodium is not the unmodified pinned jar: " + pin["name"])
    return ZipFile(BytesIO(jar))


def is_full_licence(text):
    """True when one document has the licence's title and every section, in order, none empty.

    An extra check of structure, not wording. The wording is genuine because it comes from the pinned jar.
    """
    lines = [line.strip("\ufeff#* \t") for line in text.splitlines()]
    start = 0
    for number, heading in enumerate(HEADINGS):
        if heading not in lines[start:]:
            return False
        position = lines.index(heading, start)
        # Only the title may be followed directly by the next heading.
        if number > 1 and not any(lines[start:position]):
            return False
        start = position + 1
    return any(lines[start:]) and len(text) >= MINIMUM_LENGTH


def licence_files(jar, pin):
    """The licence files in the pinned jar: entry name to its exact bytes."""
    found = {}
    with open_pinned(jar, pin) as archive:
        for entry in sorted(archive.namelist()):
            if (re.search(r"(^|/)(licen[cs]es?|copying|notice)[^/]*(/[^/]+)?$", entry, re.IGNORECASE)
                    and not entry.startswith("assets/")
                    and not entry.endswith(("/", ".class", ".json", ".jar"))):
                found[entry] = archive.read(entry)
    # Judge each file alone: a notice naming the licence plus some other long file is not its text.
    if not any(is_full_licence(data.decode("utf-8")) for data in found.values()):
        raise ValueError(f"No {LICENCE} text in the pinned jar {pin['name']}. The apps cannot be built with it")
    return found


def summary(jar, pin, delivery):
    """Facts from the pinned jar's own metadata."""
    with open_pinned(jar, pin) as archive:
        mod = json.loads(archive.read("fabric.mod.json"))

    def people(key):
        return ", ".join(p if isinstance(p, str) else p["name"] for p in mod.get(key, []))

    if mod["id"] != "sodium" or not people("authors"):
        raise ValueError("Sodium's metadata does not name its authors")
    declared = mod.get("license", "not stated")
    lines = [f"Sodium {mod['version']}", "Authors: " + people("authors")]
    if people("contributors"):
        lines.append("Contributors: " + people("contributors"))
    lines += ["Licence: " + LICENCE,
              "Licence field in the jar: " + (declared if isinstance(declared, str) else ", ".join(declared)),
              "Project: https://modrinth.com/project/" + pin["project"]]
    lines += [f"{key.capitalize()}: {link}" for key, link in sorted(mod.get("contact", {}).items())
              if isinstance(link, str) and link.startswith("https://")]
    lines += [delivery, "File: " + pin["name"], "Download: " + pin["url"], "SHA-512: " + pin["sha512"]]
    return "\n".join(lines) + "\n"


def is_sodium(data):
    """Go by mod id, so a renamed copy or one nested in another mod counts too."""
    with ZipFile(BytesIO(data)) as archive:
        names = archive.namelist()
        if "fabric.mod.json" in names and json.loads(
                archive.read("fabric.mod.json"), strict=False)["id"] == "sodium":
            return True
        return any(is_sodium(archive.read(name)) for name in names if name.endswith(".jar"))


def notices(names, read, catalog=CATALOG):
    """File name to exact bytes for vesper-licences, made only from the pinned Sodium jar in the payload.

    names: the payload's files as relative paths. read: returns the bytes of one of them.
    """
    result = {}
    for path in sorted(name for name in names if re.fullmatch(r"(mods|vesper-library)/[^/]+\.jar", name)):
        jar = read(path)
        if not is_sodium(jar):
            continue
        pin = sodium_pin(catalog)
        if path.split("/")[1] != pin["name"] or result:
            raise ValueError("Unexpected copy of Sodium: " + path)
        stem = Path(pin["name"]).stem
        result[stem + ".txt"] = summary(jar, pin, "Vesper Mobile includes this jar unmodified.").encode("utf-8")
        for entry, data in licence_files(jar, pin).items():
            name = stem + "-" + entry.replace("/", "-")
            if name in result:
                raise ValueError("Two licence files with one name: " + name)
            result[name] = data
    return result


def page(source, texts):
    """Put the notices in the content screen's Open-source licences section."""
    html = Path(source).read_bytes().decode("utf-8")
    if html.count(PLACEHOLDER) != 1:
        raise ValueError("The content screen has no Open-source licences section")
    body = "".join(f"<pre>{escape(data.decode('utf-8'))}</pre>" for data in texts.values())
    return html.replace(PLACEHOLDER, body).encode("utf-8")


def compare(names, read, screen, source, catalog=CATALOG):
    """Fail unless the licence folder and the screen hold exactly what the pinned jar gives."""
    names = list(names)
    texts = notices(names, read, catalog)
    packaged = {name[len(FOLDER) + 1:] for name in names if name.startswith(FOLDER + "/")}
    if texts.keys() - packaged:
        raise ValueError("Sodium is bundled without its licence notice: " + ", ".join(sorted(texts.keys() - packaged)))
    if packaged - texts.keys():
        raise ValueError("Licence text that is not from the pinned jar: " + ", ".join(sorted(packaged - texts.keys())))
    for name, data in texts.items():
        if read(FOLDER + "/" + name) != data:
            raise ValueError("Licence notice differs from the pinned jar: " + name)
    if screen != page(source, texts):
        raise ValueError("The Open-source licences screen does not show the bundled notices")


def folder_files(payload):
    """names and read for a staged payload folder."""
    payload = Path(payload)
    names = [path.relative_to(payload).as_posix() for path in payload.rglob("*") if path.is_file()]
    return names, lambda name: (payload / name).read_bytes()


def stage(payload, source, target, catalog=CATALOG):
    names, read = folder_files(payload)
    texts = notices(names, read, catalog)
    folder = Path(payload) / FOLDER
    folder.mkdir(exist_ok=True)
    for name, data in texts.items():
        (folder / name).write_bytes(data)
    Path(target).write_bytes(page(source, texts))
    # Also refuses text that was in the folder before.
    check(payload, source, target, catalog)


def check(payload, source, target, catalog=CATALOG):
    """Check a staged payload folder and its content screen."""
    names, read = folder_files(payload)
    compare(names, read, Path(target).read_bytes(), source, catalog)


def check_package(archive, prefix, screen, source, catalog=CATALOG):
    """Check a finished app (an open ZipFile): its own jar, licence files and content screen."""
    names = [name[len(prefix):] for name in archive.namelist()
             if name.startswith(prefix) and not name.endswith("/")]
    compare(names, lambda name: archive.read(prefix + name), archive.read(screen), source, catalog)
