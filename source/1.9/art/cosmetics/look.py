"""Art review: render outfits on the mannequin from several angles and write a contact sheet.

python3 look.py out.png item_id [item_id ...]      (ids from catalog.json, or model:texture:#rgb,...)
"""
import json
import sys
from pathlib import Path
from PIL import Image
from vcm import Model, Texture, HERE, CHANNELS
from preview import Scene, part_quads, mannequin_skin, place


def catalog():
    return {c['id']: c for c in json.loads((HERE / 'catalog.json').read_text())['items']} if (HERE / 'catalog.json').exists() else {}


def resolve_item(spec, cat):
    if spec in cat:
        it = cat[spec]
        return it['model'], it.get('texture') or Model(it['model']).texture, it.get('colors', {}), it.get('pose', {}), it.get('offset', [0, 0, 0])
    model, tex, *rest = spec.split(':')
    colors = dict(zip(CHANNELS, ('#' + h.lstrip('#') for h in rest[0].split(',')))) if rest else {}
    return model, tex, colors, {}, [0, 0, 0]


def render(items, yaw, size=256, scale=None, pose=None, center=(0, 4, 0)):
    s = Scene(size, yaw=yaw, scale=scale, center=center)
    s.add(part_quads(), mannequin_skin())
    for model_name, tex_name, colors, item_pose, offset in items:
        m = Model(model_name)
        t = Texture(tex_name)
        full = {'primary': '#d8d2e6', 'secondary': '#c9a24a', 'accent': '#8a5cff', 'glow': '#ffe9a8'}
        full.update(colors)
        merged = dict(item_pose); merged.update(pose or {})
        quads = place(m, m.world(merged), offset)
        emissive = t.image(full, emissive_only=True) if 'glow' in t.used_channels() else None
        s.add(quads, t.image(full), emissive, translucent=m.render == 'translucent')
    return s.finish()


def sheet(items, out, yaws=(200, 160, 0, 90, 135), size=256, bg=(24, 21, 33, 255), **kw):
    imgs = [render(items, y, size, **kw) for y in yaws]
    im = Image.new('RGBA', (size * len(imgs), size), bg)
    for i, img in enumerate(imgs):
        im.alpha_composite(img, (i * size, 0))
    im.save(out)
    return im


if __name__ == '__main__':
    cat = catalog()
    sheet([resolve_item(s, cat) for s in sys.argv[2:]], sys.argv[1])
