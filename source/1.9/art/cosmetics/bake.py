"""Bake the cosmetic catalog for the game and the launcher.

Inputs (art/cosmetics): catalog.json, models/*.json, textures/*.txt, anims/*.json.
Outputs:
  hud/resources/assets/vesper/cosmetics/models/<id>.vcm   one per mesh piece (+ cape.vcm)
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
from PIL import Image

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE.parent))
from vcm import Model, Texture, bake_model, CHANNELS  # noqa: E402
from preview import Scene, part_quads, mannequin_skin, place  # noqa: E402

ROOT = HERE.parents[1]
ASSETS = ROOT / 'hud/resources/assets/vesper'
OUT = ASSETS / 'cosmetics'
SPRITES = ASSETS / 'textures/gui/sprites/wardrobe'
ICONS = ROOT / 'resources/wardrobe-icons'
RUNTIME_KEYS = ['id', 'name', 'slot', 'kind', 'model', 'texture', 'anim', 'collection', 'colors', 'channels', 'variants',
                'legacy', 'wire', 'conflicts', 'scale', 'offset', 'poses', 'tags', 'owner', 'extra', 'blurb', 'height']
QUAD_BUDGET = 160          # per piece; a full outfit stays a few hundred quads
DEFAULTS = {'primary': '#d8d2e6', 'secondary': '#c9a24a', 'accent': '#8a5cff', 'glow': '#ffe9a8'}


def load():
    return json.loads((HERE / 'catalog.json').read_text())


def colors_of(item):
    c = dict(DEFAULTS)
    c.update(item.get('colors', {}))
    return c


def render_piece(item, yaw, size, mannequin=True, colors=None):
    m = Model(item['model'])
    t = Texture(item.get('texture') or m.texture)
    full = colors or colors_of(item)
    quads = place(m, m.world({}))
    s = Scene(size, yaw=yaw)
    if not mannequin:
        fit(s, quads)
    else:
        s.add(part_quads(), mannequin_skin())
    glow = t.image(full, emissive_only=True) if 'glow' in t.used_channels() else None
    s.add(quads, t.image(full), glow, translucent=m.render == 'translucent')
    return s.finish()


def fit(scene, quads):
    pts = [p for q in quads for p, _ in q]
    lo = [min(p[i] for p in pts) for i in range(3)]
    hi = [max(p[i] for p in pts) for i in range(3)]
    scene.center = tuple((lo[i] + hi[i]) / 2 for i in range(3))
    span = max(hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2], 4)
    scene.scale = scene.size * .9 / span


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
    # The shared segmented cape (textures come from each cape item).
    cape = Model('cape')
    bake_model(cape, Texture('cape_blank'), OUT / 'models/cape.vcm')
    for item in catalog['items']:
        assert item['id'] not in ids, item['id']
        ids.add(item['id'])
        kind = item.get('kind', 'mesh')
        if kind == 'mesh':
            m = Model(item['model'])
            t = Texture(item.get('texture') or m.texture)
            if (t.w, t.h) != (m.tw, m.th):
                raise ValueError(f"{item['id']}: texture {t.w}x{t.h} but model expects {m.tw}x{m.th}")
            n = bake_model(m, t, OUT / f"models/{item['id']}.vcm", detail=set(m.data.get('detail', [])))
            if n > QUAD_BUDGET:
                raise ValueError(f"{item['id']}: {n} quads exceeds the {QUAD_BUDGET}-quad budget")
            item.setdefault('channels', t.used_channels())
            item['anim'] = item.get('anim', m.data.get('anim', ''))
            report.append((item['id'], n))
            if not check_only:
                thumb(render_piece(item, item.get('thumbYaw', 205), 192, mannequin=False), item['id'])
        elif kind == 'cape':
            item.setdefault('anim', 'cape')
            item.setdefault('model', 'cape')
            report.append((item['id'], cape_quads(cape)))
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
    total = sum(n for _, n in report)
    print(f'baked {len(report)} pieces, {total} quads total, largest '
          + ', '.join(f'{k} {n}' for k, n in sorted(report, key=lambda r: -r[1])[:5]))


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


def cape_quads(model):
    return len(model.quads())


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
                img = render_piece(item, yaw, cell)
                sheet.alpha_composite(img, (((i % 4) * 2 + j) * cell, (i // 4) * cell))
        sheet.save(out / f'{slot}.png')


if __name__ == '__main__':
    main(check_only='--check' in sys.argv)
