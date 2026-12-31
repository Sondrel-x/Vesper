"""Bake the cosmetic catalog for the game and the launcher.

Inputs (art/cosmetics): catalog.json, pieces.py (the shapes, on smooth.py), anims/*.json.
Outputs:
  hud/resources/assets/vesper/cosmetics/models/<id>.vcm   one per shape in pieces.py
  hud/resources/assets/vesper/cosmetics/anim/*.json       animation sets
  hud/resources/assets/vesper/cosmetics/catalog.json      runtime catalog
  hud/resources/assets/vesper/textures/gui/sprites/wardrobe/<id>.png and resources/wardrobe-icons/<id>.png
                                                          thumbnails rendered from the real models
  resources/wardrobe.tsv                                  launcher catalog
  art/previews/*.png                                      contact sheets on the mannequin (review only)
"""
import json
import shutil
import sys
from pathlib import Path
import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE.parent))
from look import render, shape  # noqa: E402
from pieces import PIECES  # noqa: E402
from preview import PARTS  # noqa: E402
from smooth import BUDGET, posed  # noqa: E402

ROOT = HERE.parents[1]
ASSETS = ROOT / 'hud/resources/assets/vesper'
OUT = ASSETS / 'cosmetics'
SPRITES = ASSETS / 'textures/gui/sprites/wardrobe'
ICONS = ROOT / 'resources/wardrobe-icons'
RUNTIME_KEYS = ['id', 'name', 'slot', 'kind', 'model', 'texture', 'anim', 'collection', 'colors', 'channels', 'variants',
                'legacy', 'wire', 'conflicts', 'scale', 'offset', 'poses', 'tags', 'owner', 'extra', 'blurb', 'height', 'shift', 'tilt', 'parts']
OUTFIT_BUDGET = (12000, 4900, 2100)   # faces of the heaviest full outfit at each detail level
# How far a player may move and tilt a piece, by slot: height, sideways and depth in pixels, then degrees.
ROOM = {'wings': (3, 2, 0), 'back': (3, 4, 30), 'head': (2, 1, 15), 'face': (2, 1, 10), 'ears': (2, 1, 10), 'halo': (3, 3, 30),
        'neck': (1, 1, 0), 'tail': (3, 2, 0), 'wrist': (3, 0, 0), 'companion': (3, 4, 15)}


def load():
    return json.loads((HERE / 'catalog.json').read_text())


def piece_thumb(item, size=192):
    """The piece alone, filling the picture."""
    p = shape(item)
    pts = np.vstack([P for P, _, _ in posed(p, 0)]) + PARTS[p.attach][0]
    lo, hi = pts.min(0), pts.max(0)
    return render([item], item.get('thumbYaw', 205), size, mannequin=False, scale=size * .9 / max(*(hi - lo), 4), center=tuple((lo + hi) / 2))


def thumb(img, key):
    box = img.getbbox()
    if box:
        img = img.crop(box)
    img.thumbnail((58, 58), Image.Resampling.LANCZOS)
    out = Image.new('RGBA', (64, 64))
    out.paste(img, ((64 - img.width) // 2, (64 - img.height) // 2))
    for d in (SPRITES, ICONS):
        out.save(d / f'{key}.png')


def cape_thumb(item):
    src = ASSETS / item['texture']
    im = Image.open(src).convert('RGBA')
    s = im.width // 64
    face = im.crop((s, s, 11 * s, 17 * s)).resize((30, 48), Image.Resampling.NEAREST)
    thumb(face, item['id'])


def legacy_icons(catalog):
    """Pets and auras keep the 2.1 hand-pixelled portraits and glyphs."""
    import familiars
    import atelier
    from familiars import ANIMALS, portrait
    paths = {path: i for i, (_, path, _) in enumerate(ANIMALS)}
    for item in catalog['items']:
        if item.get('kind') == 'pet':
            thumb(portrait(paths[item['extra']]), item['id'])
        elif item.get('kind') == 'aura':
            if 'glyph' not in item:
                continue   # the four original trails keep their committed icons
            idx = item['glyph']
            thumb(atelier.trail(idx, atelier.colors(idx)), item['id'])
    familiars_kitten()


def familiars_kitten():
    from collection_legacy import midnight_kitten
    midnight_kitten().save(ASSETS / 'textures/wear/midnight_kitten.png')


def main(check_only=False):
    catalog = load()
    for d in (OUT / 'models', OUT / 'anim', SPRITES, ICONS):
        d.mkdir(parents=True, exist_ok=True)
    for old in (OUT / 'models').glob('*.vcm'):
        old.unlink()
    report = []
    ids = set()
    faces = {name: p.bake(OUT / f'models/{name}.vcm') for name, p in PIECES.items()}
    for item in catalog['items']:
        assert item['id'] not in ids, item['id']
        ids.add(item['id'])
        kind = item.get('kind', 'mesh')
        if kind == 'mesh':
            p = shape(item)
            item['channels'] = p.channels()
            item['parts'] = p.parts
            item['offset'], item['shift'], item['tilt'] = ROOM[item['slot']]
            item.setdefault('anim', '')
            report.append((item['id'], faces[item['model']]))
            if not check_only:
                thumb(piece_thumb(item), item['id'])
        elif kind == 'pet':            # Minecraft's own animals: size and place only
            item['scale'], item['offset'], item['shift'] = [80, 120], 2, 2
            if 'variants' in item:     # wolves: a coat per style, fur tint and collar
                item['channels'], item['parts'] = ['primary', 'secondary'], ['Collar']
        elif kind == 'cape':
            item.setdefault('anim', 'cape')
            item.setdefault('model', 'cape')
            report.append((item['id'], faces['cape']))
            if not check_only:
                cape_thumb(item)
    if not check_only:
        legacy_icons(catalog)
    check_emotes(json.loads((HERE / 'emotes.json').read_text()))
    shutil.copy(HERE / 'emotes.json', OUT / 'emotes.json')
    for a in (HERE / 'anims').glob('*.json'):
        json.loads(a.read_text())
        shutil.copy(a, OUT / 'anim' / a.name)
    runtime = {
        'slots': catalog['slots'],
        'collections': catalog['collections'],
        'items': [{k: v for k, v in item.items() if k in RUNTIME_KEYS} for item in catalog['items']],
    }
    (OUT / 'catalog.json').write_text(json.dumps(runtime, separators=(',', ':')))
    slot_names = {s['id']: s['name'] for s in catalog['slots']}
    col_names = {c['id']: c['name'] for c in catalog['collections']}
    (ROOT / 'resources/wardrobe.tsv').write_text(''.join(
        f"{i['id']}\t{i['name']}\t{slot_names[i['slot']]}\t{col_names.get(i.get('collection', ''), '')}\t{i.get('owner', '')}\t{i['slot']}"
        + (f"\t{','.join(i['legacy'])}" if i.get('legacy') else '') + '\n'  # 2.1 ids, so the launcher keeps an old outfit
        for i in catalog['items']))
    if not check_only:
        contact_sheets(catalog)
    heaviest = {}
    for item in catalog['items']:
        n = dict(report).get(item['id'], [0, 0, 0])
        heaviest[item['slot']] = [max(x) for x in zip(n, heaviest.get(item['slot'], n))]
    total = [sum(x) for x in zip(*heaviest.values())]
    assert all(t <= b for t, b in zip(total, OUTFIT_BUDGET)), f'heaviest outfit {total} is over {OUTFIT_BUDGET}'
    print(f'baked {len(report)} pieces, heaviest full outfit {total} faces, largest '
          + ', '.join(f'{k} {n[0]}' for k, n in sorted(report, key=lambda r: -r[1][0])[:5]))


def check_emotes(data):
    parts = {'head', 'body', 'rightArm', 'leftArm', 'rightLeg', 'leftLeg'}
    seen = set()
    for e in data['emotes']:
        assert e['id'] not in seen and e['id'].replace('_', '').isalpha() and len(e['id']) <= 24, e['id']
        seen.add(e['id'])
        assert 0 < e['length'] <= 10, e['id']
        for part, keys in e['parts'].items():
            assert part in parts, (e['id'], part)
            times = [k[0] for k in keys]
            assert times == sorted(times) and times[0] == 0 and times[-1] <= e['length'], (e['id'], part)
            assert all(len(k) == 4 and all(abs(v) <= 360 for v in k[1:]) for k in keys), (e['id'], part)


def contact_sheets(catalog):
    out = ROOT / 'art/previews'
    out.mkdir(exist_ok=True)
    by_slot = {}
    for item in catalog['items']:
        if item.get('kind', 'mesh') == 'mesh':
            by_slot.setdefault(item['slot'], []).append(item)
    for slot, items in by_slot.items():
        cell = 160
        sheet = Image.new('RGBA', (cell * 2 * min(4, len(items)), cell * ((len(items) + 3) // 4)), (24, 21, 33, 255))
        for i, item in enumerate(items):
            for j, yaw in enumerate((200, 25)):
                img = render([item], yaw, cell)
                sheet.alpha_composite(img, (((i % 4) * 2 + j) * cell, (i // 4) * cell))
        sheet.save(out / f'{slot}.png')


if __name__ == '__main__':
    main(check_only='--check' in sys.argv)
