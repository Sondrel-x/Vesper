"""Art review: draw pieces on the mannequin from several angles and write a contact sheet.

python look.py out.png item_id [item_id ...] [--worn] [--level 0|1|2] [--size 256] [--finish 0-4]
Each item gets a row, or all of them share one row with --worn.
"""
import argparse
import json
from PIL import Image
from vcm import HERE
from preview import Scene, part_quads, mannequin_skin
from smooth import CHANNELS, draw, rgb
from pieces import PIECES

DEFAULTS = {'primary': '#d8d2e6', 'secondary': '#c9a24a', 'accent': '#8a5cff', 'glow': '#ffe9a8'}


def catalog():
    return {c['id']: c for c in json.loads((HERE / 'catalog.json').read_text(encoding='utf-8'))['items']}


def shape(item):
    return PIECES[item['id']]


def colors(item):
    c = {**DEFAULTS, **item.get('colors', {})}
    return [rgb(c[k]) for k in CHANNELS]


def render(items, yaw, size=256, level=0, mannequin=True, scale=None, center=(0, 4, 0), pitch=-12, **kw):
    s = Scene(size * 2, yaw=yaw, pitch=pitch, scale=scale and scale * 2, center=center)
    if mannequin:
        s.add(part_quads(), mannequin_skin())
    for it in items:
        draw(s, shape(it), colors(it), level, **kw)
    return s.finish().resize((size, size), Image.Resampling.BOX)


def main():
    a = argparse.ArgumentParser()
    a.add_argument('out'); a.add_argument('ids', nargs='+'); a.add_argument('--worn', action='store_true')
    a.add_argument('--level', type=int, default=0); a.add_argument('--size', type=int, default=256); a.add_argument('--finish', type=int, default=0)
    a = a.parse_args()
    cat = catalog()
    rows = [[cat[i] for i in a.ids]] if a.worn else [[cat[i]] for i in a.ids]
    yaws = (200, 150, 25, 270)
    sheet = Image.new('RGBA', (a.size * len(yaws), a.size * len(rows)), (46, 42, 58, 255))
    for y, row in enumerate(rows):
        print(row[0]['id'], [shape(row[0]).lod(k).faces() for k in range(3)])
        for x, yaw in enumerate(yaws):
            sheet.alpha_composite(render(row, yaw, a.size, a.level, finish=a.finish), (x * a.size, y * a.size))
    sheet.save(a.out)


if __name__ == '__main__':
    main()
