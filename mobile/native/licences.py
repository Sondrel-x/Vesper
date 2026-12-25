"""Ship the licence notice of the Sodium jar bundled in the mobile apps.

The licence text is never typed in here. It comes from mobile/licences/<jar name>.txt
when that file exists (an exact copy from Sodium's official source), otherwise from
the licence files inside the bundled jar. With neither, staging and packaging fail.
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
REVIEWED = MOBILE / "licences"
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


def is_full_licence(text):
    """True when one document has the licence's title and every section, in order, none empty.

    This checks structure, not wording. The jar's SHA-512 pin keeps its wording from changing,
    but a person still has to read that wording, or a reviewed copy, once.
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


def licence_text(jar, name, reviewed=REVIEWED):
    copy = Path(reviewed) / (Path(name).stem + ".txt")
    if copy.is_file():
        found = [copy.read_text(encoding="utf-8")]
    else:
        found = []
        with ZipFile(BytesIO(jar)) as archive:
            for entry in sorted(archive.namelist()):
                if (re.search(r"(^|/)(licen[cs]es?|copying|notice)[^/]*(/[^/]+)?$", entry, re.IGNORECASE)
                        and not entry.startswith("assets/")
                        and not entry.endswith(("/", ".class", ".json", ".jar"))):
                    found.append(archive.read(entry).decode("utf-8"))
    # Judge each file alone: a notice naming the licence plus some other long file is not its text.
    if not any(is_full_licence(text) for text in found):
        raise ValueError(f"No {LICENCE} text for {name}. Save an exact copy from Sodium's "
                         f"official source, with any 'Required Notice:' lines, as {copy}")
    return "\n\n".join(found).replace("\r\n", "\n").strip() + "\n"


def summary(jar, pin, delivery):
    """Facts from the jar's own metadata. Refuses any jar other than the pinned download."""
    if hashlib.sha512(jar).hexdigest() != pin["sha512"]:
        raise ValueError("Sodium is not the unmodified pinned jar: " + pin["name"])
    with ZipFile(BytesIO(jar)) as archive:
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


def sodium_jars(payload):
    """Find Sodium by mod id, so a renamed copy or one nested in another mod counts too."""
    def contains(data):
        with ZipFile(BytesIO(data)) as archive:
            names = archive.namelist()
            if "fabric.mod.json" in names and json.loads(
                    archive.read("fabric.mod.json"), strict=False)["id"] == "sodium":
                return True
            return any(contains(archive.read(name)) for name in names if name.endswith(".jar"))

    return [path for folder in ("mods", "vesper-library")
            for path in sorted((Path(payload) / folder).glob("*.jar")) if contains(path.read_bytes())]


def notices(payload, catalog=CATALOG, reviewed=REVIEWED):
    result = {}
    for path in sodium_jars(payload):
        pin = sodium_pin(catalog)
        if path.name != pin["name"]:
            raise ValueError("Unexpected copy of Sodium: " + path.name)
        jar = path.read_bytes()
        result[path.stem + ".txt"] = (
            summary(jar, pin, "Vesper Mobile includes this jar unmodified.")
            + "\n" + licence_text(jar, path.name, reviewed))
    return result


def page(source, texts):
    """Put the notices in the content screen's Open-source licences section."""
    html = Path(source).read_bytes().decode("utf-8")
    if html.count(PLACEHOLDER) != 1:
        raise ValueError("The content screen has no Open-source licences section")
    body = "".join(f"<pre>{escape(text)}</pre>" for text in texts.values())
    return html.replace(PLACEHOLDER, body).encode("utf-8")


def stage(payload, source, target):
    texts = notices(payload)
    folder = Path(payload) / FOLDER
    folder.mkdir(exist_ok=True)
    for name, text in texts.items():
        (folder / name).write_bytes(text.encode("utf-8"))
    Path(target).write_bytes(page(source, texts))


def check(payload, source, target, **options):
    """Fail unless each bundled Sodium jar has its notice in the payload and on the screen."""
    texts = notices(payload, **options)
    for name, text in texts.items():
        path = Path(payload) / FOLDER / name
        if not path.is_file() or path.read_bytes() != text.encode("utf-8"):
            raise ValueError("Sodium is bundled without its licence notice: " + str(path))
    if Path(target).read_bytes() != page(source, texts):
        raise ValueError("The Open-source licences screen does not show the bundled notices")
